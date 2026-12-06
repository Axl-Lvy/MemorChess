package proj.memorchess.axl.ui.components.board

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.description_board_piece
import memorchess.composeapp.generated.resources.description_board_tile
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.config.CHESS_BOARD_COLOR_SETTING
import proj.memorchess.axl.core.engine.BoardUtils
import proj.memorchess.axl.core.engine.TileColor
import proj.memorchess.axl.ui.theme.ChessBoardColorScheme
import proj.memorchess.axl.ui.theme.KineticMotion
import proj.memorchess.axl.ui.theme.KineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticPalette

/** Distance the "+1" floater rises before fading out. */
private val PLUS_ONE_FLOAT_DISTANCE = 24.dp

/** Fraction of the tile size the correct-answer ring expands to, past the tile's own edge. */
private const val RING_MAX_RADIUS_FRACTION = 0.75f

/** How far [KineticMotion.Celebratory.correctAnswer]'s scale pop grows a played square. */
private const val SQUARE_POP_SCALE = 1.14f

/** How much larger a piece held by a finger draws, so the finger does not hide it. */
private const val TOUCH_DRAG_SCALE = 1.5f

/** Opacity of the fill on the square under a dragged piece. */
private const val HOVER_FILL_ALPHA = 0.3f

/** Share of the touch slop a mouse must move to start a drag, as Compose uses for mouse drags. */
private const val MOUSE_SLOP_FRACTION = 0.125f

/**
 * Displays the chess board grid with interactive tiles and animated pieces.
 *
 * @param state The board state containing tile, piece, and move information.
 * @param bestMoveArrow Arrow overlay data, or `null` to hide the arrow.
 * @param feedback Training feedback for the current attempt, or the default (nothing to show).
 * @param modifier Modifier for customizing the board layout.
 */
@Composable
fun BoardGrid(
  state: BoardGridState,
  bestMoveArrow: BestMoveArrowData? = null,
  feedback: BoardTrainingFeedback = BoardTrainingFeedback(),
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()

  val animationDuration = KineticMotion.pieceSlideDuration()

  // Hoisted for z order: as a sibling composed after the pieces and arrow, it paints above them.
  val plusOneOffsetY = remember { Animatable(0f) }
  val plusOneAlpha = remember { Animatable(0f) }
  val plusOneFloatPx = with(LocalDensity.current) { PLUS_ONE_FLOAT_DISTANCE.toPx() }
  LaunchedEffect(feedback.attempt) {
    if (feedback.attempt <= 0) return@LaunchedEffect
    plusOneOffsetY.snapTo(0f)
    plusOneAlpha.snapTo(0f)
    if (
      feedback.isCorrect == true &&
        feedback.playedSquare != null &&
        KineticMotion.shouldAnimateBoardFeedback()
    ) {
      plusOneAlpha.snapTo(1f)
      launch {
        plusOneOffsetY.animateTo(-plusOneFloatPx, KineticMotion.Celebratory.correctAnswer())
      }
      plusOneAlpha.animateTo(0f, KineticMotion.Celebratory.correctAnswer())
    }
    // Reduced motion, a wrong answer, or no move yet: the animatables are already at rest.
  }

  BoxWithConstraints(
    modifier = modifier.aspectRatio(1f).pointerInput(state) { dragPieces(state, scope) },
    contentAlignment = Alignment.Center,
  ) {
    // One measurement instead of a BoxWithConstraints per tile, which made board screens hitch.
    val tileSize = maxWidth / 8
    DrawTileGrid(state, scope, feedback)
    DrawPieceGrid(state, animationDuration, tileSize)
    BestMoveArrow(bestMoveArrow, state.inverted, Modifier.fillMaxSize())
    // After the arrow, so nothing covers the piece in the player's hand.
    Box(Modifier.fillMaxSize()) { DraggedPiece(state, tileSize) }
    val playedSquare = feedback.playedSquare
    if (
      feedback.isCorrect == true &&
        playedSquare != null &&
        KineticMotion.shouldAnimateBoardFeedback()
    ) {
      PlusOneFloater(playedSquare, tileSize, state.inverted, plusOneOffsetY, plusOneAlpha)
    }
  }
}

