package proj.memorchess.axl.ui.components.training

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import proj.memorchess.axl.core.config.CELEBRATE_STREAK_MILESTONES_SETTING
import proj.memorchess.axl.core.config.REDUCE_MOTION_SETTING
import proj.memorchess.axl.core.data.DailyActivityRecord
import proj.memorchess.axl.core.streak.StreakTracker
import proj.memorchess.axl.test_util.InMemoryDailyActivityStore
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.ui.advanceFramesUntilNodeExists
import proj.memorchess.axl.ui.setKineticContent

private const val PILL_TAG = "streak_milestone_pill"
private const val FRAMES_TO_SHOW = 60

@OptIn(ExperimentalTestApi::class)
class TestStreakMilestoneCelebration : TestWithKoin() {

  private val day = LocalDate(2026, 9, 1)

  /**
   * Renders the celebration over a tracker whose previous day ended a streak of [yesterdayStreak]
   * days, freezes the clock, then runs [block].
   */
  private fun runCelebrationTest(
    yesterdayStreak: Int = 0,
    block: suspend ComposeUiTest.(StreakTracker) -> Unit,
  ) = runComposeUiTest {
    koinSetUp()
    try {
      val store = InMemoryDailyActivityStore()
      if (yesterdayStreak > 0) {
        store.putRecord(
          DailyActivityRecord(
            date = day.minus(1, DateTimeUnit.DAY),
            cardsReviewed = 1,
            isActive = true,
            streakLength = yesterdayStreak,
          ),
        )
      }
      val tracker = StreakTracker(store)
      setKineticContent { StreakMilestoneCelebration(streakTracker = tracker) }
      mainClock.autoAdvance = false
      block(tracker)
    } finally {
      koinTearDown()
    }
  }

  private suspend fun StreakTracker.answerFirstReview(cardSeenBefore: Boolean = false) {
    recordReview(day, cardSeenBefore)
    recordCorrectAnswer(day)
  }

  private suspend fun ComposeUiTest.advanceFrames(count: Int = FRAMES_TO_SHOW) {
    repeat(count) {
      mainClock.advanceTimeByFrame()
      withContext(Dispatchers.Default) {}
    }
  }

  @Test
  fun `first review of a fresh store shows day one`() = runCelebrationTest { tracker ->
    tracker.answerFirstReview()

    advanceFramesUntilNodeExists(hasText("Day 1. Let's go!"), FRAMES_TO_SHOW).assertExists()
  }

  @Test
  fun `first review of a seen card shows back on it`() = runCelebrationTest { tracker ->
    tracker.answerFirstReview(cardSeenBefore = true)

    advanceFramesUntilNodeExists(hasText("Back on it!"), FRAMES_TO_SHOW).assertExists()
  }

  @Test
  fun `second consecutive day shows two days in a row`() =
    runCelebrationTest(yesterdayStreak = 1) { tracker ->
      tracker.answerFirstReview()

      advanceFramesUntilNodeExists(hasText("Two days in a row!"), FRAMES_TO_SHOW).assertExists()
    }

  @Test
  fun `third consecutive day shows a three day streak`() =
    runCelebrationTest(yesterdayStreak = 2) { tracker ->
      tracker.answerFirstReview()

      advanceFramesUntilNodeExists(hasText("3-day streak!"), FRAMES_TO_SHOW).assertExists()
    }

  @Test
  fun `the pill leaves after its display time`() = runCelebrationTest { tracker ->
    tracker.answerFirstReview()
    advanceFramesUntilNodeExists(hasText("Day 1. Let's go!"), FRAMES_TO_SHOW)

    mainClock.advanceTimeBy(2_500)
    advanceFrames()

    onNodeWithTag(PILL_TAG).assertDoesNotExist()
  }

  @Test
  fun `toggle off shows no pill`() = runCelebrationTest { tracker ->
    CELEBRATE_STREAK_MILESTONES_SETTING.setValue(false)

    tracker.answerFirstReview()
    advanceFrames()

    onNodeWithTag(PILL_TAG).assertDoesNotExist()
  }

  @Test
  fun `reduce motion shows no pill with the toggle on`() = runCelebrationTest { tracker ->
    REDUCE_MOTION_SETTING.setValue(true)

    tracker.answerFirstReview()
    advanceFrames()

    onNodeWithTag(PILL_TAG).assertDoesNotExist()
  }

  @Test
  fun `toggle off after composition shows no pill`() = runCelebrationTest { tracker ->
    advanceFrames(count = 5)
    CELEBRATE_STREAK_MILESTONES_SETTING.setValue(false)

    tracker.answerFirstReview()
    advanceFrames()

    onNodeWithTag(PILL_TAG).assertDoesNotExist()
  }
}
