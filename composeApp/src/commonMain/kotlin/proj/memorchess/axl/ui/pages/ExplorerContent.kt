package proj.memorchess.axl.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.BarChart2
import fr.axl_lvy.stockfish_multiplatform.EngineDownload
import fr.axl_lvy.stockfish_multiplatform.StockfishInstall
import fr.axl_lvy.stockfish_multiplatform.installedStockfish
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.description_board_next_move
import memorchess.composeapp.generated.resources.description_toggle_eval_bar
import memorchess.composeapp.generated.resources.explorer_engine_missing_hint
import memorchess.composeapp.generated.resources.tag_conflict
import memorchess.composeapp.generated.resources.tag_not_saved
import memorchess.composeapp.generated.resources.tag_partial
import memorchess.composeapp.generated.resources.tag_partial_new
import memorchess.composeapp.generated.resources.tag_saved
import memorchess.composeapp.generated.resources.tag_saved_new
import memorchess.composeapp.generated.resources.tag_start
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.config.BEST_MOVE_ARROW_ENABLED_SETTING
import proj.memorchess.axl.core.config.ENGINE_MAX_DEPTH_SETTING
import proj.memorchess.axl.core.config.EVAL_BAR_ENABLED_SETTING
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.explorer.CachedExplorer
import proj.memorchess.axl.core.data.explorer.ExplorerViewModel
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.core.engine.evaluation.EvaluationScore
import proj.memorchess.axl.core.engine.evaluation.StockfishEvaluator
import proj.memorchess.axl.core.engine.evaluation.engineDownloadLabel
import proj.memorchess.axl.core.graph.NodeState
import proj.memorchess.axl.core.graph.TreeStore
import proj.memorchess.axl.core.interactions.Continuation
import proj.memorchess.axl.core.interactions.LinesExplorer
import proj.memorchess.axl.ui.components.board.BestMoveArrowData
import proj.memorchess.axl.ui.components.board.Board
import proj.memorchess.axl.ui.components.board.EvaluationBar
import proj.memorchess.axl.ui.components.board.Piece
import proj.memorchess.axl.ui.components.board.StateIndicator
import proj.memorchess.axl.ui.components.buttons.ControlButton
import proj.memorchess.axl.ui.components.explore.ExploreBoardSection
import proj.memorchess.axl.ui.components.explore.ExploreCtrlBar
import proj.memorchess.axl.ui.components.explore.ExploreCtrlBarActions
import proj.memorchess.axl.ui.components.explore.ExploreEvalState
import proj.memorchess.axl.ui.components.explore.ExploreSidebar
import proj.memorchess.axl.ui.components.explore.ExploreStatBadgesRow
import proj.memorchess.axl.ui.components.explore.MoveDisplay
import proj.memorchess.axl.ui.components.explore.MovesTrail
import proj.memorchess.axl.ui.layout.explore.ExploreLayoutContent
import proj.memorchess.axl.ui.layout.explore.LandscapeExploreLayout
import proj.memorchess.axl.ui.layout.explore.PortraitExploreLayout
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/**
 * Makes [ExplorerContent] read-only: Save, Delete and save-state indicators are hidden.
 *
 * @property initialInverted `true` opens the board from black's side.
 * @property cornerTag Replaces the save-state corner label, e.g. with the repertoire name.
 */
data class ExplorerViewerMode(val initialInverted: Boolean = false, val cornerTag: String? = null)

/** Creates an [ExplorerViewModel] that follows [explorer]'s position, refreshing on every move. */
@Composable
internal fun rememberExplorerViewModel(
  explorer: LinesExplorer,
  cachedExplorer: CachedExplorer,
): ExplorerViewModel {
  val coroutineScope = rememberCoroutineScope()
  val explorerViewModel =
    remember(cachedExplorer, coroutineScope) { ExplorerViewModel(cachedExplorer, coroutineScope) }
  LaunchedEffect(explorer) { explorerViewModel.setFen(explorer.engine.toFen()) }
  remember { explorer.registerCallBack { explorerViewModel.setFen(explorer.engine.toFen()) } }
  return explorerViewModel
}

/**
 * Explorer board, moves trail and side panels for [explorer], with save and delete controls.
 *
 * @param myTreeStore Store whose moves to remember at the current position are tagged YOURS.
 * @param markedForPruning Highlights the branch from the current position as selected for pruning.
 */
