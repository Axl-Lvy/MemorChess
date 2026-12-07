package proj.memorchess.axl.core.data

import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * A position as stored in the database, with its moves and scheduling state. Equality ignores the
 * derived and stamp fields.
 *
 * @property depth Shortest depth from the root. Defaults to [Int.MAX_VALUE], so an unset value
 *   sorts last in the new card order instead of jumping the queue.
 * @property hasMoveToRemember Derived: whether a live outgoing move is to remember. The persistence
 *   layer recomputes it on every write, so a supplied value only matters for a node with no moves
 *   yet.
 * @property createdAt Derived: when the position was first reached.
 */
data class DataNode(
  val positionKey: PositionKey,
  val previousAndNextMoves: PreviousAndNextMoves,
  val cardState: CardState,
  val depth: Int = Int.MAX_VALUE,
  val updatedAt: Instant = DateUtil.now(),
  val isDeleted: Boolean = false,
  val hasMoveToRemember: Boolean = false,
  val createdAt: Instant = DateUtil.now(),
  val originDevice: DeviceId,
  val deviceSeq: DeviceSeq,
) {

  override fun equals(other: Any?) =
    other is DataNode && EssentialData(this) == EssentialData(other)

  override fun hashCode() = EssentialData(this).hashCode()

  override fun toString() =
    EssentialData(this).toString().replaceFirst("EssentialData", "StoredNode")

  private data class EssentialData(
    val positionKey: PositionKey,
    val previousAndNextMoves: PreviousAndNextMoves,
    val cardState: CardState,
    val isDeleted: Boolean,
  ) {
    constructor(
      dataNode: DataNode,
    ) : this(
      dataNode.positionKey,
      dataNode.previousAndNextMoves,
      dataNode.cardState,
      dataNode.isDeleted,
    )
  }
}
