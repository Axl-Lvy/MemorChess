package proj.memorchess.axl.core.graph

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.PositionKey

/** One position point lookup, the whole of what [NodeCache] needs from persistence. */
fun interface NodeLoader {
  /** The persisted row for [positionKey], or `null` when the position has none. */
  suspend fun load(positionKey: PositionKey): DataNode?
}

/**
 * Outcome of a [NodeCache.resolve].
 *
 * @property hit `true` when the node was returned without waiting on a load. A caller that joined
 *   another's in flight load reports `false`, so neighbour prefetch fans out for it too.
 */
data class Resolution(val node: Node?, val hit: Boolean)

private enum class Direction {
  OUTGOING,
  INCOMING,
}

private data class TouchedEdge(val direction: Direction, val move: String)

/**
 * Changes a mutator made to a key while a load of it was in flight, so none is lost. Marks merge as
 * mutators accumulate: [stale] ors, [replacement] takes the later, [edits] union with the later
 * winning per key, and [depth] takes the smaller.
 */
private data class RaceMark(
  var stale: Boolean = false,
  var replacement: Node? = null,
  val edits: MutableMap<TouchedEdge, Edge?> = mutableMapOf(),
  var depth: Int? = null,
)

/**
 * Bounded LRU cache of [Node]s with single flight loading and race reconciliation.
 *
 * Every public method takes [mutex]; private bodies assume it is already held.
 *
 * @param loader Point lookup used on a miss.
 * @param loadScope Scope whose [Job] bounds the lifetime of loads. Never joined, since the cache
 *   adds its own [SupervisorJob] child that lives as long as the cache. Cancelling the scope fails
 *   every miss, which is how a cache is torn down.
 */
class NodeCache(private val loader: NodeLoader, loadScope: CoroutineScope) {

  // Unconfined overrides the handed scope's dispatcher: a load must not wait on
  // Dispatchers.Default,
  // which Compose UI tests on wasmJs never pump.
  private val scope =
    CoroutineScope(
      loadScope.coroutineContext +
        SupervisorJob(loadScope.coroutineContext[Job]) +
        Dispatchers.Unconfined,
    )

  private val tree = OpeningTree()
  private val mutex = Mutex()
  private val inFlight = mutableMapOf<PositionKey, Deferred<Node?>>()
  private val raced = mutableMapOf<PositionKey, RaceMark>()

  /**
   * Resolves the node at [positionKey], loading it on a miss and deduping concurrent callers onto
   * one load. Mutations made during the load are preserved. After two invalidations within one load
   * chain the caller can see a row one sync cycle behind, which stays until eviction, the next
   * invalidation, or the next mutation of the key.
   */
  suspend fun resolve(positionKey: PositionKey): Resolution {
    val claim = mutex.withLock {
      // An in flight claim wins over residency: a resident key with a claim has been superseded.
      val existing = inFlight[positionKey]
      if (existing != null) {
        existing
      } else {
        val resident = tree[positionKey]
        if (resident != null) {
          tree.touch(positionKey)
          return Resolution(resident, hit = true)
        }
        installClaimUnlocked(positionKey, attempt = 1, seed = null)
      }
    }
    return Resolution(claim.await(), hit = false)
  }

  /** The resident node at [positionKey], without loading and without changing recency. */
  suspend fun peek(positionKey: PositionKey): Node? = mutex.withLock { tree[positionKey] }

  /**
   * Drops [positionKey] from the cache and marks any load of it in flight as stale. Call it only
   * after the durable write it reflects, or the retry reads the same row twice.
   */
  suspend fun invalidate(positionKey: PositionKey) {
    mutex.withLock {
      markUnlocked(positionKey)?.stale = true
      tree.removeNode(positionKey)
    }
  }

  /** Inserts or replaces [node], marking any load of its key in flight. */
  suspend fun put(node: Node) {
    mutex.withLock {
      markUnlocked(node.positionKey)?.replacement = node
      tree.put(node)
    }
  }

  /** Creates [positionKey] at [depth] if missing, lowering an existing entry's depth. */
  suspend fun ensure(positionKey: PositionKey, depth: Int) {
    mutex.withLock {
      lowerMarkedDepth(positionKey, depth)
      tree.ensure(positionKey, depth)
    }
  }

  /** Adds or replaces [edge], creating either endpoint if missing. */
  suspend fun upsertEdge(edge: Edge, fromDepth: Int) {
    mutex.withLock {
      // Both endpoints are marked here: a helper that marked only its own key would drop the
      // destination.
      markEdgeUnlocked(edge.from, Direction.OUTGOING, edge.move, edge, fromDepth)
      markEdgeUnlocked(edge.to, Direction.INCOMING, edge.move, edge, depthBelow(fromDepth))
      tree.upsertEdge(edge, fromDepth)
    }
  }

  /**
   * Removes the edge [from] + [move] from both endpoints.
   *
   * @param to Destination of the edge, or `null` when unknown. A known destination is marked too,
   *   so a load of it in flight cannot resurrect the edge.
   */
  suspend fun removeEdge(from: PositionKey, move: String, to: PositionKey?) {
    mutex.withLock {
      // Marked before the removal: OpeningTree.removeEdge returns early for a non resident origin,
      // and the mark must be set even then.
      markEdgeUnlocked(from, Direction.OUTGOING, move, null, null)
      if (to != null) markEdgeUnlocked(to, Direction.INCOMING, move, null, null)
      tree.removeEdge(from, move)
    }
  }

  /** Empties the cache and marks every load in flight as stale. */
  suspend fun clear() {
    mutex.withLock {
      for (positionKey in inFlight.keys) raced.getOrPut(positionKey) { RaceMark() }.stale = true
      tree.clear()
    }
  }

