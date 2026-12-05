package proj.memorchess.axl.core.interactions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.toast_illegal_move
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.BoardMove
import proj.memorchess.axl.core.engine.BoardUtils
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.IllegalMoveException
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.ui.components.popup.ToastRenderer

/** Handles clicks on the chess board for the game in [engine]. */
abstract class InteractionsManager(var engine: GameEngine) : KoinComponent {

  val toastRenderer: ToastRenderer by inject()

  /** Coordinates of the tile that was clicked first. */
  var selectedTile by mutableStateOf<Pair<Int, Int>?>(null)
    private set

  /** Squares the selected piece can legally move to, empty when nothing is selected. */
  var legalTargets by mutableStateOf(emptySet<BoardLocation>())
    private set

  /** The move that led to the position on the board, or `null` when it is not known. */
  var lastMove by mutableStateOf<BoardMove?>(null)
    private set

  private var isBlocked = false

  val needPromotion = mutableStateOf(false)

  private var pendingPromotionFrom: Pair<Int, Int>? = null
  private var pendingPromotionTo: Pair<Int, Int>? = null

  private val callBacks = mutableStateListOf<(Boolean) -> Unit>()

  /** Register a new callback that will be triggered on each tile change. */
  fun registerCallBack(callBack: (Boolean) -> Unit) {
    callBacks.add(callBack)
  }

  /** Publishes the engine's position to the callbacks. A selection never outlives its position. */
  internal fun callCallBacks(withAnimation: Boolean = true) {
    lastMove = engine.lastMove
    select(null)
    callBacks.forEach { it(withAnimation) }
  }

  /** Handles a click on the tile at [coordinates], selecting or moving. */
  suspend fun clickOnTile(coordinates: Pair<Int, Int>) {
    if (isBlocked) {
      LOGGER.w { "Clicked on tile ${BoardUtils.tileName(coordinates)} but the game is blocked" }
      return
    }
    LOGGER.i { "Clicked on tile ${BoardUtils.tileName(coordinates)}" }
    val immutableFirstTile = selectedTile
    if (immutableFirstTile != null) {
      try {
        playOrPromote(immutableFirstTile, coordinates)
      } catch (e: IllegalMoveException) {
        if (getPlayerAt(coordinates) == getPlayerAt(immutableFirstTile)) {
          select(coordinates)
          return
        }
      }
      select(null)
    } else if (getPlayerAt(coordinates) == engine.playerTurn) {
      select(coordinates)
    }
  }

  /** Whether the piece on [from] can be dragged: the game is open and it is that piece's turn. */
  internal fun canDrag(from: BoardLocation): Boolean =
    !isBlocked && !needPromotion.value && getPlayerAt(from.toPair()) == engine.playerTurn

  /**
   * Selects the piece on [from] for a drag. Returns `false`, changing nothing, unless [canDrag].
   */
  internal fun startDrag(from: BoardLocation): Boolean {
    if (!canDrag(from)) return false
    select(from.toPair())
    return true
  }

  /**
   * Plays the piece dropped from [from] on [to], or opens the promotion choice. Returns `false`,
   * changing nothing, when the game is blocked, a promotion is pending, or the move is illegal.
   */
  internal suspend fun dropPiece(from: BoardLocation, to: BoardLocation): Boolean {
    if (isBlocked || needPromotion.value || to !in engine.legalDestinations(from)) return false
    LOGGER.i {
      "Dropped ${BoardUtils.tileName(from.row, from.col)} on ${BoardUtils.tileName(to.row, to.col)}"
    }
    select(null)
    playOrPromote(from.toPair(), to.toPair())
    return true
  }

  /** Clears the selection. */
  internal fun clearSelection() {
    select(null)
  }

  private suspend fun playOrPromote(from: Pair<Int, Int>, to: Pair<Int, Int>) {
    if (engine.isPromotionMove(from, to)) {
      pendingPromotionFrom = from
      pendingPromotionTo = to
      needPromotion.value = true
    } else {
      afterPlayMove(engine.playCoordinateMove(from, to))
    }
  }

  private fun BoardLocation.toPair() = Pair(row, col)

  private fun select(coordinates: Pair<Int, Int>?) {
    selectedTile = coordinates
    legalTargets =
      if (coordinates == null) emptySet()
      else engine.legalDestinations(BoardLocation(coordinates.first, coordinates.second))
  }

  /** The player owning the piece on [coordinates], or `null` for an empty tile. */
  private fun getPlayerAt(coordinates: Pair<Int, Int>) =
    engine.pieceAt(coordinates.first, coordinates.second)?.player

  /** Plays [move] in SAN, showing a toast instead when it is illegal. */
  suspend fun playMove(move: String) {
    // An external source may spell the move with "+"/"#" or extra disambiguation; the engine's
    // spelling keeps the same edge either way.
    val san =
      try {
        engine.playSanMove(move)
      } catch (e: IllegalMoveException) {
        LOGGER.w(e) { "Rejected illegal move: $move" }
        toastRenderer.info(Res.string.toast_illegal_move)
        return
      }
    afterPlayMove(san)
  }

  /** Completes the pending promotion with [pieceKind]. */
  suspend fun applyPromotion(pieceKind: PieceKind) {
    val from = checkNotNull(pendingPromotionFrom) { "No pending promotion" }
    val to = checkNotNull(pendingPromotionTo) { "No pending promotion" }
    val san = engine.playCoordinateMoveWithPromotion(from, to, pieceKind)
    needPromotion.value = false
    pendingPromotionFrom = null
    pendingPromotionTo = null
    afterPlayMove(san)
  }

  /** Called after [move] is played. */
  abstract suspend fun afterPlayMove(move: String)

  /** Resets the game to [position], or to the initial position when it is `null`. */
  fun reset(position: PositionKey? = null) {
    engine = if (position == null) GameEngine() else GameEngine(position)
    needPromotion.value = false
    callCallBacks(false)
  }

  /** Blocks this object. No move can be played. */
  fun block() {
    isBlocked = true
  }

  /** Unblocks this object. Moves can be played. */
  fun unblock() {
    isBlocked = false
  }
}

private val LOGGER = co.touchlab.kermit.Logger.withTag("CommandsManager")
