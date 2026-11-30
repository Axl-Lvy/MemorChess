package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.PositionKey

/**
 * Bounded, least recently used cache of chess positions keyed by [PositionKey].
 *
 * A partial view: an absent key is a cache miss, not proof the position does not exist. Not thread
 * safe; [NodeCache] guards every access, so mutators must not be called from outside it.
 *
 * Recency is kept by removing and re-putting a key, since Kotlin Multiplatform has no access
 * ordered [LinkedHashMap] on every target. Edges are duplicated into both endpoints, so evicting a
 * node never corrupts a resident neighbour.
 *
 * @param capacity Most entries kept before evicting the least recently used.
 */
class OpeningTree(private val capacity: Int = MAX_CACHE_NODES) {

  private val positions = LinkedHashMap<PositionKey, Node>()

  /** The resident node for [positionKey], or `null`. Does not update recency. */
  operator fun get(positionKey: PositionKey): Node? = positions[positionKey]

  /** Number of resident entries. */
  internal fun residentCount(): Int = positions.size

  /** Empties the cache. Used only by [NodeCache.clear]. */
  internal fun clear() {
    positions.clear()
  }

  /** Marks [positionKey] as most recently used. No-op when it is not resident. */
  internal fun touch(positionKey: PositionKey) {
    val existing = positions.remove(positionKey) ?: return
    positions[positionKey] = existing
  }

  /** Returns the node at [positionKey], creating an empty one with the given [depth] if missing. */
  internal fun ensure(positionKey: PositionKey, depth: Int): Node {
    val existing = positions[positionKey]
    if (existing != null) {
      return if (depth < existing.depth) {
        existing.copy(depth = depth).also { put(it) }
      } else {
        touch(positionKey)
        existing
      }
    }
    val created = Node(positionKey = positionKey, depth = depth)
    put(created)
    return created
  }

  /** Inserts or replaces a node, then evicts least recently used entries beyond [capacity]. */
  internal fun put(node: Node) {
    positions.remove(node.positionKey)
    positions[node.positionKey] = node
    evictIfNeeded()
  }

  /** Removes the node at [positionKey], if any. Does not touch other nodes' edges. */
  internal fun removeNode(positionKey: PositionKey) {
    positions.remove(positionKey)
  }

  /** Adds or replaces [edge] in both endpoint nodes, creating missing endpoints on demand. */
  internal fun upsertEdge(edge: Edge, fromDepth: Int) {
    val from = ensure(edge.from, fromDepth)
    val to = ensure(edge.to, depthBelow(fromDepth))
    put(from.copy(outgoing = from.outgoing + (edge.move to edge)))
    put(to.copy(incoming = to.incoming + (edge.move to edge)))
  }

  /**
   * Removes the edge [from] + [move] from its resident endpoints. A no-op for a non resident
   * origin: the database delete is authoritative and a later resolve rebuilds it without the edge.
   */
  internal fun removeEdge(from: PositionKey, move: String) {
    val originNode = positions[from] ?: return
    val edge = originNode.outgoing[move] ?: return
    put(originNode.copy(outgoing = originNode.outgoing - move))
    val destinationNode = positions[edge.to]
    if (destinationNode != null) {
      put(destinationNode.copy(incoming = destinationNode.incoming - move))
    }
  }

  private fun evictIfNeeded() {
    while (positions.size > capacity) {
      val oldest = positions.keys.iterator().next()
      positions.remove(oldest)
    }
  }

  companion object {
    /** Default maximum number of resident nodes. */
    const val MAX_CACHE_NODES: Int = 512
  }
}

/**
 * The depth one ply below [depth], keeping [Int.MAX_VALUE] for a position the start does not reach.
 */
internal fun depthBelow(depth: Int): Int = if (depth == Int.MAX_VALUE) depth else depth + 1