  /** Number of entries currently resident. */
  internal suspend fun residentCount(): Int = mutex.withLock { tree.residentCount() }

  /**
   * Starts a load of [positionKey] and records it in [inFlight]. The caller must hold [mutex].
   *
   * The load body reaches its finalization only by taking [mutex], so the claim is always recorded
   * before finalization can remove it, even on an unconfined dispatcher that starts the body
   * inline.
   */
  private fun installClaimUnlocked(
    positionKey: PositionKey,
    attempt: Int,
    seed: RaceMark?,
  ): Deferred<Node?> {
    if (seed != null) raced[positionKey] = seed
    val deferred = scope.async { runLoad(positionKey, attempt) }
    inFlight[positionKey] = deferred
    return deferred
  }

  /**
   * Loads [positionKey], stores the result, and retries once if the read was superseded. Runs
   * inside the claim's `async` body so a cancelled caller cannot skip either half.
   */
  private suspend fun runLoad(positionKey: PositionKey, attempt: Int): Node? {
    var loaded: Node? = null
    var loadedOk = false
    var candidate: Node? = null
    var retry: Deferred<Node?>? = null
    try {
      loaded = loader.load(positionKey)?.toNode()
      loadedOk = true
    } finally {
      mutex.withLock {
        // Release the claim before inserting, or the insert marks itself; install the retry after
        // the insert, or the insert marks the retry.
        inFlight.remove(positionKey)
        val mark = raced.remove(positionKey)
        if (!loadedOk) {
          // On attempt 2 the tree holds the superseded candidate, which must go with the failure.
          if (attempt == 2) tree.removeNode(positionKey)
        } else {
          candidate = reconcile(positionKey, loaded, mark)
          val resolved = candidate
          if (resolved == null) tree.removeNode(positionKey) else tree.put(resolved)
          if (mark != null && mark.stale && attempt == 1) {
            retry = installClaimUnlocked(positionKey, attempt = 2, seed = mark.copy(stale = false))
          }
        }
      }
    }
    val pending = retry
    return if (pending != null) pending.await() else candidate
  }

  /** Folds [mark] into [loaded], or returns `null` when the key must be dropped. */
  private fun reconcile(positionKey: PositionKey, loaded: Node?, mark: RaceMark?): Node? {
    if (mark == null) return loaded
    var base = reconcileBase(positionKey, loaded, mark) ?: return null
    if (mark.edits.isNotEmpty()) base = base.withEdits(mark.edits)
    val markedDepth = mark.depth
    // Only a smaller marked depth wins, since upsertEdge marks depths beyond the shortest path.
    if (markedDepth != null && markedDepth < base.depth) base = base.copy(depth = markedDepth)
    return base
  }

  /**
   * The node [mark] applies to: its replacement, else [loaded], else a fresh node if the mark adds
   * evidence the position exists. `null` otherwise.
   *
   * Only an added edge or a requested depth is evidence: a mark of removals alone over an absent
   * row leaves the key dropped, since an empty shell would be read as the root by
   * [Node.computeState].
   */
  private fun reconcileBase(positionKey: PositionKey, loaded: Node?, mark: RaceMark): Node? {
    mark.replacement?.let {
      return it
    }
    if (loaded != null) return loaded
    val exists = mark.edits.values.any { it != null } || mark.depth != null
    return if (exists) Node(positionKey = positionKey, depth = mark.depth ?: Int.MAX_VALUE)
    else null
  }

  /** The mark for [positionKey], or `null` when no load of it is in flight. */
  private fun markUnlocked(positionKey: PositionKey): RaceMark? {
    if (positionKey !in inFlight) return null
    return raced.getOrPut(positionKey) { RaceMark() }
  }

  private fun markEdgeUnlocked(
    positionKey: PositionKey,
    direction: Direction,
    move: String,
    edge: Edge?,
    depth: Int?,
  ) {
    val mark = markUnlocked(positionKey) ?: return
    mark.edits[TouchedEdge(direction, move)] = edge
    if (depth != null) mark.depth = minOf(mark.depth ?: depth, depth)
  }

  private fun lowerMarkedDepth(positionKey: PositionKey, depth: Int) {
    val mark = markUnlocked(positionKey) ?: return
    mark.depth = minOf(mark.depth ?: depth, depth)
  }
}

/** This node with [edits] applied to its edge maps, a `null` value removing that move. */
private fun Node.withEdits(edits: Map<TouchedEdge, Edge?>): Node {
  val outgoing = this.outgoing.toMutableMap()
  val incoming = this.incoming.toMutableMap()
  for ((touched, edge) in edits) {
    val target = if (touched.direction == Direction.OUTGOING) outgoing else incoming
    if (edge == null) target.remove(touched.move) else target[touched.move] = edge
  }
  return copy(outgoing = outgoing, incoming = incoming)
}

private fun DataMove.toEdge(): Edge =
  Edge(
    from = origin,
    move = move,
    to = destination,
    isGood = isGood,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
    ownIsGood = ownIsGood,
  )

/** Builds a [Node] from a persisted [DataNode], skipping deleted moves. */
private fun DataNode.toNode(): Node {
  val outgoing = mutableMapOf<String, Edge>()
  val incoming = mutableMapOf<String, Edge>()
  for (move in previousAndNextMoves.nextMoves.values) {
    if (move.isDeleted) continue
    outgoing[move.move] = move.toEdge()
  }
  for (move in previousAndNextMoves.previousMoves.values) {
    if (move.isDeleted) continue
    incoming[move.move] = move.toEdge()
  }
  return Node(
    positionKey = positionKey,
    outgoing = outgoing,
    incoming = incoming,
    depth = depth,
    cardState = cardState,
  )
}
