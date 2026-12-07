package proj.memorchess.axl.core.graph

import co.touchlab.kermit.Logger
import proj.memorchess.axl.core.data.DESCENDANT_COUNT_CAP
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.PruneImpact
import proj.memorchess.axl.core.data.TaggedEdge
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceIdentity
import proj.memorchess.axl.core.sync.resolve
import proj.memorchess.axl.core.sync.toDataNode

/**
 * Single chokepoint for local mutation of the opening tree. Remote writes land through
 * [SyncApplier].
 *
 * Persistence is authoritative; [NodeCache] holds only a bounded working set. Mutations write
 * through the cache and persist. Unclassified exploration edges ([EdgeMarking.Unclassified]) stay
 * in the cache. The store holds no lock: [NodeCache] owns it, and a mutation's edits survive a load
 * of the same key already in flight.
 *
 * @param notifyDirty Called after a local write queues an outbox entry, so a push can be scheduled.
 */
class TreeStore(
  private val database: DatabaseQueryManager,
  private val cache: NodeCache,
  private val prefetcher: Prefetcher,
  private val trainable: TrainableProjection,
  private val tagStore: RepertoireTagStore,
  private val deviceIdentity: DeviceIdentity,
  private val notifyDirty: () -> Unit = {},
) {

  private val cleanup = HolderCleanup(database)
  private val holdStore = ManualHoldStore(database, deviceIdentity)
  private val depths = DepthSettler(database, cache)

  /** Resolves the node at [positionKey] through the cache, prefetching neighbours on a miss. */
  suspend fun node(positionKey: PositionKey): Node? {
    val (node, hit) = cache.resolve(positionKey)
    if (!hit && node != null) prefetcher.warmNeighbors(node)
    return node
  }

  /** The user's live manual hold on the edge from [from] to [to], or `null`. */
  suspend fun manualHold(from: PositionKey, to: PositionKey): DataManualHold? =
    holdStore.hold(from, to)

  /** The user's live manual holds on the edges arriving at [position], keyed by their origin. */
  suspend fun manualHoldsInto(position: PositionKey): Map<PositionKey, DataManualHold> =
    holdStore.holdsInto(position)

  /** The [NodeState] of [positionKey] reached from [arrivedFrom], or [NodeState.UNSAVED]. */
  suspend fun computeState(positionKey: PositionKey, arrivedFrom: PositionKey?): NodeState =
    node(positionKey)?.computeState(arrivedFrom) ?: NodeState.UNSAVED

  /** Depth of [positionKey], or [Int.MAX_VALUE] when it cannot be resolved. */
  suspend fun getDepth(positionKey: PositionKey): Int = node(positionKey)?.depth ?: Int.MAX_VALUE

  /** Measures what a recursive delete at [key] would remove, bounded by [cap]. */
  suspend fun pruneImpact(key: PositionKey, cap: Int = DESCENDANT_COUNT_CAP): PruneImpact =
    database.pruneImpact(key, cap)

  /** Ensures [positionKey] is cached at [depth], without persisting it. */
  suspend fun ensurePosition(positionKey: PositionKey, depth: Int) {
    cache.ensure(positionKey, depth)
  }

  /**
   * Adds or replaces the edge [from] -[move]-> [to], persisting it only when [marking] is not
   * [EdgeMarking.Unclassified].
   *
   * An existing edge keeps its [Edge.createdAt], so re-browsing a line does not reshuffle new
   * cards. The prior edge is resolved through [node], so this holds even when the origin was
   * evicted.
   *
   * @param marking Classification of the move. [EdgeMarking.Unclassified] means exploration only.
   * @return The [Edge] now present in the cache.
   */
  suspend fun addMove(
    from: PositionKey,
    move: String,
    to: PositionKey,
    marking: EdgeMarking,
    fromDepth: Int,
  ): Edge {
    val createdAt = node(from)?.outgoing?.get(move)?.createdAt ?: DateUtil.now()
    val edge =
      Edge(
        from = from,
        move = move,
        to = to,
        marking = marking,
        createdAt = createdAt,
      )
    // Load the destination first so an uncached node is not recreated empty and overwritten.
    node(to)
    cache.upsertEdge(edge, fromDepth)
    // An exploration move (unclassified) is never persisted, so it is no manual hold and takes no
    // seq. The hold follows the move rows, so a write that dies in between queues nothing.
    if (marking is MoveMarking) {
      val storedDepths = storedDepths(listOf(from, to))
      persistNode(from)
      persistNode(to)
      holdStore.write(from, to, move, marking)
      depths.lowerBelow(storedDepths.filter { (key, stored) -> cachedDepth(key) < stored }.keys)
      // [to]'s outgoing edges are unchanged, so only [from] needs recomputing.
      trainable.recompute(from)
      notifyDirty()
    }
    return edge
  }

  /** Adds every move in [moves] like [addMove], persisting all touched nodes in one batch. */
  suspend fun addMoves(moves: List<MoveInsertion>) {
    if (moves.isEmpty()) return
    val now = DateUtil.now()
    val staging = BatchStaging()
    val held = mutableListOf<Pair<MoveInsertion, MoveMarking>>()
    for (insertion in moves) {
      val createdAt = node(insertion.from)?.outgoing?.get(insertion.move)?.createdAt ?: now
      val edge =
        Edge(
          from = insertion.from,
          move = insertion.move,
          to = insertion.to,
          marking = insertion.marking,
          createdAt = createdAt,
        )
      when (val marking = insertion.marking) {
        EdgeMarking.Unclassified -> cache.upsertEdge(edge, insertion.fromDepth)
        is MoveMarking -> {
          staging.upsertEdge(edge, insertion.fromDepth)
          held += insertion to marking
        }
      }
    }
    if (staging.isEmpty()) return
    val touched = staging.persist()
    // After the move rows, like [addMove].
    for ((insertion, marking) in held) {
      holdStore.write(insertion.from, insertion.to, insertion.move, marking, now)
    }
    depths.lowerBelow(staging.lowered())
    for (origin in touched) trainable.recompute(origin)
    notifyDirty()
  }

  /**
   * Installs [moves] as holds of [repertoireId], replacing its earlier holds. No manual hold is
   * created, and no move is queued for push: only the tags and positions travel.
   */
  suspend fun install(repertoireId: String, moves: List<InstalledMove>) {
    if (moves.isEmpty()) return
    val dropped = droppedBy(repertoireId, moves.map { TaggedEdge(it.from, it.to, it.move) })
    for (move in moves) {
      tagStore.tagInstalled(move.from, move.to, repertoireId, move.move, move.marking)
    }
    val now = DateUtil.now()
    val staging = BatchStaging()
    for (move in moves) {
      val prior = priorEdge(move.from, move.move)
      val hold = holdStore.hold(move.from, move.to)
      val effective =
        effectiveMarking(
          hold?.marking,
          database.getTags(move.from, move.to).map { it.marking }.filterIsInstance<MoveMarking>(),
        )
      if (effective == EdgeMarking.Unclassified) continue
      val edge =
        Edge(
          from = move.from,
          move = move.move,
          to = move.to,
          marking = effective,
          createdAt = prior?.createdAt ?: now,
        )
      staging.upsertEdge(edge, move.fromDepth)
    }
    val touched = staging.persist()
    depths.lowerBelow(staging.lowered())
    for (origin in touched) trainable.recompute(origin)
    notifyDirty()
    releaseHolds(repertoireId, dropped)
  }

  /** Number of moves an [install] of [edges] for [repertoireId] would delete. */
  suspend fun previewInstall(repertoireId: String, edges: List<TaggedEdge>): Int {
    val dropped = droppedBy(repertoireId, edges)
    if (dropped.isEmpty()) return 0
    return cleanup
      .plan(dropped, HoldOverlay(repertoireId, dropped.toSet(), edges.toSet()))
      .moves
      .size
  }

  /**
   * The edges [repertoireId] holds that [edges] no longer contains. Membership tags the user added
   * by saving while scoped are not holds, so they stay.
   */
  private suspend fun droppedBy(repertoireId: String, edges: List<TaggedEdge>): List<TaggedEdge> {
    val kept = edges.map { it.origin to it.destination }.toSet()
    return tagStore.edgesTaggedWith(repertoireId).filter {
      (it.origin to it.destination) !in kept &&
        tagStore.markings(it.origin, it.destination)[repertoireId] is MoveMarking
    }
  }

  /** The persisted edge for [move] from [from], whose `createdAt` an install keeps. */
  private suspend fun priorEdge(from: PositionKey, move: String): Edge? {
    val live = node(from)?.outgoing?.get(move)
    if (live != null && live.marking != EdgeMarking.Unclassified) return live
    val stored =
      database.getPositionIncludingDeleted(from)?.previousAndNextMoves?.nextMoves?.get(move)
        ?: return null
    return Edge(
      from = stored.origin,
      move = stored.move,
      to = stored.destination,
      marking = stored.marking,
      createdAt = stored.createdAt,
    )
  }

  /** Gives every move of [edges] the user does not hold yet a manual hold, at its marking. */
  suspend fun holdManually(edges: List<TaggedEdge>) {
    for (tagged in edges) {
      val origin = node(tagged.origin) ?: continue
      val edge = origin.outgoing[tagged.move] ?: continue
      val marking = edge.marking as? MoveMarking ?: continue
      if (holdStore.hold(edge.from, edge.to) != null) continue
      addMove(edge.from, edge.move, edge.to, marking, origin.depth)
    }
  }

  /**
   * Forks [sourceId] into [newId], holding its moves so the fork survives the source's uninstall.
   *
   * @throws IllegalArgumentException if [newId] is blank or contains a comma.
   */
  suspend fun fork(sourceId: String, newId: String, newName: String, color: RepertoireColor?) {
    holdManually(tagStore.edgesTaggedWith(sourceId))
    tagStore.fork(sourceId, newId, newName, color)
  }

  /** Number of moves [uninstall] of [repertoireId] would delete. */
  suspend fun previewUninstall(repertoireId: String): Int {
    val edges = tagStore.edgesTaggedWith(repertoireId)
    return cleanup.plan(edges, HoldOverlay(repertoireId, edges.toSet(), emptySet())).moves.size
  }

  /**
   * Uninstalls [repertoireId], deleting the moves and positions no other holder keeps.
   *
   * @throws IllegalArgumentException if [repertoireId] is not an installed repertoire.
   */
  suspend fun uninstall(repertoireId: String) {
    val registered = tagStore.repertoire(repertoireId)
    require(registered?.installedVersion != null) { "$repertoireId is not an installed repertoire" }
    // Unregister last so an interrupted uninstall stays installed and can be retried.
    releaseHolds(repertoireId, tagStore.edgesTaggedWith(repertoireId))
    tagStore.unregister(registered)
  }

  /**
   * Removes [repertoireId]'s holds on [edges] and applies the [HolderCleanup] plan. Unheld moves
   * are deleted locally without an outbox entry, since every device derives move existence from the
   * holders; a removed manual hold, a tag and a deleted position are queued for push.
   */
  private suspend fun releaseHolds(repertoireId: String, edges: List<TaggedEdge>) {
    if (edges.isEmpty()) return
    for (edge in edges) tagStore.untag(edge.origin, edge.destination, repertoireId)
    val plan = cleanup.plan(edges)
    val deleted = plan.moves.map { TaggedEdge(it.origin, it.destination, it.move) }.toSet()
    for (move in plan.remarked) database.writeDerivedMove(move)
    val now = DateUtil.now()
    for (move in plan.moves) {
      tagStore.tombstoneTags(move.origin, move.destination)
      if (database.getHold(move.origin, move.destination) != null) {
        database.deleteMove(
          move.origin,
          move.move,
          deviceIdentity.originDevice,
          deviceIdentity.nextDeviceSeq(),
          now,
        )
      } else {
        database.removeDerivedMove(move.origin, move.destination)
      }
    }
    for (position in plan.positions) {
      database.deletePosition(
        position,
        deviceIdentity.originDevice,
        deviceIdentity.nextDeviceSeq(),
        now,
      )
      trainable.clear(position)
    }
    depths.raise(plan.moves.map { it.destination })
    val touched = linkedSetOf<PositionKey>()
    for (edge in edges + deleted) {
      touched += edge.origin
      touched += edge.destination
    }
    for (position in touched) cache.invalidate(position)
    val survivingOrigins =
      (edges.map { it.origin } + deleted.map { it.origin }).toSet() - plan.positions.toSet()
    for (origin in survivingOrigins) {
      refreshHasMoveToRemember(origin)
      trainable.recompute(origin)
    }
    notifyDirty()
  }

  /** Re-derives the stored [DataNode.hasMoveToRemember] of [origin], without an outbox entry. */
  private suspend fun refreshHasMoveToRemember(origin: PositionKey) {
    val node = database.getPosition(origin) ?: return
    val recomputed =
      node.previousAndNextMoves.nextMoves.values.any { it.marking == MoveMarking.TO_REMEMBER }
    if (recomputed != node.hasMoveToRemember) {
      database.applyRemoteNode(node.copy(hasMoveToRemember = recomputed))
    }
  }

  /**
   * Imports [graph], a file read by [GraphSerializer.parse], as manual holds stamped with this
   * device's identity, so the same file imported on two devices converges.
   *
   * Each edge of the file becomes one manual hold row with its own stamp. `updatedAt` stays as the
   * file recorded it, so a restore still loses to a newer edit, and a timestamp tie resolves by
   * `originDevice`.
   */
  suspend fun importGraph(graph: ParsedGraph) {
    val nodes = graph.toDataNodes(deviceIdentity::nextStamp)
    if (nodes.isEmpty()) return

    database.insertNodes(*nodes.toTypedArray())
    for (hold in graph.holds(deviceIdentity::nextStamp)) database.insertHold(hold)
    // Invalidate after the durable write, or a retry would read the superseded row.
    for (node in nodes) cache.invalidate(node.positionKey)
    notifyDirty()
  }

  /**
   * Stores [cardState] on the node at [positionKey] and persists it, skipping unknown positions.
   */
  suspend fun updateCardState(positionKey: PositionKey, cardState: CardState) {
    val existing = node(positionKey)
    if (existing == null) {
      LOGGER.w { "Skipping card state update for unknown position $positionKey" }
      return
    }
    cache.put(existing.copy(cardState = cardState))
    persistNode(positionKey)
    // The edges are unchanged, but the trainable rows must track the latest review.
    trainable.recompute(positionKey)
    notifyDirty()
  }

  /**
   * Deletes the move [move] leaving [from], keeping the derived `hasMoveToRemember` of [from] and
   * the depths below it current. The edge and the surviving [from] node are marked dirty by the
   * database call that writes their row.
   */
  suspend fun deleteMove(from: PositionKey, move: String) {
    // Resolve through node() so an evicted from is loaded; persistNode(from) is a no-op on a miss.
    val destination = node(from)?.outgoing?.get(move)?.to
    cache.removeEdge(from, move, destination)
    val seq = deviceIdentity.nextDeviceSeq()
    database.deleteMove(from, move, deviceIdentity.originDevice, seq, DateUtil.now())
    persistNode(from)
    if (destination != null) depths.raise(listOf(destination))
    // Tombstone the tags before recomputing so the deleted edge's tags are excluded.
    if (destination != null) tagStore.tombstoneTags(from, destination)
    trainable.recompute(from)
    notifyDirty()
  }

  /**
   * Deletes the node at [positionKey] and every incident edge, in the cache and the database. The
   * target is resolved through [node] so its edges can patch neighbours even if it was evicted; the
   * database is authoritative and the cache patches are best effort. Every row written here is
   * marked dirty by the database call that writes it.
   */
  suspend fun deleteNode(positionKey: PositionKey) {
    val node = node(positionKey)
    val survivingOrigins = mutableSetOf<PositionKey>()
    if (node != null) {
      for (edge in node.outgoing.values) tagStore.tombstoneTags(positionKey, edge.to)
      for (edge in node.incoming.values) tagStore.tombstoneTags(edge.from, positionKey)
    }
    val seq = deviceIdentity.nextDeviceSeq()
    // Write to the database before patching the cache, so the invalidation sees the deleted row.
    database.deletePosition(positionKey, deviceIdentity.originDevice, seq, DateUtil.now())
    trainable.clear(positionKey)
    if (node != null) {
      for (edge in node.outgoing.values.toList()) {
        cache.removeEdge(positionKey, edge.move, edge.to)
      }
      for (edge in node.incoming.values.toList()) {
        cache.removeEdge(edge.from, edge.move, positionKey)
        survivingOrigins += edge.from
      }
      cache.invalidate(positionKey)
    }
    for (origin in survivingOrigins) {
      persistNode(origin)
      trainable.recompute(origin)
    }
    if (node != null) depths.raise(node.outgoing.values.map { it.to })
    notifyDirty()
  }

  /** Persists the cached node at [positionKey], if it is still cached. */
  private suspend fun persistNode(positionKey: PositionKey) {
    val node = cache.peek(positionKey) ?: return
    database.insertNodes(node.toDataNode())
  }

  /**
   * The stored depth of each of [keys] that has a row. Read from the database, not the cache, since
   * an unsaved exploration move already lowers the cached depth.
   */
  private suspend fun storedDepths(keys: Collection<PositionKey>): Map<PositionKey, Int> =
    keys.mapNotNull { key -> database.getPosition(key)?.let { key to it.depth } }.toMap()

  private suspend fun cachedDepth(key: PositionKey): Int = cache.peek(key)?.depth ?: Int.MAX_VALUE

  /**
   * Positions a batch write touches, staged outside the bounded cache until written. Each is seeded
   * from its persisted row, so an existing position keeps its card state and edges.
   */
  private inner class BatchStaging {
    private val tree = OpeningTree(capacity = Int.MAX_VALUE)
    private val touched = linkedSetOf<PositionKey>()
    private val priorDepths = mutableMapOf<PositionKey, Int>()

    fun isEmpty(): Boolean = touched.isEmpty()

    /** The staged positions that already had a row and are now shallower than that row. */
    fun lowered(): List<PositionKey> =
      priorDepths.filter { (key, prior) -> checkNotNull(tree[key]).depth < prior }.keys.toList()

    /** Adds or replaces [edge] in the staged positions. */
    suspend fun upsertEdge(edge: Edge, fromDepth: Int) {
      seed(edge.from)
      seed(edge.to)
      tree.upsertEdge(edge, fromDepth)
    }

    /** Writes every staged position in one batch and invalidates them in the cache. */
    suspend fun persist(): Set<PositionKey> {
      val nodes = touched.map { checkNotNull(tree[it]).toDataNode() }
      database.insertNodes(*nodes.toTypedArray())
      for (positionKey in touched) cache.invalidate(positionKey)
      return touched
    }

    private suspend fun seed(positionKey: PositionKey) {
      if (!touched.add(positionKey)) return
      node(positionKey)?.let { tree.put(it) }
      priorDepths += storedDepths(listOf(positionKey))
    }
  }

  /** Builds the [DataNode] to persist for this cached [Node], with a fresh write sequence. */
  private suspend fun Node.toDataNode(): DataNode =
    DataNode(
      positionKey = positionKey,
      previousAndNextMoves =
        PreviousAndNextMoves(
          previousMoves = incoming.values.filter { it.isHeld() }.map { it.toDataMove() },
          nextMoves = outgoing.values.filter { it.isHeld() }.map { it.toDataMove() },
        ),
      cardState = cardState,
      depth = depth,
      hasMoveToRemember = outgoing.values.any { it.marking == MoveMarking.TO_REMEMBER },
      createdAt = incoming.values.minOfOrNull { it.createdAt } ?: DateUtil.now(),
      updatedAt = DateUtil.now(),
      originDevice = deviceIdentity.originDevice,
      deviceSeq = deviceIdentity.nextDeviceSeq(),
    )
}

/** One move to insert through [TreeStore.addMoves], as in [TreeStore.addMove]. */
data class MoveInsertion(
  val from: PositionKey,
  val move: String,
  val to: PositionKey,
  val marking: EdgeMarking,
  val fromDepth: Int,
)

/** One move to write through [TreeStore.install]. [marking] is the author's marking. */
data class InstalledMove(
  val from: PositionKey,
  val move: String,
  val to: PositionKey,
  val marking: MoveMarking,
  val fromDepth: Int,
)

private fun Edge.toDataMove(): DataMove =
  DataMove(
    origin = from,
    destination = to,
    move = move,
    marking = marking,
    createdAt = createdAt,
  )

private fun Edge.isHeld(): Boolean = marking != EdgeMarking.Unclassified

private val LOGGER = Logger.withTag("TreeStore")