/**
 * Draws the tile cells, which carry the per-tile click semantics. Backgrounds and selection are
 * painted in one [drawBehind], so selecting a tile only invalidates the draw phase.
 *
 * The click label template is resolved once per grid, since per-cell lookups dominated composition.
 *
 * @param state The board state containing tile information and selection.
 * @param scope Coroutine scope for handling tile click events asynchronously.
 * @param feedback Training feedback for the current attempt; drives the played-square scale pop /
 *   pink pulse, the correct-answer ring, the wrong-answer square outline, and the hint outline.
 */
@Composable
private fun DrawTileGrid(
  state: BoardGridState,
  scope: CoroutineScope,
  feedback: BoardTrainingFeedback,
) {
  val colors = CHESS_BOARD_COLOR_SETTING.getValue()
  val palette = LocalKineticPalette.current
  val borderWidth = with(LocalDensity.current) { 3.dp.toPx() }
  val tileDescriptionTemplate = stringResource(Res.string.description_board_tile)

  // Overlay animatables are driven by one LaunchedEffect(feedback.attempt): one run per attempt.
  // The floater is the exception, hoisted into BoardGrid.
  val squareScale = remember { Animatable(1f) }
  val wrongPulseAlpha = remember { Animatable(0f) } // wrong: 0 -> 1 -> 0, pink
  val ringRadiusFraction = remember { Animatable(0f) } // correct: expanding ring
  val ringAlpha = remember { Animatable(0f) }
  val outlineAlpha = remember { Animatable(0f) } // wrong: correct-square outline

  LaunchedEffect(feedback.attempt) {
    animateTileFeedback(
      feedback,
      squareScale,
      wrongPulseAlpha,
      ringRadiusFraction,
      ringAlpha,
      outlineAlpha,
    )
  }

  DrawGrid(
    modifier =
      Modifier.drawBehind {
        drawTilesAndOverlays(
          state,
          feedback,
          colors,
          palette,
          borderWidth,
          ringAlpha,
          ringRadiusFraction,
          outlineAlpha,
        )
      },
    boxModifier = {
      val location = state.getBoardLocationAt(it)
      val coords = Pair(location.row, location.col)
      val tileName = BoardUtils.tileName(location.row, location.col)
      val clickLabel = formatSingleArgTemplate(tileDescriptionTemplate, tileName)
      clickable(onClickLabel = clickLabel, onClick = { scope.launch { state.onTileClick(coords) } })
    },
  ) { index ->
    val location = state.getBoardLocationAt(index)
    val isCorrect = feedback.isCorrect
    if (location == feedback.playedSquare && isCorrect != null) {
      PlayedSquareOverlay(isCorrect, squareScale, wrongPulseAlpha, palette)
    }
  }
}

/**
 * Resets the feedback animatables to rest, then plays the celebration for [feedback]. Resetting
 * first stops a previous attempt's animation from leaving a stale value.
 */
private suspend fun CoroutineScope.animateTileFeedback(
  feedback: BoardTrainingFeedback,
  squareScale: Animatable<Float, AnimationVector1D>,
  wrongPulseAlpha: Animatable<Float, AnimationVector1D>,
  ringRadiusFraction: Animatable<Float, AnimationVector1D>,
  ringAlpha: Animatable<Float, AnimationVector1D>,
  outlineAlpha: Animatable<Float, AnimationVector1D>,
) {
  if (feedback.attempt <= 0) return
  squareScale.snapTo(1f)
  wrongPulseAlpha.snapTo(0f)
  ringRadiusFraction.snapTo(0f)
  ringAlpha.snapTo(0f)
  outlineAlpha.snapTo(0f)

  val animate = KineticMotion.shouldAnimateBoardFeedback()
  if (feedback.isCorrect == true && feedback.playedSquare != null) {
    if (animate) {
      launch {
        squareScale.animateTo(SQUARE_POP_SCALE, KineticMotion.Celebratory.correctAnswer())
        squareScale.animateTo(1f, KineticMotion.Celebratory.correctAnswer())
      }
      launch {
        ringAlpha.snapTo(1f)
        launch { ringRadiusFraction.animateTo(1f, KineticMotion.Celebratory.correctAnswer()) }
        ringAlpha.animateTo(0f, KineticMotion.Celebratory.correctAnswer())
      }
    }
    // Already at rest above: the instant, no-celebration end state.
  } else if (feedback.isCorrect == false && feedback.playedSquare != null) {
    if (animate) {
      wrongPulseAlpha.animateTo(1f, KineticMotion.Routine.wrongAnswer())
      wrongPulseAlpha.animateTo(0f, KineticMotion.Routine.wrongAnswer())
    }
    if (feedback.correctSquare != null) {
      if (animate) outlineAlpha.animateTo(1f, KineticMotion.Routine.wrongAnswer())
      else outlineAlpha.snapTo(1f) // reduced motion: outline appears immediately, stays visible
    }
  }
}

