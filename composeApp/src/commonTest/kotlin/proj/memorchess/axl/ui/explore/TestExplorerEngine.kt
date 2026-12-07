package proj.memorchess.axl.ui.explore

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import fr.axl_lvy.stockfish_multiplatform.uninstallStockfish
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import proj.memorchess.axl.core.config.BEST_MOVE_ARROW_ENABLED_SETTING
import proj.memorchess.axl.core.config.EVAL_BAR_ENABLED_SETTING
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.test_util.engineIsBuiltIn
import proj.memorchess.axl.test_util.installLocalLiteEngine
import proj.memorchess.axl.ui.advanceFramesUntilNodeExists
import proj.memorchess.axl.ui.assertNodeWithTagDoesNotExists
import proj.memorchess.axl.ui.pages.Explore
import proj.memorchess.axl.ui.setTestContent
import proj.memorchess.axl.ui.waitUntilBoardAppears
import proj.memorchess.axl.ui.waitUntilNodeDoesNotExist
import proj.memorchess.axl.ui.waitUntilNodeExists

private const val ENGINE_HINT_TAG = "explorerEngineHint"
private const val EVAL_READOUT_TAG = "evalReadout"
private const val EVAL_TOGGLE_DESCRIPTION = "Toggle evaluation bar"
private val ENGINE_TIMEOUT = 30.seconds
private const val HINT_GONE_AFTER_MS = 4_500L

/** Checks that the Explorer runs the engine only when one is installed. */
@OptIn(ExperimentalTestApi::class)
class TestExplorerEngine : TestWithKoin() {

  // ALL_SETTINGS_ITEMS, which the teardown resets, leaves out the engine toggles.
  private fun explorerTest(
    evalBar: Boolean,
    arrow: Boolean,
    block: suspend ComposeUiTest.() -> Unit,
  ) = runComposeUiTest {
    // Every test here uninstalls the engine, which a built-in engine ignores.
    if (engineIsBuiltIn()) return@runComposeUiTest
    koinSetUp()
    EVAL_BAR_ENABLED_SETTING.setValue(evalBar)
    BEST_MOVE_ARROW_ENABLED_SETTING.setValue(arrow)
    try {
      block()
    } finally {
      EVAL_BAR_ENABLED_SETTING.reset()
      BEST_MOVE_ARROW_ENABLED_SETTING.reset()
      koinTearDown()
    }
  }

  @Test
  fun evalBarToggleWithNothingInstalledShowsHint() =
    explorerTest(evalBar = false, arrow = false) {
      uninstallStockfish()
      setTestContent { InitializeApp { Explore() } }
      waitUntilBoardAppears()
      // Auto-advance would run the hint's timer out before the first check.
      mainClock.autoAdvance = false

      waitUntilNodeExists(hasContentDescription(EVAL_TOGGLE_DESCRIPTION)).performClick()

      advanceFramesUntilNodeExists(hasTestTag(ENGINE_HINT_TAG)).assertIsDisplayed()
      EVAL_BAR_ENABLED_SETTING.getValue() shouldBe false
      mainClock.advanceTimeBy(HINT_GONE_AFTER_MS)
      assertNodeWithTagDoesNotExists(ENGINE_HINT_TAG)
    }

  @Test
  fun syncedEvalBarOnWithNothingInstalledShowsHintAndNoEvaluation() =
    explorerTest(evalBar = true, arrow = false) {
      uninstallStockfish()

      setTestContent { InitializeApp { Explore() } }
      waitUntilBoardAppears()

      waitUntilNodeExists(hasTestTag(ENGINE_HINT_TAG)).assertIsDisplayed()
      assertNodeWithTagDoesNotExists(EVAL_READOUT_TAG)
    }

  @Test
  fun syncedArrowOnWithNothingInstalledShowsHint() =
    explorerTest(evalBar = false, arrow = true) {
      uninstallStockfish()

      setTestContent { InitializeApp { Explore() } }
      waitUntilBoardAppears()

      waitUntilNodeExists(hasTestTag(ENGINE_HINT_TAG)).assertIsDisplayed()
    }

  @Test
  fun evalToggleWithNothingInstalledKeepsTheSyncedSetting() =
    explorerTest(evalBar = true, arrow = false) {
      uninstallStockfish()
      setTestContent { InitializeApp { Explore() } }
      waitUntilBoardAppears()

      waitUntilNodeExists(hasContentDescription(EVAL_TOGGLE_DESCRIPTION)).performClick()
      waitForIdle()

      EVAL_BAR_ENABLED_SETTING.getValue() shouldBe true
      waitUntilNodeExists(hasTestTag(ENGINE_HINT_TAG)).assertIsDisplayed()
    }

  @Test
  fun reinstallingTheEngineRestartsEvaluation() =
    explorerTest(evalBar = true, arrow = false) {
      installLocalLiteEngine()
      setTestContent { InitializeApp { Explore() } }
      waitUntilNodeExists(hasTestTag(EVAL_READOUT_TAG), ENGINE_TIMEOUT)

      uninstallStockfish()

      waitUntilNodeDoesNotExist(hasTestTag(EVAL_READOUT_TAG))
      waitUntilNodeExists(hasTestTag(ENGINE_HINT_TAG))

      installLocalLiteEngine()

      waitUntilNodeExists(hasTestTag(EVAL_READOUT_TAG), ENGINE_TIMEOUT)
    }
}
