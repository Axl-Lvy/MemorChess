@file:OptIn(ExperimentalTestApi::class)

package proj.memorchess.axl.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import co.touchlab.kermit.Logger
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.test_util.BOARD_LOAD_TIMEOUT
import proj.memorchess.axl.test_util.ProvideTestResourceReader
import proj.memorchess.axl.test_util.TEST_TIMEOUT
import proj.memorchess.axl.test_util.getNextMoveDescription
import proj.memorchess.axl.test_util.getTileDescription
import proj.memorchess.axl.ui.theme.KineticTheme
import proj.memorchess.axl.ui.util.hasClickLabel

/**
 * Frames the node tree must stay unchanged before content counts as settled. Two equal frames are
 * not enough on wasmJs, where string resources can land a few frames after the first stable tree.
 */
private const val SETTLED_FRAME_COUNT = 10

/**
 * Sets the test content and suspends until it has settled, resources included. Use it instead of
 * [ComposeUiTest.setContent], whose content may still be loading when it returns on wasmJs.
 */
suspend fun ComposeUiTest.setTestContent(content: @Composable () -> Unit) {
  setContent { ProvideTestResourceReader(content) }
  var previousTree: String? = null
  var stableCount = 0
  pumpUntil(TEST_TIMEOUT, "Content settled") {
    val tree = onAllNodes(isRoot(), useUnmergedTree = true).printToString()
    stableCount = if (tree == previousTree) stableCount + 1 else 0
    previousTree = tree
    stableCount >= SETTLED_FRAME_COUNT
  }
}

/**
 * Sets the test content inside a fixed light [KineticTheme], so Kinetic theme locals resolve
 * without Koin.
 */
suspend fun ComposeUiTest.setKineticContent(content: @Composable () -> Unit) {
  setTestContent { KineticTheme(darkTheme = false) { content() } }
}

/**
 * Clicks on a chess board tile with the specified name.
 *
 * @param tileName The algebraic notation of the tile (e.g., "e4", "h8")
 */
suspend fun ComposeUiTest.clickOnTile(tileName: String) {
  waitUntilTileAppears(tileName).performClick()
}

/**
 * Plays a chess move by clicking on the source tile and then the destination tile.
 *
 * @param fromTile The algebraic notation of the source tile (e.g., "e2")
 * @param toTile The algebraic notation of the destination tile (e.g., "e4")
 */
suspend fun ComposeUiTest.playMove(fromTile: String, toTile: String) {
  clickOnTile(fromTile)
  clickOnTile(toTile)
}

suspend fun ComposeUiTest.promoteTo(pieceName: String) {
  waitUntilNodeExists(hasClickLabel("Promote to ${pieceName.lowercase()}")).performClick()
}

/** Clicks the button to reverse/flip the chess board orientation. */
suspend fun ComposeUiTest.clickOnReverse() {
  waitUntilNodeExists(hasContentDescription("Reverse")).assertExists().performClick()
}

/** Clicks the back button to undo the last move. */
suspend fun ComposeUiTest.clickOnBack() {
  waitUntilNodeExists(hasContentDescription("Back")).assertExists().performClick()
  awaitIdle()
}

/** Clicks the forward button to redo a previously undone move. */
suspend fun ComposeUiTest.clickOnNext() {
  waitUntilNodeExists(hasContentDescription("Forward")).assertExists().performClick()
  awaitIdle()
}

/** Clicks the reset button to return the board to its initial state. */
suspend fun ComposeUiTest.clickOnReset() {
  waitUntilNodeExists(hasContentDescription("Reset")).assertExists().performClick()
  awaitIdle()
}

/**
 * Asserts that a specific tile on the chess board is empty (contains no piece).
 *
 * @param tileName The algebraic notation of the tile to check (e.g., "e4")
 */
suspend fun ComposeUiTest.assertTileIsEmpty(tileName: String) {
  waitUntilTileAppears(tileName).assert(hasContentDescription("Piece", substring = true).not())
}