/**
 * Paints every tile background first, then every overlay in a second pass. A later tile's
 * background would otherwise cover an earlier tile's overlay, and the ring spills into neighbours.
 */
private fun DrawScope.drawTilesAndOverlays(
  state: BoardGridState,
  feedback: BoardTrainingFeedback,
  colors: ChessBoardColorScheme,
  palette: KineticPalette,
  borderWidth: Float,
  ringAlpha: Animatable<Float, AnimationVector1D>,
  ringRadiusFraction: Animatable<Float, AnimationVector1D>,
  outlineAlpha: Animatable<Float, AnimationVector1D>,
) {
  val tileSize = size.width / 8f
  val selected = state.selectedTile

  for (index in 0..63) {
    val location = state.getBoardLocationAt(index)
    val topLeft = Offset(index % 8 * tileSize, index / 8 * tileSize)
    drawRect(
      color =
        if (location.color == TileColor.BLACK) colors.darkSquareColor else colors.lightSquareColor,
      topLeft = topLeft,
      size = Size(tileSize, tileSize),
    )
  }
  drawLastMove(state, colors)
  val held = state.drag
  val hovered = if (held == null || held.isReturning) null else state.locationAt(state.dragPointer)
  for (index in 0..63) {
    val location = state.getBoardLocationAt(index)
    val topLeft = Offset(index % 8 * tileSize, index / 8 * tileSize)
    val isSelected =
      selected != null && selected.first == location.row && selected.second == location.col
    if (location == hovered && location != held?.from) {
      drawRect(
        color = colors.selectedBorderColor.copy(alpha = HOVER_FILL_ALPHA),
        topLeft = topLeft,
        size = Size(tileSize, tileSize),
      )
    }
    // Hint outline first, so the selection border still shows on a hinted square.
    if (location in feedback.hintSquares) {
      drawRect(
        color = colors.highlightColor,
        topLeft = topLeft + Offset(borderWidth / 2f, borderWidth / 2f),
        size = Size(tileSize - borderWidth, tileSize - borderWidth),
        style = Stroke(borderWidth),
      )
      val haloWidth = borderWidth / 2f
      val haloInset = borderWidth + haloWidth / 2f
      drawRect(
        color = colors.highlightHaloColor,
        topLeft = topLeft + Offset(haloInset, haloInset),
        size = Size(tileSize - 2f * haloInset, tileSize - 2f * haloInset),
        style = Stroke(haloWidth),
      )
    }
    if (isSelected) {
      // Inset by half the stroke so the border stays inside the tile.
      drawRect(
        color = colors.selectedBorderColor,
        topLeft = topLeft + Offset(borderWidth / 2f, borderWidth / 2f),
        size = Size(tileSize - borderWidth, tileSize - borderWidth),
        style = Stroke(borderWidth),
      )
    }
    if (location == feedback.playedSquare && ringAlpha.value > 0f) {
      drawCircle(
        color = palette.progress,
        radius = tileSize * RING_MAX_RADIUS_FRACTION * ringRadiusFraction.value,
        center = topLeft + Offset(tileSize / 2f, tileSize / 2f),
        alpha = ringAlpha.value,
        style = Stroke(width = borderWidth),
      )
    }
    if (location == feedback.correctSquare && outlineAlpha.value > 0f) {
      drawRect(
        color = palette.progress,
        topLeft = topLeft + Offset(borderWidth / 2f, borderWidth / 2f),
        size = Size(tileSize - borderWidth, tileSize - borderWidth),
        style = Stroke(borderWidth),
        alpha = outlineAlpha.value,
      )
    }
  }
  drawLegalMoveHints(state, colors)
}

/**
 * Played-square feedback overlay: a scale pop with a soft flash on a correct answer, a pink pulse
 * flash on a wrong one.
 */