@Composable
fun ExplorerContent(
  explorer: LinesExplorer,
  explorerViewModel: ExplorerViewModel,
  onSave: () -> Unit,
  onDelete: () -> Unit,
  header: @Composable () -> Unit = {},
  viewerMode: ExplorerViewerMode? = null,
  myTreeStore: TreeStore? = null,
  markedForPruning: Boolean = false,
) {
  val readOnly = viewerMode != null
  var inverted by remember { mutableStateOf(viewerMode?.initialInverted ?: false) }
  val coroutineScope = rememberCoroutineScope()
  // Filled by a suspend lookup, so it starts empty and is refreshed on every navigation.
  val nextMoves = remember { mutableStateListOf<Continuation>() }
  val yoursBySan = remember { mutableStateMapOf<String, Boolean>() }
  // SAN path from the explorer's root to the current position, for the moves trail.
  val playedSans = remember { mutableStateListOf<String>() }

  LaunchedEffect(explorer) {
    nextMoves.clear()
    yoursBySan.clear()
    nextMoves.addAll(explorer.getNextMoves())
    refreshYours(nextMoves.map { it.move }, myTreeStore, explorer, yoursBySan)
    playedSans.clear()
    playedSans.addAll(explorer.playedMoves())
  }
  var evalBarEnabled by remember { mutableStateOf(EVAL_BAR_ENABLED_SETTING.getValue()) }
  val bestMoveArrowEnabled by remember {
    mutableStateOf(BEST_MOVE_ARROW_ENABLED_SETTING.getValue())
  }

  val install by installedStockfish.collectAsState()
  val engineInstalled = install != StockfishInstall.None
  // The evaluator follows the toggles and the installed engine: the device stops computing when
  // they are off, and an install or a switch restarts it on the new engine.
  val needsEngine = engineInstalled && (evalBarEnabled || bestMoveArrowEnabled)
  // A synced setting that is on stays untouched on a device with nothing installed.
  val evalShown = evalBarEnabled && engineInstalled
  val maxDepth = remember { ENGINE_MAX_DEPTH_SETTING.getValue() }
  val evaluator =
    remember(needsEngine, install) { if (needsEngine) StockfishEvaluator(maxDepth) else null }
  DisposableEffect(evaluator) { onDispose { evaluator?.close() } }
  val currentEvaluator by rememberUpdatedState(evaluator)
  var engineHintRequested by remember { mutableStateOf(false) }
  LaunchedEffect(engineHintRequested) {
    if (engineHintRequested) {
      delay(ENGINE_HINT_DURATION)
      engineHintRequested = false
    }
  }
  val showEngineHint =
    !engineInstalled && (evalBarEnabled || bestMoveArrowEnabled || engineHintRequested)
  val toggleEval = {
    val next = !evalShown
    if (next && !engineInstalled) {
      engineHintRequested = true
    } else {
      evalBarEnabled = next
      EVAL_BAR_ENABLED_SETTING.setValue(next)
    }
  }
  val evaluation by (evaluator?.evaluation ?: flowOf(null)).collectAsState(initial = null)
  val currentDepth by (evaluator?.currentDepth ?: flowOf(null)).collectAsState(initial = null)
  val bestMove by (evaluator?.bestMove ?: flowOf(null)).collectAsState(initial = null)
  val engineDownload by
    (evaluator?.download ?: flowOf(EngineDownload.Done)).collectAsState(
      initial = EngineDownload.Done,
    )
  val bestMoveArrow by remember {
    derivedStateOf {
      val finalBestMove = bestMove
      if (bestMoveArrowEnabled && finalBestMove != null) {
        BestMoveArrowData(
          finalBestMove,
          explorer.engine.pieceAt(finalBestMove.from.row, finalBestMove.from.col)?.kind,
        )
      } else null
    }
  }

  var sideToMove by remember { mutableStateOf(explorer.engine.playerTurn) }
  val playedMoves by remember { derivedStateOf { buildMoveDisplays(playedSans, sideToMove) } }

  // Reads the live save-state, so the labels recompose on navigation, save and delete.
  val palette = LocalKineticPalette.current
  val nodeState = explorer.state
  val cornerTagLabel =
    if (viewerMode != null) viewerMode.cornerTag else stringResource(nodeStateLabel(nodeState))
  val cornerTagColor = if (readOnly) palette.ink2 else nodeStateColor(nodeState, palette)

  LaunchedEffect(evaluator) {
    evaluator?.evaluate(explorer.engine.toFen(), explorer.engine.playerTurn)
  }

  remember {
    explorer.registerCallBack {
      sideToMove = explorer.engine.playerTurn
      playedSans.clear()
      playedSans.addAll(explorer.playedMoves())
      coroutineScope.launch {
        val moves = explorer.getNextMoves()
        nextMoves.clear()
        yoursBySan.clear()
        nextMoves.addAll(moves)
        refreshYours(nextMoves.map { it.move }, myTreeStore, explorer, yoursBySan)
      }
      currentEvaluator?.let { eval ->
        coroutineScope.launch { eval.evaluate(explorer.engine.toFen(), explorer.engine.playerTurn) }
      }
    }
  }

  val content =
    ExploreLayoutContent(
      resetButton = {
        ControlButton.RESET.render(it) { coroutineScope.launch { explorer.reset() } }
      },
      reverseButton = { ControlButton.REVERSE.render(it) { inverted = !inverted } },
      backButton = { ControlButton.BACK.render(it) { coroutineScope.launch { explorer.back() } } },
      forwardButton = {
        ControlButton.FORWARD.render(it) { coroutineScope.launch { explorer.forward() } }
      },
      nextMoveButtons = {
        nextMoves
          .map { it.move }
          .map<String, @Composable (() -> Unit)> {
            { NextMoveButton(it) { coroutineScope.launch { explorer.playMove(it) } } }
          }
      },
      playerTurnIndicator = { PlayerTurnIndicator(explorer) },
      stateIndicators = { if (!readOnly) StateIndicator(it, explorer.state) },
      evaluationPanel = {
        if (evalShown) {
          EvaluationBar(evaluation = evaluation, currentDepth = currentDepth, modifier = it)
        }
      },
      evaluationBarToggle = { EvalBarToggleButton(evalShown, it) { _ -> toggleEval() } },
      saveButton = { _ -> },
      deleteButton = { _ -> },
      board = { boardModifier ->
        ExploreBoardSection(
          modifier = boardModifier,
          board = { innerModifier ->
            Board(
              interactionsManager = explorer,
              inverted = inverted,
              bestMoveArrow = bestMoveArrow,
              modifier = innerModifier,
            )
          },
          cornerTagText = cornerTagLabel,
          cornerTagColor = cornerTagColor,
          compact = false,
          eval =
            ExploreEvalState(
              enabled = evalShown,
              ratio = computeEvalRatio(evaluation),
              displayValue =
                engineDownloadLabel(engineDownload)
                  ?: evaluation?.let { formatEvaluationScore(it) },
              thin = false,
            ),
        )
      },
      movesTrail = { trailModifier ->
        MovesTrail(
          moves = playedMoves,
          currentIndex = playedMoves.lastIndex,
          onSeek = { index ->
            // Re-reads the depth each iteration so quick taps converge instead of over-backing.
            coroutineScope.launch { while (explorer.depth > index + 1) explorer.back() }
          },
          modifier = trailModifier,
          openingName = null,
          pgnText = buildPgnText(playedMoves),
          currentMarkedForPruning = markedForPruning,
        )
      },
      controlBar = { ctrlModifier ->
        Column(ctrlModifier) {
          if (showEngineHint) EngineMissingHint()
          ExploreCtrlBar(
            modifier = Modifier.fillMaxWidth(),
            actions =
              ExploreCtrlBarActions(
                onReset = { coroutineScope.launch { explorer.reset() } },
                onReverse = { inverted = !inverted },
                onBack = { coroutineScope.launch { explorer.back() } },
                onForward = { coroutineScope.launch { explorer.forward() } },
                onToggleEval = toggleEval,
                onSave = onSave,
                onDelete = onDelete,
              ),
            evalEnabled = evalShown,
            sideToMove = sideToMove,
            showSaveDelete = !readOnly,
          )
        }
      },
      sideInfo = { sideModifier ->
        ExploreSidebar(
          modifier = sideModifier,
          continuations = nextMoves.toList(),
          showReview = !readOnly,
          onPlayMove = { san -> coroutineScope.launch { explorer.playMove(san) } },
          explorerViewModel = explorerViewModel,
          onPlayLichessMove = { san -> coroutineScope.launch { explorer.playMove(san) } },
          isMine = { san -> yoursBySan[san] == true },
          markedForPruning = markedForPruning,
        )
      },
      mobileInfo = { infoModifier ->
        ExploreSidebar(
          modifier = infoModifier,
          continuations = nextMoves.toList(),
          showReview = !readOnly,
          onPlayMove = { san -> coroutineScope.launch { explorer.playMove(san) } },
          explorerViewModel = explorerViewModel,
          onPlayLichessMove = { san -> coroutineScope.launch { explorer.playMove(san) } },
          isMine = { san -> yoursBySan[san] == true },
          markedForPruning = markedForPruning,
        )
      },
      statBadges = { badgeModifier -> ExploreStatBadgesRow(modifier = badgeModifier) },
      cornerTagText = cornerTagLabel,
    )

  val focusRequester = remember { FocusRequester() }
  LaunchedEffect(focusRequester) { focusRequester.requestFocus() }

  Column(
    modifier =
      Modifier.fillMaxSize().focusRequester(focusRequester).focusable().onPreviewKeyEvent {
        handleNavigationKey(it, explorer, coroutineScope)
      },
  ) {
    header()
    BoxWithConstraints(modifier = Modifier.weight(1f)) {
      if (maxHeight > maxWidth) PortraitExploreLayout(Modifier.fillMaxSize(), content)
      else LandscapeExploreLayout(Modifier.fillMaxSize(), content)
    }
  }
}

