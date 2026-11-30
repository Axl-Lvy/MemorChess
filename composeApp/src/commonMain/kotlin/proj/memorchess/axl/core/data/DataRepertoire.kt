package proj.memorchess.axl.core.data

import kotlin.time.Instant
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * A repertoire registry row.
 *
 * @property color The side of the repertoire, or `null` when it mixes both.
 * @property installedVersion Catalog version installed under [id], or `null` if the user created
 *   it.
 */
data class DataRepertoire(
  val id: String,
  val name: String,
  val color: RepertoireColor?,
  val installedVersion: Int? = null,
  val isDeleted: Boolean = false,
  val updatedAt: Instant = DateUtil.now(),
  val originDevice: DeviceId,
  val deviceSeq: DeviceSeq,
)