/**
 * Asserts that a specific tile on the chess board contains the specified piece.
 *
 * @param tileName The algebraic notation of the tile to check (e.g., "e4")
 * @param piece The chess piece that should be on the tile
 * @param timeOut The maximum time to wait for the tile to appear
 */
suspend fun ComposeUiTest.assertTileContainsPiece(
  tileName: String,
  piece: ChessPiece,
  timeOut: Duration = TEST_TIMEOUT,
) {
  waitUntilNodeExists(hasTestTag("Piece $piece at $tileName"), timeOut)
}

/**
 * Asserts that a piece has moved from one tile to another. This checks that the source tile is
 * empty and the destination tile contains the specified piece.
 *
 * @param fromTile The algebraic notation of the source tile (e.g., "e2")
 * @param toTile The algebraic notation of the destination tile (e.g., "e4")
 * @param piece The chess piece that should have moved
 */
suspend fun ComposeUiTest.assertPieceMoved(fromTile: String, toTile: String, piece: ChessPiece) {
  waitUntilTileAppears(fromTile)
  assertTileIsEmpty(fromTile)
  waitUntilTileAppears(toTile)
  assertTileContainsPiece(toTile, piece)
}

/**
 * Asserts that a specific move exists in the next move suggestions and returns the node.
 *
 * @param move The algebraic notation of the move (e.g., "e4")
 * @return The SemanticsNodeInteraction representing the move suggestion
 */
suspend fun ComposeUiTest.assertNextMoveExist(move: String): SemanticsNodeInteraction {
  waitUntilNodeExists(hasTestTag(getNextMoveDescription(move)))
  return onNodeWithTag(getNextMoveDescription(move)).assertExists()
}

/** Checks if the board is reversed or not. */
suspend fun ComposeUiTest.isBoardReversed(): Boolean {
  val a1y = waitUntilTileAppears("a1").fetchSemanticsNode().positionOnScreen.y
  val a8y = waitUntilTileAppears("a8").fetchSemanticsNode().positionOnScreen.y
  return a1y < a8y
}

/**
 * Suspends until the board of an asynchronously loading page (e.g. the repertoire viewer, which
 * fetches a PGN in a `LaunchedEffect`) has rendered.
 *
 * @param timeOut The maximum time to wait for the board to render.
 */
suspend fun ComposeUiTest.waitUntilBoardAppears(timeOut: Duration = BOARD_LOAD_TIMEOUT) {
  waitUntilNodeExists(hasClickLabel(getTileDescription("a1")), timeOut)
}

private suspend fun ComposeUiTest.waitUntilTileAppears(tileName: String): SemanticsNodeInteraction =
  waitUntilNodeExists(hasClickLabel(getTileDescription(tileName)))

/**
 * Asserts that a UI element with the specified tag exists and returns it.
 *
 * @param tag The tag used to identify the UI element
 * @return The SemanticsNodeInteraction representing the found element
 * @throws AssertionError if no element with the specified tag exists
 */
suspend fun ComposeUiTest.assertNodeWithTagExists(tag: String): SemanticsNodeInteraction {
  return waitUntilNodeExists(hasTestTag(tag)).assertExists()
}

/**
 * Asserts that no UI element with the specified tag exists.
 *
 * @param tag The tag that should not be present in the UI
 * @throws AssertionError if an element with the specified tag exists
 */
fun ComposeUiTest.assertNodeWithTagDoesNotExists(tag: String) {
  onNodeWithTag(tag).assertDoesNotExist()
}

/**
 * Asserts that a UI element with the specified text exists and returns it.
 *
 * @param text The text to search for in the UI
 * @return The SemanticsNodeInteraction representing the found element
 * @throws AssertionError if no element with the specified text exists
 */
suspend fun ComposeUiTest.assertNodeWithTextExists(text: String): SemanticsNodeInteraction {
  return waitUntilNodeExists(hasText(text)).assertExists()
}

