package proj.memorchess.axl.ui.components.board

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlin.math.floor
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

  /** The piece the player holds, or `null` when no drag runs. */
  internal var drag by mutableStateOf<PieceDrag?>(null)
    private set

  /**
   * Where the held piece is, in grid units: `(0, 0)` is the top-left corner of the grid and `(8,
   * 8)` the bottom-right one. Read it only in layout or draw lambdas, as it changes on every frame.
   */
  internal var dragPointer by mutableStateOf(Offset.Zero)
    private set

  /** The dropped move whose piece is already on its destination, so it must not slide there. */
  private var droppedMove: BoardMove? = null

  init {
    for (row in 0..7) {
      for (col in 0..7) {
        val piece = interactionsManager.engine.pieceAt(row, col)
        tileToPiece[BoardLocation(row, col)] = piece
        displayedPieces[BoardLocation(row, col)] = piece
      }
    }
    interactionsManager.registerCallBack {
      // A new position ends any drag: the held piece may no longer be there.
      val dropped = droppedMove
      droppedMove = null
      drag = null
      if (it) {
        updateTilesWithAnimation(dropped)
      } else {
        updateTilesWithoutAnimation()
      }
    }
  }

  /** The square under [pointer], in grid units, or `null` outside the grid. */
  internal fun locationAt(pointer: Offset): BoardLocation? {
    if (pointer.x !in 0f..<GRID_SIZE || pointer.y !in 0f..<GRID_SIZE) return null
    return getBoardLocationAt(floor(pointer.y).toInt() * 8 + floor(pointer.x).toInt())
  }

  /** Whether the piece on [location] can be picked up. */
  internal fun canDrag(location: BoardLocation): Boolean = interactionsManager.canDrag(location)

  /**
   * Picks up the piece on [from], held at [pointer] in grid units. Returns `false`, changing
   * nothing, when that piece cannot be dragged.
   */
  internal fun startDrag(from: BoardLocation, pointer: Offset, isTouch: Boolean): Boolean {
    settleReturn()
    val piece = displayedPieces[from] ?: return false
    if (!interactionsManager.startDrag(from)) return false
    drag = PieceDrag(from, piece, isTouch)
    dragPointer = pointer
    displayedPieces[from] = null
    return true
  }

  /** Moves the held piece to [pointer], in grid units. */
  internal fun moveDrag(pointer: Offset) {
    if (drag?.isReturning == false) dragPointer = pointer
  }

  /**
   * Drops the held piece on [target], or outside the board when it is `null`. A legal move is
   * played with the piece already on [target]. Any other square sends the piece back to its origin.
   */
  internal suspend fun drop(target: BoardLocation?) {
    val held = drag?.takeUnless { it.isReturning } ?: return
    when {
      target == held.from -> {
        drag = null
        displayedPieces[held.from] = tileToPiece[held.from]
      }
      target != null && target in legalTargets -> playDrop(held, target)
      else -> returnToOrigin(held)
    }
  }

  private suspend fun playDrop(held: PieceDrag, target: BoardLocation) {
    displayedPieces[held.from] = null
    displayedPieces[target] = held.piece
    droppedMove = BoardMove(held.from, target)
    drag = null
    if (!interactionsManager.dropPiece(held.from, target)) {
      droppedMove = null
      displayedPieces[held.from] = tileToPiece[held.from]
      displayedPieces[target] = tileToPiece[target]
      interactionsManager.clearSelection()
    }
  }

  private suspend fun returnToOrigin(dropped: PieceDrag) {
    // Cleared now, not after the glide, so a tap during the glide keeps its own selection.
    interactionsManager.clearSelection()
    val held = dropped.copy(isReturning = true)
    drag = held
    val duration = KineticMotion.pieceSlideDuration()
    if (duration > Duration.ZERO) {
      val origin = squareIndexOf(held.from)
      animate(
        typeConverter = Offset.VectorConverter,
        initialValue = dragPointer,
        targetValue = Offset(origin % 8 + 0.5f, origin / 8 + 0.5f),
        animationSpec =
          tween(
            durationMillis = duration.inWholeMilliseconds.toInt(),
            easing = KineticMotion.pieceGlide,
          ),
      ) { value, _ ->
        if (drag === held) dragPointer = value
      }
    }
    // A new position, drag, or tap during the glide already settled it.
    if (drag === held) settleReturn()
  }

  /** Ends a glide back at once, with the piece on its origin. */
  private fun settleReturn() {
    val held = drag?.takeIf { it.isReturning } ?: return
    drag = null
    displayedPieces[held.from] = tileToPiece[held.from]
  }

  /**
   * Handles a tile click event and delegates to the interactions manager.
   *
   * @param coords The coordinates of the clicked tile.
   */
  suspend fun onTileClick(coords: Pair<Int, Int>) {
    settleReturn()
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
   * tile, except the [dropped] piece, which is already there. Nothing slides when
   * [KineticMotion.pieceSlideDuration] is zero.
   */
  private fun updateTilesWithAnimation(dropped: BoardMove?) {
    val before = tileToPiece.toMap()
    updateTilesWithoutAnimation()
    if (KineticMotion.pieceSlideDuration() == Duration.ZERO) return
    val planned = planSlides(before, tileToPiece.toMap())
    for (slide in planned.filterNot { dropped == BoardMove(it.from, it.to) }) {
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

/** Side of the board grid, in grid units (tiles). */
private const val GRID_SIZE = 8f
