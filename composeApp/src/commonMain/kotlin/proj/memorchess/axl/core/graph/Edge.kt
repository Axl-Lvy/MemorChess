package proj.memorchess.axl.core.graph

import kotlin.time.Instant
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.WriteStamp

/**
 * Immutable edge of the [OpeningTree], the same instance held by both of its endpoints.
 *
 * @property isGood Effective marking, or `null` for an unclassified exploration move.
 * @property createdAt Moment the edge was first added. Preserved across re-upserts by [TreeStore].
 * @property updatedAt Last write time, stamped by [TreeStore]. Required from every caller so a
 *   hidden clock read cannot make otherwise equal edges differ.
 * @property ownIsGood The user's own marking, or `null` when the user holds no manual hold.
 * @property holdStamp The stamp of the user's manual hold, or `null` when the user never held the
 *   move.
 */
data class Edge(
  val from: PositionKey,
  val move: String,
  val to: PositionKey,
  val isGood: Boolean?,
  val createdAt: Instant,
  val updatedAt: Instant,
  val isDeleted: Boolean = false,
  val ownIsGood: Boolean? = null,
  val holdStamp: WriteStamp?,
)
