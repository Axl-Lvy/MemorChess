package proj.memorchess.axl.core.data

import kotlin.time.Instant
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * The user's own marking of the move from [origin] to [destination], synced as an
 * [proj.memorchess.axl.core.sync.EdgeSyncRow]. A tombstone's [marking] has no meaning.
 */
data class DataManualHold(
  val origin: PositionKey,
  val destination: PositionKey,
  val move: String,
  val marking: MoveMarking,
  val isDeleted: Boolean = false,
  val updatedAt: Instant,
  val originDevice: DeviceId,
  val deviceSeq: DeviceSeq,
)
