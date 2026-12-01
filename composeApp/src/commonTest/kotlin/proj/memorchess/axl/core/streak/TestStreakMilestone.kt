package proj.memorchess.axl.core.streak

import io.kotest.matchers.shouldBe
import kotlin.test.Test

class TestStreakMilestone {

  @Test
  fun `length 0 gives no milestone`() {
    StreakMilestone.forStreakLength(0, cardSeenBefore = false) shouldBe null
  }

  @Test
  fun `length 1 for a new user is the first day`() {
    StreakMilestone.forStreakLength(1, cardSeenBefore = false) shouldBe StreakMilestone.FirstDay
  }

  @Test
  fun `length 1 for a returning user is back on it`() {
    StreakMilestone.forStreakLength(1, cardSeenBefore = true) shouldBe StreakMilestone.BackOnIt
  }

  @Test
  fun `length 2 is the second day whatever the card history`() {
    StreakMilestone.forStreakLength(2, cardSeenBefore = false) shouldBe StreakMilestone.SecondDay
    StreakMilestone.forStreakLength(2, cardSeenBefore = true) shouldBe StreakMilestone.SecondDay
  }

  @Test
  fun `length 3 is a streak milestone`() {
    StreakMilestone.forStreakLength(3, cardSeenBefore = true) shouldBe StreakMilestone.Streak(3)
  }

  @Test
  fun `length 4 gives no milestone`() {
    StreakMilestone.forStreakLength(4, cardSeenBefore = true) shouldBe null
  }

  @Test
  fun `length 5 is a streak milestone`() {
    StreakMilestone.forStreakLength(5, cardSeenBefore = true) shouldBe StreakMilestone.Streak(5)
  }

  @Test
  fun `length 144 is a streak milestone`() {
    StreakMilestone.forStreakLength(144, cardSeenBefore = true) shouldBe StreakMilestone.Streak(144)
  }

  @Test
  fun `length 145 gives no milestone`() {
    StreakMilestone.forStreakLength(145, cardSeenBefore = true) shouldBe null
  }

  @Test
  fun `length 4181 is a streak milestone`() {
    StreakMilestone.forStreakLength(4181, cardSeenBefore = true) shouldBe
      StreakMilestone.Streak(4181)
  }

  @Test
  fun `the largest int gives no milestone`() {
    StreakMilestone.forStreakLength(Int.MAX_VALUE, cardSeenBefore = true) shouldBe null
  }
}
