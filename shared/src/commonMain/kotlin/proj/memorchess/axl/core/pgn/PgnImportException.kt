package proj.memorchess.axl.core.pgn

/** Thrown when an import cannot be applied. The graph is left unchanged. */
open class PgnImportException(message: String, cause: Throwable? = null) :
  IllegalArgumentException(message, cause)

/**
 * Thrown when a PGN holds a move that is illegal in its position.
 *
 * @property san The illegal move as written in the PGN.
 * @property ply Position of the move in its line, counted from `1`.
 * @property game Position of the game in the PGN, counted from `1`.
 * @property line The moves from the start position to the illegal move, which comes last.
 */
class IllegalPgnMoveException(
  val san: String,
  val ply: Int,
  val game: Int,
  val line: List<String>,
  cause: Throwable?,
) : PgnImportException("Illegal move $san at ply $ply in game $game", cause)