@Composable
private fun PlayedSquareOverlay(
  isCorrect: Boolean,
  squareScale: Animatable<Float, AnimationVector1D>,
  wrongPulseAlpha: Animatable<Float, AnimationVector1D>,
  palette: KineticPalette,
) {
  if (isCorrect) {
    Box(
      Modifier.fillMaxSize()
        .graphicsLayer {
          scaleX = squareScale.value
          scaleY = squareScale.value
        }
        .drawBehind {
          val ramp = ((squareScale.value - 1f) / (SQUARE_POP_SCALE - 1f)).coerceIn(0f, 1f)
          drawRect(palette.progressSoft, alpha = ramp)
        },
    )
  } else {
    Box(
      Modifier.fillMaxSize().drawBehind {
        if (wrongPulseAlpha.value > 0f) {
          drawRect(color = palette.destructive, alpha = wrongPulseAlpha.value)
        }
      },
    )
  }
}

/**
 * Draws each piece at its tile, with the pieces of a move sliding above them.
 *
 * The description template is resolved once per grid, since per-cell lookups dominated composition.
 *
 * @param state The board state containing piece and move information.
 * @param animationDuration Duration of each piece slide.
 * @param tileSize Side of one board tile.
 */
@Composable
private fun DrawPieceGrid(state: BoardGridState, animationDuration: Duration, tileSize: Dp) {
  val pieceDescriptionTemplate = stringResource(Res.string.description_board_piece)
  DrawGrid({ this }) {
    val location = state.getBoardLocationAt(it)
    Box(modifier = Modifier.aspectRatio(1f).weight(1f)) {
      val piece = state.displayedPieces[location]
      if (piece != null) {
        val tileName = BoardUtils.tileName(location.row, location.col)
        Piece(
          piece,
          Modifier.fillMaxSize().testTag("Piece $piece at $tileName"),
          contentDescription = formatSingleArgTemplate(pieceDescriptionTemplate, piece.toString()),
        )
      }
    }
  }
  Box(Modifier.fillMaxSize()) {
    for (slide in state.slides) {
      key(slide) {
        SlidingPiece(state, slide, tileSize, animationDuration, pieceDescriptionTemplate)
      }
    }
  }
}

/**
 * Draws the 8x8 tile grid, applying the box modifier and content to each tile.
 *
 * @param boxModifier Modifier applied to each grid tile, can be used for click handling or styling.
 * @param modifier Modifier applied to the grid as a whole, e.g. to paint all tile backgrounds.
 * @param boxContent Content composable for each grid tile, typically used to render tile or piece.
 */
@Composable
private fun DrawGrid(
  boxModifier: @Composable Modifier.(Int) -> Modifier,
  modifier: Modifier = Modifier,
  boxContent: @Composable (RowScope.(Int) -> Unit),
) {
  Column(modifier = modifier) {
    for (rowIndex in 0..7) {
      Row(modifier = Modifier.fillMaxSize().weight(1f)) {
        for (colIndex in 0..7) {
          val index = rowIndex * 8 + colIndex
          Box(modifier = Modifier.aspectRatio(1f).weight(1f).boxModifier(index)) {
            this@Row.boxContent(index)
          }
        }
      }
    }
  }
}

/**
 * Slides [slide]'s piece to its destination tile, then ends the slide. The offset is read in the
 * placement lambda, so the slide runs in layout, not recomposition.
 *
 * @param state The board state that owns [slide].
 * @param slide The slide to play.
 * @param tileSize Side of one board tile.
 * @param animationDuration Duration of the slide, sourced once from the caller.
 * @param pieceDescriptionTemplate Content description template, resolved once by the caller.
 */
