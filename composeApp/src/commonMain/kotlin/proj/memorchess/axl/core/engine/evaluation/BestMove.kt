package proj.memorchess.axl.core.engine.evaluation

import proj.memorchess.axl.core.engine.BoardLocation

/** The engine's recommended move. */
data class BestMove(val from: BoardLocation, val to: BoardLocation) {
  companion object {
    private const val MIN_UCI_LENGTH = 4

    /**
     * Parses a UCI move such as "e2e4". Promotion suffixes are ignored.
     *
     * @return The parsed move, or `null` if the string is malformed.
     */
    fun fromUci(uci: String): BestMove? {
      if (uci.length < MIN_UCI_LENGTH) return null
      val fromCol = uci[0] - 'a'
      val fromRow = uci[1] - '1'
      val toCol = uci[2] - 'a'
      val toRow = uci[3] - '1'
      if (fromCol !in 0..7 || fromRow !in 0..7 || toCol !in 0..7 || toRow !in 0..7) return null
      return BestMove(BoardLocation(fromRow, fromCol), BoardLocation(toRow, toCol))
    }
  }
}
