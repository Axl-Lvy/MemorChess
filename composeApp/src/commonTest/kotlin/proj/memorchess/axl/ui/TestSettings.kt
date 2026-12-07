package proj.memorchess.axl.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import fr.axl_lvy.stockfish_multiplatform.StockfishInstall
import fr.axl_lvy.stockfish_multiplatform.StockfishVariant
import fr.axl_lvy.stockfish_multiplatform.installedStockfish
import fr.axl_lvy.stockfish_multiplatform.stockfishSources
import fr.axl_lvy.stockfish_multiplatform.uninstallStockfish
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import org.koin.core.component.inject
import proj.memorchess.axl.core.config.CELEBRATE_STREAK_MILESTONES_SETTING
import proj.memorchess.axl.core.config.EVAL_BAR_ENABLED_SETTING
import proj.memorchess.axl.core.config.MAX_NEW_MOVES_PER_DAY_SETTING
import proj.memorchess.axl.core.config.MAX_TOTAL_MOVES_PER_DAY_SETTING
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.config.REDUCE_MOTION_SETTING
import proj.memorchess.axl.core.config.TRAINING_MOVE_DELAY_SETTING
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.streak.StreakTracker
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.test_util.drainAllNodes
import proj.memorchess.axl.test_util.engineIsBuiltIn
import proj.memorchess.axl.test_util.localEngineSources
import proj.memorchess.axl.ui.pages.SETTINGS_SECTION_LIST_TAG
import proj.memorchess.axl.ui.pages.Settings

@OptIn(ExperimentalTestApi::class)
class TestSettings : TestWithKoin() {

  private val database: DatabaseQueryManager by inject()
  private val streakTracker: StreakTracker by inject()

  private fun runTestFromSetup(block: suspend ComposeUiTest.() -> Unit) = runComposeUiTest {
    koinSetUp()
    try {
      setTestContent { InitializeApp { Settings() } }
      block()
    } finally {
      koinTearDown()
    }
  }

  @Test
  fun testTrainingMoveDelaySlider() = runTestFromSetup {
    assertNodeWithTagExists(TRAINING_MOVE_DELAY_SETTING.name)

    slideToRight(TRAINING_MOVE_DELAY_SETTING.name)
    assertTrue { TRAINING_MOVE_DELAY_SETTING.getValue() > 2.seconds }
    slideToLeft(TRAINING_MOVE_DELAY_SETTING.name)
    assertTrue { TRAINING_MOVE_DELAY_SETTING.getValue() < 2.seconds }
  }

  @Test
  fun testMoveAnimationSpeedPickerStoresEachOption() = runTestFromSetup {
    val picker = assertNodeWithTagExists(MOVE_ANIMATION_SPEED_SETTING.name)

    // Reversed so every tap changes the value: test setup already starts at NONE.
    MoveAnimationSpeed.entries.withIndex().reversed().forEach { (index, speed) ->
      picker.onChildAt(index).performClick()

      assertEquals(speed, MOVE_ANIMATION_SPEED_SETTING.getValue())
    }
  }

  @Test
  fun testReduceMotionToggleIsReachableFromSettings() = runTestFromSetup {
    assertNodeWithTagExists(REDUCE_MOTION_SETTING.name).performClick()
    assertTrue { REDUCE_MOTION_SETTING.getValue() }

    assertNodeWithTagExists(REDUCE_MOTION_SETTING.name).performClick()
    assertTrue { !REDUCE_MOTION_SETTING.getValue() }
  }

  @Test
  fun celebrateStreakMilestonesToggle() = runTestFromSetup {
    CELEBRATE_STREAK_MILESTONES_SETTING.getValue() shouldBe true
    val tag = CELEBRATE_STREAK_MILESTONES_SETTING.name
    onNodeWithTag(SETTINGS_SECTION_LIST_TAG).performScrollToNode(hasTestTag(tag))

    assertNodeWithTagExists(tag).performClick()
    CELEBRATE_STREAK_MILESTONES_SETTING.getValue() shouldBe false

    assertNodeWithTagExists(tag).performClick()
    CELEBRATE_STREAK_MILESTONES_SETTING.getValue() shouldBe true
  }

  @Test
  fun testMaxNewMovesInputCommitsTypedValue() = runTestFromSetup {
    assertNodeWithTagExists(MAX_NEW_MOVES_PER_DAY_SETTING.name).performTextReplacement("25")
    assertEquals(25, MAX_NEW_MOVES_PER_DAY_SETTING.getValue())
  }

  @Test
  fun testMaxTotalMovesInputCommitsTypedValue() = runTestFromSetup {
    assertNodeWithTagExists(MAX_TOTAL_MOVES_PER_DAY_SETTING.name).performTextReplacement("150")
    assertEquals(150, MAX_TOTAL_MOVES_PER_DAY_SETTING.getValue())
  }

  @Test
  fun testNumberInputAcceptsZero() = runTestFromSetup {
    assertNodeWithTagExists(MAX_NEW_MOVES_PER_DAY_SETTING.name).performTextReplacement("0")
    assertEquals(0, MAX_NEW_MOVES_PER_DAY_SETTING.getValue())
  }

