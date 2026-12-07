package proj.memorchess.axl.core.graph

import kotlin.time.Instant
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.PositionKey

/**
 * Immutable edge of the [OpeningTree], the same instance held by both of its endpoints.
 *
 * @property marking Effective marking, [EdgeMarking.Unclassified] for an exploration move.
 * @property createdAt Moment the edge was first added. Preserved across re-upserts by [TreeStore].
 */
data class Edge(
  val from: PositionKey,
  val move: String,
  val to: PositionKey,
  val marking: EdgeMarking,
  val createdAt: Instant,
)
