package proj.memorchess.axl.core.engine

/** A move on the board, given by the square the piece left and the square it landed on. */
data class BoardMove(val from: BoardLocation, val to: BoardLocation)
