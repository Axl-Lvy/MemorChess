package proj.memorchess.axl.ui.components.board

import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.ui.components.training.BoardContainer

/**
 * Training feedback the board renders together, instead of threading each value through
 * [BoardContainer], [Board] and [BoardGrid] one by one.
 *
 * @property playedSquare The square the last graded move landed on, or `null` before any move.
 * @property correctSquare The square the correct move lands on. Only set after a wrong attempt.
 * @property isCorrect Whether the move behind [attempt] was correct, or `null` before grading.
 *   Check for `null` explicitly rather than inferring it from [playedSquare] or [attempt].
 * @property attempt Monotonic counter of graded moves; a change drives every animation once.
 * @property hintSquares Squares outlined by a hint or reveal until the next move is played.
 */
data class BoardTrainingFeedback(
  val playedSquare: BoardLocation? = null,
  val correctSquare: BoardLocation? = null,
  val isCorrect: Boolean? = null,
  val attempt: Int = 0,
  val hintSquares: Set<BoardLocation> = emptySet(),
)