/**
 * Navigates [explorer] on an arrow key press: left and right step back and forward, down and up
 * jump to the first and last position. Returns `true` when the event was consumed.
 */
private fun handleNavigationKey(
  event: KeyEvent,
  explorer: LinesExplorer,
  coroutineScope: CoroutineScope,
): Boolean {
  if (event.type != KeyEventType.KeyDown) return false
  val navigate: suspend () -> Unit =
    when (event.key) {
      Key.DirectionLeft -> explorer::back
      Key.DirectionRight -> explorer::forward
      Key.DirectionDown -> explorer::first
      Key.DirectionUp -> explorer::last
      else -> return false
    }
  coroutineScope.launch { navigate() }
  return true
}

/**
 * Marks each SAN in [moves] as YOURS in [yoursBySan] when [myTreeStore] holds it as a move to
 * remember at [explorer]'s current position. No-op when [myTreeStore] is `null` or [moves] is
 * empty.
 */
private suspend fun refreshYours(
  moves: List<String>,
  myTreeStore: TreeStore?,
  explorer: LinesExplorer,
  yoursBySan: MutableMap<String, Boolean>,
) {
  val store = myTreeStore ?: return
  if (moves.isEmpty()) return
  val mineSans =
    store
      .node(explorer.engine.toPositionKey())
      ?.outgoing
      ?.values
      ?.filter { it.marking == MoveMarking.TO_REMEMBER }
      ?.map { it.move }
      ?.toSet()
      .orEmpty()
  yoursBySan.putAll(moves.associateWith { it in mineSans })
}

