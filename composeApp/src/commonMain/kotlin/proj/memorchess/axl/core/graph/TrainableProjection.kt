package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey

/**
 * Keeps each position's trainable repertoire rows in step with its live good outgoing edges. Reads
 * tags straight from the database, so it does not depend on [RepertoireTagStore].
 */
class TrainableProjection(
  private val database: DatabaseQueryManager,
  private val cache: NodeCache,
) {

  /** Rewrites [origin]'s trainable rows, one per repertoire with a live good outgoing edge. */
  suspend fun recompute(origin: PositionKey) {
    val resolved = cache.resolve(origin).node ?: return
    val repertoireIds = mutableSetOf<String>()
    for (edge in resolved.outgoing.values) {
      if (edge.isGood != true || edge.isDeleted) continue
      repertoireIds += database.getTags(edge.from, edge.to).map { it.repertoireId }
    }
    database.replaceTrainableRepertoires(origin, repertoireIds, resolved.cardState.lastReview)
  }

  /** Empties [positionKey]'s row set, for a position that is being deleted. */
  suspend fun clear(positionKey: PositionKey) {
    database.replaceTrainableRepertoires(positionKey, emptySet(), null)
  }
}