/**
 * Asserts that no UI element with the specified text exists.
 *
 * @param text The text that should not be present in the UI
 * @throws AssertionError if an element with the specified text exists
 */
suspend fun ComposeUiTest.assertNodeWithTextDoesNotExists(text: String) {
  waitUntilNodeDoesNotExist(hasText(text))
}

/** Slides a slider close to its right end. */
suspend fun ComposeUiTest.slideToRight(sliderTestTag: String) {
  slide(sliderTestTag, 0.80f)
}

/** Slides a slider close to its left end. */
suspend fun ComposeUiTest.slideToLeft(sliderTestTag: String) {
  slide(sliderTestTag, 0.10f)
}

private suspend fun ComposeUiTest.slide(sliderTestTag: String, widthFactor: Float) {
  val node = assertNodeWithTagExists(sliderTestTag)
  val width = node.fetchSemanticsNode().size.width
  LOGGER.e { "$width" }
  node.performTouchInput { click(Offset(width * widthFactor, 0f)) }
}

/**
 * Like [ComposeUiTest.waitUntil] but accepts a suspending condition, polled between composition
 * pumps. A nested `runTest` for a plain lambda cannot resolve on wasmJs.
 */
suspend fun ComposeUiTest.waitUntilSuspending(
  timeOut: Duration = TEST_TIMEOUT,
  condition: suspend () -> Boolean,
) {
  pumpUntil(timeOut, "Condition", condition)
}

/**
 * Waits until a UI element with the specified matcher exists and returns it.
 *
 * @param matcher The matcher used to identify the UI element
 * @param timeOut The maximum time to wait for the element to appear
 * @return The SemanticsNodeInteraction representing the found element
 */
suspend fun ComposeUiTest.waitUntilNodeExists(
  matcher: SemanticsMatcher,
  timeOut: Duration = TEST_TIMEOUT,
): SemanticsNodeInteraction {
  pumpUntil(timeOut, "Node matching ${matcher.description} exists") {
    onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
  }
  return onNode(matcher).assertExists()
}

/**
 * Waits until no UI element matches the specified matcher.
 *
 * @param matcher The matcher used to identify the UI element
 * @param timeOut The maximum time to wait for the element to disappear
 */
suspend fun ComposeUiTest.waitUntilNodeDoesNotExist(
  matcher: SemanticsMatcher,
  timeOut: Duration = TEST_TIMEOUT,
) {
  pumpUntil(timeOut, "No node matching ${matcher.description}") {
    onAllNodes(matcher).fetchSemanticsNodes().isEmpty()
  }
}

/**
 * Advances the clock one frame at a time until a UI element matches [matcher], for tests that hold
 * [androidx.compose.ui.test.MainTestClock.autoAdvance] off yet need content that loads
 * asynchronously, such as a string resource on wasmJs.
 *
 * @param matcher The matcher used to identify the UI element
 * @param maxFrames The maximum number of frames to advance
 * @return The SemanticsNodeInteraction representing the found element
 */
suspend fun ComposeUiTest.advanceFramesUntilNodeExists(
  matcher: SemanticsMatcher,
  maxFrames: Int = 10,
): SemanticsNodeInteraction {
  repeat(maxFrames) {
    if (onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()) return onNode(matcher)
    mainClock.advanceTimeByFrame()
    withContext(Dispatchers.Default) {}
  }
  return onNode(matcher).assertExists()
}

/**
 * Pumps frames until [condition] holds.
 *
 * [ComposeUiTest.waitUntil] blocks, which on wasmJs starves both the Compose render loop and the
 * browser event loop (resource `fetch`, IndexedDB, Ktor's `MockEngine`), so the UI never updates
 * inside it. Each iteration here advances one frame, lets the event loop run, then awaits idleness.
 *
 * @throws AssertionError if [condition] still does not hold after [timeOut]
 */
