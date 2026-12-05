package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil

/**
 * Room entity for a [DataMove]: derived from the manual hold and the tags, never synced.
 *
 * @property isGood Effective marking.
 */
@Entity(
  tableName = "MoveEntity",
  primaryKeys = ["origin", "destination"],
  indices =
    [
      Index(value = ["isGood"]),
      Index(value = ["destination"]),
      Index(value = ["isDeleted"]),
    ],
)
data class MoveEntity(
  val origin: ByteArray,
  val destination: ByteArray,
  val move: String,
  val isGood: Boolean,

  /** Soft delete flag. */
  val isDeleted: Boolean = false,

  /** The date time at which the move was first added. */
  val createdAt: Instant = DateUtil.now(),
) {

  /** Converts to an [DataMove]. */
  fun toStoredMove(): DataMove =
    DataMove(
      origin.toPositionKey(),
      destination.toPositionKey(),
      move,
      isGood,
      isDeleted,
      createdAt,
    )

  companion object {
    /** Converts an [DataMove] to a [MoveEntity]. */
    fun convertToEntity(dataMove: DataMove): MoveEntity {
      val isGood = dataMove.isGood
      checkNotNull(isGood) {
        "A StoredMove must have a isGood value to be inserted into the database"
      }
      return MoveEntity(
        dataMove.origin.toBytes(),
        dataMove.destination.toBytes(),
        dataMove.move,
        isGood,
        dataMove.isDeleted,
        dataMove.createdAt,
      )
    }
  }
}
