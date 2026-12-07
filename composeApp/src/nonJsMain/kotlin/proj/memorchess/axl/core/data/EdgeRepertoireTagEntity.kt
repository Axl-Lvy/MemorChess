package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/** Room entity representing a [DataEdgeRepertoireTag]. */
@Entity(
  tableName = "EdgeRepertoireTagEntity",
  primaryKeys = ["origin", "destination", "repertoireId"],
  indices =
    [
      Index(value = ["destination"]),
      Index(value = ["isDeleted"]),
      Index(value = ["updatedAt"]),
    ],
)
data class EdgeRepertoireTagEntity(
  val origin: ByteArray,
  val destination: ByteArray,
  val repertoireId: String,
  val move: String,
  val toRemember: Boolean? = null,
  val isDeleted: Boolean = false,
  val updatedAt: Instant = DateUtil.now(),
  val originDevice: String,
  val deviceSeq: Long,
) {

  fun toDataEdgeRepertoireTag(): DataEdgeRepertoireTag =
    DataEdgeRepertoireTag(
      origin = origin.toPositionKey(),
      destination = destination.toPositionKey(),
      repertoireId = repertoireId,
      move = move,
      marking = tagMarkingOf(toRemember),
      isDeleted = isDeleted,
      updatedAt = updatedAt,
      originDevice = DeviceId(originDevice),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  companion object {
    fun convertToEntity(tag: DataEdgeRepertoireTag): EdgeRepertoireTagEntity =
      EdgeRepertoireTagEntity(
        origin = tag.origin.toBytes(),
        destination = tag.destination.toBytes(),
        repertoireId = tag.repertoireId,
        move = tag.move,
        toRemember = tag.marking.toStored(),
        isDeleted = tag.isDeleted,
        updatedAt = tag.updatedAt,
        originDevice = tag.originDevice.value,
        deviceSeq = tag.deviceSeq.value,
      )
  }
}
