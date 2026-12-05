package proj.memorchess.axl.core.data

import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil

/**
 * Move that can be stored in [DatabaseQueryManager]. Derived from the user's manual hold and the
 * repertoire tags; it has no stamp and never syncs.
 */
data class DataMove(
  /** Origin position of the move */
  val origin: PositionKey,

  /** Destination position of the move */
  val destination: PositionKey,

  /** The move in standard notation */
  val move: String,

  /**
   * The effective marking, derived from the manual hold and the installed repertoires holding the
   * move. A bad move is still stored, since the user has to learn to counter it.
   */
  val isGood: Boolean? = null,

  /** Whether the move has been deleted. */
  val isDeleted: Boolean = false,

  /** When the move was first added. Excluded from equality. */
  val createdAt: Instant = DateUtil.now(),
) {

  override fun equals(other: Any?) =
    other is DataMove && EssentialData(this) == EssentialData(other)

  override fun hashCode() = EssentialData(this).hashCode()

  override fun toString() =
    EssentialData(this).toString().replaceFirst("EssentialData", "StoredMove")

  private data class EssentialData(
    val origin: PositionKey,
    val destination: PositionKey,
    val move: String,
    val isGood: Boolean?,
    val isDeleted: Boolean,
  ) {
    constructor(
      storedNode: DataMove,
    ) : this(
      storedNode.origin,
      storedNode.destination,
      storedNode.move,
      storedNode.isGood,
      storedNode.isDeleted,
    )
  }
}
