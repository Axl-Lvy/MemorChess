package proj.memorchess.axl.core.graph

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Loads the immediate neighbours of a node in the background, so the next navigation step is a
 * cache hit. Does not recurse.
 *
 * @param scope Background scope the loads are launched on.
 */
class Prefetcher(private val cache: NodeCache, private val scope: CoroutineScope) {

  /** Starts loading each neighbour of [node]. */
  fun warmNeighbors(node: Node) {
    val targets =
      (node.outgoing.values.map { it.to } + node.incoming.values.map { it.from })
        .distinct()
        .filter { it != node.positionKey }
    for (key in targets) {
      scope.launch { cache.resolve(key) }
    }
  }
}