@Composable
private fun SlidingPiece(
  state: BoardGridState,
  slide: PieceSlide,
  tileSize: Dp,
  animationDuration: Duration,
  pieceDescriptionTemplate: String,
) {
  val progress = remember { Animatable(0f) }
  val start = state.squareIndexOf(slide.from)
  val end = state.squareIndexOf(slide.to)
  Piece(
    slide.piece,
    Modifier.size(tileSize).testTag("Sliding ${slide.piece}").offset {
      val tilePx = tileSize.toPx()
      val fraction = progress.value
      IntOffset(
        ((start % 8 + (end % 8 - start % 8) * fraction) * tilePx).roundToInt(),
        ((start / 8 + (end / 8 - start / 8) * fraction) * tilePx).roundToInt(),
      )
    },
    contentDescription = formatSingleArgTemplate(pieceDescriptionTemplate, slide.piece.toString()),
  )
  LaunchedEffect(slide) {
    progress.animateTo(
      1f,
      tween(
        durationMillis = animationDuration.inWholeMilliseconds.toInt(),
        easing = KineticMotion.pieceGlide,
      ),
    )
    state.finishSlide(slide)
  }
}

/**
 * Lets the player drag a piece of the side to move. Any other press stays a tap for the tile
 * clickables, which carry the click semantics. Positions go to [state] in grid units.
 */
private suspend fun PointerInputScope.dragPieces(state: BoardGridState, scope: CoroutineScope) {
  fun Offset.toGrid() = Offset(x * 8f / size.width, y * 8f / size.height)
  awaitEachGesture {
    // The tile clickable consumes the press, so it cannot be required unconsumed here.
    val down = awaitFirstDown(requireUnconsumed = false)
    val from = state.locationAt(down.position.toGrid()) ?: return@awaitEachGesture
    if (!state.canDrag(from)) return@awaitEachGesture
    val slopPx =
      if (down.type == PointerType.Mouse) viewConfiguration.touchSlop * MOUSE_SLOP_FRACTION
      else viewConfiguration.touchSlop
    val slop = awaitDragSlop(down, slopPx) ?: return@awaitEachGesture
    val isTouch = down.type == PointerType.Touch
    if (!state.startDrag(from, slop.position.toGrid(), isTouch)) return@awaitEachGesture
    var last: Offset? = slop.position
    while (true) {
      // The initial pass consumes before the tile clickable sees the event, so it drops its tap.
      val change =
        awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
      if (change == null) {
        last = null
        break
      }
      if (!change.pressed) {
        // A cancelled pointer arrives as a release already consumed: the piece goes back.
        if (change.isConsumed) last = null
        change.consume()
        break
      }
      change.consume()
      last = change.position
      state.moveDrag(change.position.toGrid())
    }
    val target = last?.let { state.locationAt(it.toGrid()) }
    scope.launch { state.drop(target) }
  }
}

/**
 * Waits until the pointer pressed in [down] moves past [slopPx], and returns that move. Returns
 * `null` for a release or a move another handler consumed: the press stays a tap.
 */
private suspend fun AwaitPointerEventScope.awaitDragSlop(
  down: PointerInputChange,
  slopPx: Float,
): PointerInputChange? {
  while (true) {
    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return null
    if (!change.pressed || change.isConsumed) return null
    if ((change.position - down.position).getDistance() > slopPx) {
      change.consume()
      return change
    }
  }
}

/**
 * Draws the piece the player holds at the pointer, larger under a finger, or nothing when no drag
 * runs. The pointer is read in the placement and layer lambdas, so a drag never recomposes.
 */
@Composable
private fun DraggedPiece(state: BoardGridState, tileSize: Dp) {
  val held = state.drag ?: return
  val description =
    formatSingleArgTemplate(stringResource(Res.string.description_board_piece), "${held.piece}")
  Piece(
    held.piece,
    // The tag comes last, so the semantics bounds are where the piece is drawn, at its scale.
    Modifier.size(tileSize)
      .offset {
        val tilePx = tileSize.toPx()
        val pointer = state.dragPointer
        IntOffset(
          ((pointer.x - 0.5f) * tilePx).roundToInt(),
          ((pointer.y - 0.5f) * tilePx).roundToInt(),
        )
      }
      .graphicsLayer {
        val scale = if (held.isTouch && !held.isReturning) TOUCH_DRAG_SCALE else 1f
        scaleX = scale
        scaleY = scale
      }
      .testTag("Dragged ${held.piece}"),
    contentDescription = description,
  )
}

/**
 * Substitutes the single `%1$s` placeholder without the resource formatter.
 *
 * @param template Raw resource string containing a `%1$s` placeholder.
 * @param argument Value substituted for the placeholder.
 */
private fun formatSingleArgTemplate(template: String, argument: String): String {
  return template.replace($$"%1$s", argument)
}
