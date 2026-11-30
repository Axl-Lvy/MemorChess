package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey

/**
 * Keeps each stored depth equal to the shortest distance from the start through live moves, with
 * [Int.MAX_VALUE] for a position the start does not reach.
 *
 * Depth is local only, so it is written without an outbox entry, and every changed position is
 * invalidated in [cache] so that a later write does not persist the old depth again.
 */
internal class DepthSettler(
  private val database: DatabaseQueryManager,
  private val cache: NodeCache,
) {

  /** Lowers [position] to what its live parents give it, then its descendants in turn. */
  suspend fun lower(position: PositionKey) = lowerFrom(listOf(position))

  /** Lowers the descendants of [positions] after a write lowered their own depth. */
  suspend fun lowerBelow(positions: Collection<PositionKey>) =
    lowerFrom(positions.flatMap { database.getPosition(it)?.liveChildren().orEmpty() })

  private suspend fun lowerFrom(positions: Collection<PositionKey>) {
    val pending = ArrayDeque(positions)
    while (pending.isNotEmpty()) {
      val node = database.getPosition(pending.removeFirst()) ?: continue
      val derived = derivedDepth(node) ?: continue
      if (derived >= node.depth) continue
      write(node, derived)
      pending += node.liveChildren()
    }
  }

  /**
   * Re-derives the depth of [positions] after a live move into them was removed, raising them and
   * their descendants when their shortest path got longer.
   *
   * A plain raise would loop forever on a cycle cut off from the start, so this runs in two passes.
   * The first sets every position that lost its shortest path to [Int.MAX_VALUE]. The second lowers
   * them again from the parents that still reach the start.
   */
  suspend fun raise(positions: Collection<PositionKey>) {
    val cut = linkedSetOf<PositionKey>()
    val pending = ArrayDeque(positions)
    while (pending.isNotEmpty()) {
      val key = pending.removeFirst()
      if (key == PositionKey.START_POSITION || key in cut) continue
      val node = database.getPosition(key) ?: continue
      if (node.depth == Int.MAX_VALUE || keepsItsShortestPath(node)) continue
      write(node, Int.MAX_VALUE)
      cut += key
      pending += node.liveChildren()
    }
    for (key in cut) lower(key)
  }

  /** Whether a live parent still sits one ply above [node]. */
  private suspend fun keepsItsShortestPath(node: DataNode): Boolean =
    node.liveParents().any { database.getPosition(it)?.depth == node.depth - 1 }

  /** The depth [node]'s live parents give it, or `null` when none is reachable from the start. */
  private suspend fun derivedDepth(node: DataNode): Int? {
    if (node.positionKey == PositionKey.START_POSITION) return 0
    return node
      .liveParents()
      .mapNotNull { database.getPosition(it)?.depth?.takeIf { depth -> depth != Int.MAX_VALUE } }
      .minOrNull()
      ?.plus(1)
  }

  private suspend fun write(node: DataNode, depth: Int) {
    database.applyRemoteNode(node.copy(depth = depth))
    cache.invalidate(node.positionKey)
  }

  private fun DataNode.liveParents(): List<PositionKey> =
    previousAndNextMoves.previousMoves.values.filter { !it.isDeleted }.map { it.origin }

  private fun DataNode.liveChildren(): List<PositionKey> =
    previousAndNextMoves.nextMoves.values.filter { !it.isDeleted }.map { it.destination }
}