  @Test
  fun testNumberInputIgnoresNonNumericCharacters() = runTestFromSetup {
    assertNodeWithTagExists(MAX_NEW_MOVES_PER_DAY_SETTING.name).performTextReplacement("1a2")
    assertEquals(12, MAX_NEW_MOVES_PER_DAY_SETTING.getValue())
  }

  @Test
  fun testEmptyNumberInputKeepsPreviousValue() = runTestFromSetup {
    val field = assertNodeWithTagExists(MAX_NEW_MOVES_PER_DAY_SETTING.name)
    field.performTextReplacement("7")
    assertEquals(7, MAX_NEW_MOVES_PER_DAY_SETTING.getValue())
    field.performTextClearance()
    assertEquals(7, MAX_NEW_MOVES_PER_DAY_SETTING.getValue())
  }

  @Test
  fun testNumberInputCapsDigitCount() = runTestFromSetup {
    // Ten digits are typed; only the first six are kept, so the value never overflows Int.
    assertNodeWithTagExists(MAX_TOTAL_MOVES_PER_DAY_SETTING.name)
      .performTextReplacement("1234567890")
    assertEquals(123456, MAX_TOTAL_MOVES_PER_DAY_SETTING.getValue())
  }

  @Test
  fun aboutShowsADevelopmentBuildWithoutUpdateButtons() = runTestFromSetup {
    onNodeWithTag(SETTINGS_SECTION_LIST_TAG).performScrollToNode(hasTestTag("installedVersion"))

    assertNodeWithTextExists("Development build")
    assertNodeWithTagDoesNotExists("checkForUpdatesButton")
  }

  @Test
  fun testResetButton() = runTestFromSetup {
    TRAINING_MOVE_DELAY_SETTING.setValue(3.0.seconds)
    MAX_NEW_MOVES_PER_DAY_SETTING.setValue(5)

    // The Danger Zone is composed only once scrolled into view.
    onNodeWithTag(SETTINGS_SECTION_LIST_TAG).performScrollToNode(hasTestTag("resetConfigButton"))
    assertNodeWithTagExists("resetConfigButton").performClick()
    assertNodeWithTagExists("confirmDialog")
    assertNodeWithTagExists("confirmDialogOkButton").performClick()

    waitUntilSuspending {
      TRAINING_MOVE_DELAY_SETTING.defaultValue == TRAINING_MOVE_DELAY_SETTING.getValue()
    }
    assertEquals(
      MAX_NEW_MOVES_PER_DAY_SETTING.defaultValue,
      MAX_NEW_MOVES_PER_DAY_SETTING.getValue(),
    )
  }

  @Test
  fun testEraseAllDataButton() = runTestFromSetup {
    database.insertNodes(
      DataNode(
        PositionKey.START_POSITION,
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    streakTracker.recordReview()
    assertNodeWithTagDoesNotExists("confirmDialog")

    // The Danger Zone is composed only once scrolled into view.
    onNodeWithTag(SETTINGS_SECTION_LIST_TAG).performScrollToNode(hasTestTag("eraseAllDataButton"))

    assertNodeWithTagExists("eraseAllDataButton").performClick()
    assertNodeWithTagExists("confirmDialog")
    assertNodeWithTagExists("confirmDialogCancelButton").performClick()

    val positionsAfterCancel = drainAllNodes(database)
    assertTrue("Database should not have been cleared after cancel") {
      positionsAfterCancel.isNotEmpty()
    }

    assertNodeWithTagExists("eraseAllDataButton").performClick()
    assertNodeWithTagExists("confirmDialogOkButton").performClick()

    waitUntilSuspending { drainAllNodes(database).isEmpty() }

    waitUntilSuspending { streakTracker.streakDays() == 0 }
  }

  @Test
  fun engineTogglesAreDisabledWithNothingInstalled() = runComposeUiTest {
    if (engineIsBuiltIn()) return@runComposeUiTest
    koinSetUp()
    try {
      uninstallStockfish()
      setTestContent { InitializeApp { Settings() } }
      val tag = EVAL_BAR_ENABLED_SETTING.name

      onNodeWithTag(SETTINGS_SECTION_LIST_TAG).performScrollToNode(hasTestTag(tag))

      assertNodeWithTagExists(tag).assertIsNotEnabled()
    } finally {
      koinTearDown()
    }
  }

  @Test
  fun downloadContinuesAfterLeavingSettings() = runComposeUiTest {
    if (engineIsBuiltIn()) return@runComposeUiTest
    koinSetUp()
    try {
      uninstallStockfish()
      localEngineSources()?.let { stockfishSources = it }
      var onSettings by mutableStateOf(true)
      setTestContent { InitializeApp { if (onSettings) Settings() else Text("Elsewhere") } }
      onNodeWithTag(SETTINGS_SECTION_LIST_TAG).performScrollToNode(hasTestTag("engineInstallLite"))
      assertNodeWithTagExists("engineInstallLite").performClick()

      onSettings = false
      waitUntilSuspending {
        installedStockfish.value == StockfishInstall.Installed(StockfishVariant.LITE)
      }
      onSettings = true

      onNodeWithTag(SETTINGS_SECTION_LIST_TAG).performScrollToNode(hasTestTag("engineStatus"))
      waitUntilNodeExists(hasTestTag("engineStatus").and(hasText("Lite engine", substring = true)))
    } finally {
      koinTearDown()
    }
  }
}
