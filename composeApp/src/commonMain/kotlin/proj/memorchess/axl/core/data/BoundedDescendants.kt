package proj.memorchess.axl.core.data

/**
 * Breadth-first walk over the positions a recursive delete from [root] would remove, stopping at
 * [cap]. Shared by every [DatabaseQueryManager] backend. [root] must exist and be live.
 *
 * The result holds exactly [cap] positions once reached, so callers can render "[cap]+".
 * [liveSingleParentChildren] yields the live children of a position whose only parent is inside the
 * subtree; a position an outside parent also reaches survives a delete and is left alone.
 */
internal suspend fun cappedDescendants(
  root: PositionKey,
  cap: Int,
  liveSingleParentChildren: suspend (PositionKey) -> List<PositionKey>,
): Set<PositionKey> {
  if (cap <= 0) return emptySet()
  val visited = mutableSetOf(root)
  val queue = ArrayDeque<PositionKey>()
  queue.addLast(root)
  while (queue.isNotEmpty() && visited.size < cap) {
    for (child in liveSingleParentChildren(queue.removeFirst())) {
      if (!visited.add(child)) continue
      if (visited.size >= cap) break
      queue.addLast(child)
    }
  }
  return visited
}