private suspend fun ComposeUiTest.pumpUntil(
  timeOut: Duration,
  description: String,
  condition: suspend () -> Boolean,
) {
  val mark = TimeSource.Monotonic.markNow()
  while (!condition()) {
    if (mark.elapsedNow() > timeOut) {
      throw AssertionError("$description: still not satisfied after $timeOut")
    }
    if (mainClock.autoAdvance) mainClock.advanceTimeByFrame()
    withContext(Dispatchers.Default) {}
    awaitIdle()
  }
}

/** Clicks the "Save Good" button to hold the current line. */
suspend fun ComposeUiTest.clickOnSave() {
  waitUntilNodeExists(hasContentDescription("Save", ignoreCase = true))
    .assertExists()
    .performClick()
}

/**
 * Drags the piece on [fromTile] to [toTile] with a finger, through [viaTile] when it is given.
 *
 * @param fromTile The algebraic notation of the tile the drag starts on (e.g., "e2")
 * @param toTile The algebraic notation of the tile the piece is dropped on (e.g., "e4")
 */
suspend fun ComposeUiTest.dragPiece(fromTile: String, toTile: String, viaTile: String? = null) {
  val waypoints = listOfNotNull(viaTile, toTile).map { tileCenter(it) }
  touchDrag(tileCenter(fromTile), waypoints)
}

/** Drags the piece on [fromTile] with a finger and drops it one tile below the board. */
suspend fun ComposeUiTest.dragPieceOffBoard(fromTile: String) {
  val corners =
    listOf("a1", "h8").map { waitUntilTileAppears(it).fetchSemanticsNode().boundsInRoot }
  val below = corners.maxOf { it.bottom } + corners.first().height
  val start = tileCenter(fromTile)
  touchDrag(start, listOf(Offset(start.x, below)))
}

/** Presses a finger on [fromTile] and moves it two tiles up, without lifting it. */
suspend fun ComposeUiTest.holdPieceAbove(fromTile: String) {
  val start = tileCenter(fromTile)
  val height = waitUntilTileAppears(fromTile).fetchSemanticsNode().boundsInRoot.height
  onRoot().performTouchInput {
    down(start)
    moveInSteps(start, Offset(start.x, start.y - 2 * height))
  }
  awaitIdle()
}

/** Lifts the finger that [holdPieceAbove] pressed. */
suspend fun ComposeUiTest.releasePiece() {
  onRoot().performTouchInput { up() }
  awaitIdle()
}

/**
 * Presses the primary mouse button on [fromTile] and moves right by [tileFraction] of a tile,
 * without releasing it.
 */
suspend fun ComposeUiTest.holdPieceWithMouse(fromTile: String, tileFraction: Float) {
  val start = tileCenter(fromTile)
  val width = waitUntilTileAppears(fromTile).fetchSemanticsNode().boundsInRoot.width
  onRoot().performMouseInput {
    moveTo(start)
    press()
    moveTo(Offset(start.x + width * tileFraction, start.y))
  }
  awaitIdle()
}

/** Releases the mouse button that [holdPieceWithMouse] pressed. */
suspend fun ComposeUiTest.releaseMouse() {
  onRoot().performMouseInput { release() }
  awaitIdle()
}

private suspend fun ComposeUiTest.tileCenter(tileName: String): Offset =
  waitUntilTileAppears(tileName).fetchSemanticsNode().boundsInRoot.center

private suspend fun ComposeUiTest.touchDrag(start: Offset, waypoints: List<Offset>) {
  onRoot().performTouchInput {
    down(start)
    var from = start
    for (point in waypoints) {
      moveInSteps(from, point)
      from = point
    }
    up()
  }
  awaitIdle()
}

/** Moves the pressed finger from [from] to [to] in small steps, past the touch slop. */
private fun TouchInjectionScope.moveInSteps(from: Offset, to: Offset) {
  for (step in 1..DRAG_STEPS) moveTo(lerp(from, to, step / DRAG_STEPS.toFloat()))
}

private const val DRAG_STEPS = 10

private val LOGGER = Logger.withTag("ComposeUiTest")
