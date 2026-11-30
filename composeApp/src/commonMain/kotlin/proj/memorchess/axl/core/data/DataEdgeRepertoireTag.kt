package proj.memorchess.axl.core.data

import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * A repertoire's tag on an edge. An edge can carry one tag per repertoire it belongs to.
 *
 * @property isGood The author's marking for an install tag, or `null` for a membership-only tag.
 */
data class DataEdgeRepertoireTag(
  val origin: PositionKey,
  val destination: PositionKey,
  val repertoireId: String,
  val move: String,
  val isGood: Boolean? = null,
  val isDeleted: Boolean = false,
  val updatedAt: Instant = DateUtil.now(),
  val originDevice: DeviceId,
  val deviceSeq: DeviceSeq,
)
