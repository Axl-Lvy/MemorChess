package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * Room entity for a [DataMove].
 *
 * @property isGood Effective marking, derived locally and never synced.
 * @property ownIsGood The user's own marking, or `null` without a manual hold.
 */
@Entity(
  tableName = "MoveEntity",
  primaryKeys = ["origin", "destination"],
  indices =
    [
      Index(value = ["isGood"]),
      Index(value = ["destination"]),
      Index(value = ["isDeleted"]),
      Index(value = ["updatedAt"]),
    ],
)
data class MoveEntity(
  val origin: ByteArray,
  val destination: ByteArray,
  val move: String,
  val isGood: Boolean,
  val ownIsGood: Boolean? = null,

  /** Soft delete flag. */
  val isDeleted: Boolean = false,

  /** The date time at which the move was first added. */
  val createdAt: Instant = DateUtil.now(),

  /** The date time of the last update. */
  val updatedAt: Instant = DateUtil.now(),

  /** Device that wrote this version. See [proj.memorchess.axl.core.sync.DeviceIdentity]. */
  val originDevice: String = "",

  /** That device's write counter at the time. */
  val deviceSeq: Long = 0L,
) {

  /** Converts to an [DataMove]. */
  fun toStoredMove(): DataMove {
    return DataMove(
      PositionKeyCodec.decode(origin),
      PositionKeyCodec.decode(destination),
      move,
      isGood,
      ownIsGood,
      isDeleted,
      createdAt,
      updatedAt,
      holdStampOrNull(),
    )
  }

  /** The manual-hold stamp, or `null` when the empty device id marks a move nobody held. */
  private fun holdStampOrNull(): WriteStamp? =
    if (originDevice.isEmpty()) null else WriteStamp(DeviceId(originDevice), DeviceSeq(deviceSeq))

  companion object {
    /** Converts an [DataMove] to a [MoveEntity]. */
    fun convertToEntity(dataMove: DataMove): MoveEntity {
      val isGood = dataMove.isGood
      checkNotNull(isGood) {
        "A StoredMove must have a isGood value to be inserted into the database"
      }
      return MoveEntity(
        PositionKeyCodec.encode(dataMove.origin),
        PositionKeyCodec.encode(dataMove.destination),
        dataMove.move,
        isGood,
        dataMove.ownIsGood,
        dataMove.isDeleted,
        dataMove.createdAt,
        dataMove.updatedAt,
        dataMove.holdStamp?.originDevice?.value ?: "",
        dataMove.holdStamp?.deviceSeq?.value ?: 0L,
      )
    }
  }
}