/** Short uppercase corner-tag label for a [NodeState]. */
private fun nodeStateLabel(state: NodeState): StringResource =
  when (state) {
    NodeState.FIRST -> Res.string.tag_start
    NodeState.SAVED_TO_REMEMBER -> Res.string.tag_saved
    NodeState.SAVED_TO_COUNTER -> Res.string.tag_partial
    NodeState.SAVED_TO_REMEMBER_ARRIVAL_UNMARKED -> Res.string.tag_saved_new
    NodeState.SAVED_TO_COUNTER_ARRIVAL_UNMARKED -> Res.string.tag_partial_new
    NodeState.UNSAVED -> Res.string.tag_not_saved
    NodeState.CONFLICT -> Res.string.tag_conflict
  }

/** Corner-tag tint for a [NodeState]: progress for lines to remember, destructive for conflicts. */
private fun nodeStateColor(
  state: NodeState,
  palette: proj.memorchess.axl.ui.theme.KineticPalette,
): Color =
  when (state) {
    NodeState.FIRST,
    NodeState.SAVED_TO_REMEMBER -> palette.progress
    NodeState.SAVED_TO_COUNTER,
    NodeState.SAVED_TO_REMEMBER_ARRIVAL_UNMARKED,
    NodeState.SAVED_TO_COUNTER_ARRIVAL_UNMARKED -> palette.streakText
    NodeState.UNSAVED -> palette.ink3
    NodeState.CONFLICT -> palette.destructive
  }

/**
 * Builds the moves-trail chips for the SAN path [sans]. Each ply's color and move number are
 * inferred from [sideToMove], the side to move after the whole path, since PositionKey keeps no
 * full-move number.
 */
