package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import kotlin.time.Instant
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/** Room entity for a [DataManualHold]. No foreign key: a hold can arrive before its positions. */
@Entity(
  tableName = "ManualHoldEntity",
  primaryKeys = ["origin", "destination"],
  indices = [Index(value = ["destination"])],
)
data class ManualHoldEntity(
  val origin: ByteArray,
  val destination: ByteArray,
  val move: String,
  val toRemember: Boolean,
  val isDeleted: Boolean,
  val updatedAt: Instant,
  val originDevice: String,
  val deviceSeq: Long,
) {

  /** Converts to a [DataManualHold]. */
  fun toDataManualHold(): DataManualHold =
    DataManualHold(
      origin = origin.toPositionKey(),
      destination = destination.toPositionKey(),
      move = move,
      marking = moveMarkingOf(toRemember),
      isDeleted = isDeleted,
      updatedAt = updatedAt,
      originDevice = DeviceId(originDevice),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  companion object {
    /** Converts a [DataManualHold] to a [ManualHoldEntity]. */
    fun convertToEntity(hold: DataManualHold): ManualHoldEntity =
      ManualHoldEntity(
        origin = hold.origin.toBytes(),
        destination = hold.destination.toBytes(),
        move = hold.move,
        toRemember = hold.marking.toStored(),
        isDeleted = hold.isDeleted,
        updatedAt = hold.updatedAt,
        originDevice = hold.originDevice.value,
        deviceSeq = hold.deviceSeq.value,
      )
  }
}
