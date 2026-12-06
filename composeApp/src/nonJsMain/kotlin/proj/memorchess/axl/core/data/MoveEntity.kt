package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil

/**
 * Room entity for a [DataMove]: derived from the manual hold and the tags, never synced.
 *
 * @property toRemember Effective marking: `true` to remember, `false` to counter.
 */
@Entity(
  tableName = "MoveEntity",
  primaryKeys = ["origin", "destination"],
  indices =
    [
      Index(value = ["toRemember"]),
      Index(value = ["destination"]),
    ],
)
data class MoveEntity(
  val origin: ByteArray,
  val destination: ByteArray,
  val move: String,
  val toRemember: Boolean,

  /** The date time at which the move was first added. */
  val createdAt: Instant = DateUtil.now(),
) {

  /** Converts to an [DataMove]. */
  fun toStoredMove(): DataMove =
    DataMove(
      origin.toPositionKey(),
      destination.toPositionKey(),
      move,
      moveMarkingOf(toRemember),
      createdAt,
    )

  companion object {
    /** Converts an [DataMove] to a [MoveEntity]. */
    fun convertToEntity(dataMove: DataMove): MoveEntity {
      return MoveEntity(
        dataMove.origin.toBytes(),
        dataMove.destination.toBytes(),
        dataMove.move,
        dataMove.storedMarking(),
        dataMove.createdAt,
      )
    }
  }
}
