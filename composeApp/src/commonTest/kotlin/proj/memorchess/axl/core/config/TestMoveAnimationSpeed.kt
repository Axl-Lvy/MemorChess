package proj.memorchess.axl.core.config

import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class TestMoveAnimationSpeed {

  @Test
  fun noneSkipsTheAnimationEntirely() {
    MoveAnimationSpeed.NONE.duration shouldBe Duration.ZERO
  }

  @Test
  fun fastIsAShortButVisibleSlide() {
    MoveAnimationSpeed.FAST.duration shouldBeGreaterThan Duration.ZERO
    MoveAnimationSpeed.FAST.duration shouldBeLessThan MoveAnimationSpeed.NORMAL.duration
  }

  @Test
  fun normalKeepsThePreviousDefaultDuration() {
    MoveAnimationSpeed.NORMAL.duration shouldBe 500.milliseconds
  }
}
