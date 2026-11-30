package proj.memorchess.axl.ui.components.board

import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.core.engine.Player

/**
 * A piece gliding from [from] to [to] while it is drawn above the board.
 *
 * [piece] is what is drawn during the glide, so a promoting pawn glides as a pawn and the promoted
 * piece appears on arrival. [capturedAt] is where the piece this move captures stands, if any: it
 * stays visible there until the glide ends.
 */
internal data class PieceSlide(
  val from: BoardLocation,
  val to: BoardLocation,
  val piece: ChessPiece,
  val capturedAt: BoardLocation?,
)

/** Pairs each tile that gained a piece in [after] with the tile that lost it in [before]. */
internal fun planSlides(
  before: Map<BoardLocation, ChessPiece?>,
  after: Map<BoardLocation, ChessPiece?>,
): List<PieceSlide> {
  val changed = after.keys.filter { before[it] != after[it] }
  val unmatchedDepartures = changed.filter { before[it] != null }.toMutableList()
  val matches = mutableListOf<Triple<BoardLocation, BoardLocation, ChessPiece>>()
  for (to in changed) {
    val arrived = after[to] ?: continue
    val from =
      unmatchedDepartures.firstOrNull { it != to && before[it] == arrived }
        ?: unmatchedDepartures.firstOrNull { it != to && isPromotion(before[it], arrived, to) }
        ?: continue
    unmatchedDepartures.remove(from)
    matches += Triple(from, to, checkNotNull(before[from]))
  }
  return matches.map { (from, to, piece) ->
    val capturedAt =
      if (to in unmatchedDepartures) to
      else unmatchedDepartures.firstOrNull { isEnPassantVictim(it, from, to, before, after) }
    PieceSlide(from, to, piece, capturedAt)
  }
}

private fun isPromotion(departed: ChessPiece?, arrived: ChessPiece, to: BoardLocation): Boolean =
  departed != null &&
    departed.kind == PieceKind.PAWN &&
    arrived.player == departed.player &&
    arrived.kind != PieceKind.PAWN &&
    arrived.kind != PieceKind.KING &&
    to.row == if (departed.player == Player.WHITE) LAST_ROW else 0

private fun isEnPassantVictim(
  victim: BoardLocation,
  from: BoardLocation,
  to: BoardLocation,
  before: Map<BoardLocation, ChessPiece?>,
  after: Map<BoardLocation, ChessPiece?>,
): Boolean {
  val capturer = before[from] ?: return false
  val forward = if (capturer.player == Player.WHITE) 1 else -1
  return capturer.kind == PieceKind.PAWN &&
    before[victim] == ChessPiece(PieceKind.PAWN, capturer.player.opponent) &&
    after[victim] == null &&
    victim.row == from.row &&
    victim.col == to.col &&
    to.row == from.row + forward
}

private const val LAST_ROW = 7
