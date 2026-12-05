package proj.memorchess.axl.ui.components.board

import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.ChessPiece

/**
 * A [piece] the player holds, picked up on [from]. [isTouch] is true when a finger holds it, so the
 * board draws it larger than the finger. [isReturning] is true while it glides back to [from] after
 * a drop that played nothing.
 */
internal data class PieceDrag(
  val from: BoardLocation,
  val piece: ChessPiece,
  val isTouch: Boolean,
  val isReturning: Boolean = false,
)