private fun buildMoveDisplays(
  sans: List<String>,
  sideToMove: Player,
): List<MoveDisplay> {
  if (sans.isEmpty()) return emptyList()
  val firstMover = if (sans.size % 2 == 1) sideToMove.opponent else sideToMove
  val numberOffset = if (firstMover == Player.WHITE) 0 else 1
  return sans.mapIndexed { index, san ->
    MoveDisplay(
      san = san,
      moveNumber = (index + numberOffset) / 2 + 1,
      mover = if (index % 2 == 0) firstMover else firstMover.opponent,
    )
  }
}

/**
 * Minimal PGN movetext built from [moves] (no tags), e.g. `"1. e4 e5 2. Nf3"`. Returns `null` when
 * [moves] is empty so the trail's PGN button stays hidden until a move has been played.
 */
private fun buildPgnText(moves: List<MoveDisplay>): String? {
  if (moves.isEmpty()) return null
  return moves
    .mapIndexed { index, move ->
      val prefix =
        when {
          move.mover == Player.WHITE -> "${move.moveNumber}."
          index == 0 -> "${move.moveNumber}..."
          else -> null
        }
      if (prefix != null) "$prefix ${move.san}" else move.san
    }
    .joinToString(" ")
}

/**
 * Approximate eval ratio from an [EvaluationScore]. Returns `0.5f` when null. Maps centipawns into
 * `[0f, 1f]` by clamping into `[-600, +600]` centipawns; mates collapse to fully-favorable for the
 * side delivering mate.
 */
private fun computeEvalRatio(score: EvaluationScore?): Float =
  when (score) {
    null -> 0.5f
    is EvaluationScore.Centipawns -> {
      val clamped = score.value.coerceIn(-600, 600).toFloat()
      0.5f + clamped / 1200f
    }
    is EvaluationScore.Mate -> if (score.moves >= 0) 1f else 0f
  }

/**
 * Pretty-prints an [EvaluationScore] for the eval rail readout. `Centipawns(32)` becomes `"+0.3"`,
 * `Mate(3)` becomes `"M3"`, `Mate(-2)` becomes `"-M2"`.
 */
private fun formatEvaluationScore(score: EvaluationScore): String =
  when (score) {
    is EvaluationScore.Centipawns -> {
      val pawns = score.value / 100f
      val sign = if (score.value >= 0) "+" else "-"
      val absPawns = if (pawns >= 0f) pawns else -pawns
      val whole = absPawns.toInt()
      val tenth = ((absPawns - whole) * 10f).toInt().coerceIn(0, 9)
      "$sign$whole.$tenth"
    }
    is EvaluationScore.Mate -> if (score.moves >= 0) "M${score.moves}" else "-M${-score.moves}"
  }

@Composable
private fun PlayerTurnIndicator(explorer: LinesExplorer) {
  var playerTurn by remember { mutableStateOf(explorer.engine.playerTurn) }
  remember { explorer.registerCallBack { playerTurn = explorer.engine.playerTurn } }
  Piece(ChessPiece(PieceKind.KING, playerTurn))
}

@Composable
private fun EvalBarToggleButton(
  checked: Boolean,
  modifier: Modifier,
  onCheckedChange: (Boolean) -> Unit,
) {
  FilledIconToggleButton(
    checked = checked,
    onCheckedChange = onCheckedChange,
    modifier = modifier,
  ) {
    Icon(
      imageVector = FeatherIcons.BarChart2,
      contentDescription = stringResource(Res.string.description_toggle_eval_bar),
    )
  }
}

private const val ENGINE_HINT_TAG = "explorerEngineHint"
private val ENGINE_HINT_DURATION = 4.seconds

/** Tells the user to install an engine in Settings before using analysis. */
@Composable
private fun EngineMissingHint() {
  Text(
    text = stringResource(Res.string.explorer_engine_missing_hint),
    style = LocalKineticTypography.current.labelSm.copy(color = LocalKineticPalette.current.ink2),
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(ENGINE_HINT_TAG),
  )
}

@Composable
private fun NextMoveButton(move: String, playMove: () -> Unit) {
  Box(
    modifier =
      Modifier.fillMaxSize()
        .testTag(stringResource(Res.string.description_board_next_move, move))
        .clickable { playMove() },
    contentAlignment = Alignment.Center,
  ) {
    Text(move)
  }
}
