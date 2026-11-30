package proj.memorchess.axl.ui.components.board

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import kotlin.time.Duration
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.BoardMove
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.core.interactions.InteractionsManager
import proj.memorchess.axl.ui.theme.KineticMotion

/**
 * Holds and manages the state of the chess board grid for UI rendering and interactions.
 *
 * @property interactionsManager The manager handling board interactions and game state.
 */
class BoardGridState(val inverted: Boolean, val interactionsManager: InteractionsManager) {
  /** Maps each board location to the piece the engine has there, or null if empty. */
  val tileToPiece = mutableStateMapOf<BoardLocation, ChessPiece?>()

  /**
   * Maps each board location to the piece drawn on its tile right now. It differs from
   * [tileToPiece] only while a move slides: the arrival tile is empty or still shows the captured
   * piece.
   */
  val displayedPieces = mutableStateMapOf<BoardLocation, ChessPiece?>()

  /** Pieces currently gliding, drawn above [displayedPieces]. */
  internal val slides = mutableStateListOf<PieceSlide>()

  /** Returns the currently selected tile coordinates, or null if none is selected. */
  val selectedTile: Pair<Int, Int>?
    get() = interactionsManager.selectedTile

  /** The move that led to the position on the board, or `null` when it is not known. */
  val lastMove: BoardMove?
    get() = interactionsManager.lastMove

  /** Squares the selected piece can legally move to, empty when nothing is selected. */
  val legalTargets: Set<BoardLocation>
    get() = interactionsManager.legalTargets

  /** The [legalTargets] that hold a piece to capture. */
  val captureTargets: Set<BoardLocation>
    get() = legalTargets.filterTo(mutableSetOf()) { tileToPiece[it] != null }

  init {
    for (row in 0..7) {
      for (col in 0..7) {
        val piece = interactionsManager.engine.pieceAt(row, col)
        tileToPiece[BoardLocation(row, col)] = piece
        displayedPieces[BoardLocation(row, col)] = piece
      }
    }
    interactionsManager.registerCallBack {
      if (it) {
        updateTilesWithAnimation()
      } else {
        updateTilesWithoutAnimation()
      }
    }
  }

  /**
   * Handles a tile click event and delegates to the interactions manager.
   *
   * @param coords The coordinates of the clicked tile.
   */
  suspend fun onTileClick(coords: Pair<Int, Int>) {
    interactionsManager.clickOnTile(coords)
  }

  /**
   * Applies a promotion for the given piece kind via the interactions manager.
   *
   * @param pieceKind The piece kind to promote to.
   */
  suspend fun applyPromotion(pieceKind: PieceKind) {
    interactionsManager.applyPromotion(pieceKind)
  }

  /** Updates the board tiles without animation, syncing state with the game engine. */
  private fun updateTilesWithoutAnimation() {
    slides.clear()
    for (location in allLocations()) {
      val newPiece = interactionsManager.engine.pieceAt(location.row, location.col)
      if (tileToPiece[location] != newPiece) {
        tileToPiece[location] = newPiece
      }
      if (displayedPieces[location] != newPiece) {
        displayedPieces[location] = newPiece
      }
    }
  }

  /**
   * Syncs state with the game engine, then plans the slides that carry each moved piece to its new
   * tile. Nothing slides when [KineticMotion.pieceSlideDuration] is zero.
   */
  private fun updateTilesWithAnimation() {
    val before = tileToPiece.toMap()
    updateTilesWithoutAnimation()
    if (KineticMotion.pieceSlideDuration() == Duration.ZERO) return
    for (slide in planSlides(before, tileToPiece.toMap())) {
      slides += slide
      displayedPieces[slide.to] = before[slide.to].takeIf { slide.capturedAt == slide.to }
      slide.capturedAt?.let { displayedPieces[it] = before[it] }
    }
  }

  /** Ends [slide]: removes it and shows the final piece, dropping any captured one. */
  internal fun finishSlide(slide: PieceSlide) {
    if (!slides.remove(slide)) return
    displayedPieces[slide.to] = tileToPiece[slide.to]
    slide.capturedAt?.let { displayedPieces[it] = tileToPiece[it] }
  }

  /** Index in the grid, as passed to [getBoardLocationAt], of [location]'s tile. */
  internal fun squareIndexOf(location: BoardLocation): Int =
    if (inverted) location.row * 8 + (7 - location.col) else (7 - location.row) * 8 + location.col

  private fun allLocations() =
    (0..7).flatMap { row -> (0..7).map { col -> BoardLocation(row, col) } }

  /**
   * Retrieves the board location at the specified grid index.
   *
   * @param index The grid index.
   * @return The board location at the given index.
   */
  fun getBoardLocationAt(index: Int): BoardLocation {
    val coords = squareIndexToBoardTile(index)
    return BoardLocation(coords.first, coords.second)
  }

  /**
   * Converts a square index to board tile coordinates.
   *
   * @param index The index to convert.
   * @return The corresponding board tile coordinates.
   */
  fun squareIndexToBoardTile(index: Int): Pair<Int, Int> {
    return if (inverted) {
      Pair(index / 8, (63 - index) % 8)
    } else {
      Pair((63 - index) / 8, index % 8)
    }
  }
}
