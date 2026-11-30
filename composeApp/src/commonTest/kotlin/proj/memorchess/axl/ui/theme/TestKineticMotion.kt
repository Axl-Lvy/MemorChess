package proj.memorchess.axl.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.config.REDUCE_MOTION_SETTING
import proj.memorchess.axl.test_util.TestWithKoin

class TestKineticMotion : TestWithKoin() {

  @kotlin.test.Test
  fun `celebratory springs match the mockup's exact damping and stiffness`() = test {
    val correctAnswer = KineticMotion.Celebratory.correctAnswer<Float>()
    val streakMilestone = KineticMotion.Celebratory.streakMilestone<Float>()

    val correctAnswerSpring = correctAnswer.shouldBeInstanceOf<SpringSpec<Float>>()
    correctAnswerSpring.dampingRatio shouldBe 0.4f
    correctAnswerSpring.stiffness shouldBe 500f
    val streakMilestoneSpring = streakMilestone.shouldBeInstanceOf<SpringSpec<Float>>()
    streakMilestoneSpring.dampingRatio shouldBe 0.35f
    streakMilestoneSpring.stiffness shouldBe 400f
  }

  @kotlin.test.Test
  fun `routine springs match the mockup's exact damping and stiffness`() = test {
    val screenTransition = KineticMotion.Routine.screenTransition<Float>()
    val buttonPress = KineticMotion.Routine.buttonPress<Float>()
    val bottomSheet = KineticMotion.Routine.bottomSheet<Float>()
    val iconPop = KineticMotion.Routine.iconPop<Float>()

    val screenTransitionSpring = screenTransition.shouldBeInstanceOf<SpringSpec<Float>>()
    screenTransitionSpring.dampingRatio shouldBe 0.8f
    screenTransitionSpring.stiffness shouldBe 600f
    val buttonPressSpring = buttonPress.shouldBeInstanceOf<SpringSpec<Float>>()
    buttonPressSpring.dampingRatio shouldBe 0.85f
    buttonPressSpring.stiffness shouldBe 700f
    val bottomSheetSpring = bottomSheet.shouldBeInstanceOf<SpringSpec<Float>>()
    bottomSheetSpring.dampingRatio shouldBe 0.78f
    bottomSheetSpring.stiffness shouldBe 560f
    // iconPop reuses screenTransition's exact spring: the mockup pins only the pop's amplitude.
    val iconPopSpring = iconPop.shouldBeInstanceOf<SpringSpec<Float>>()
    iconPopSpring.dampingRatio shouldBe 0.8f
    iconPopSpring.stiffness shouldBe 600f
  }

  @kotlin.test.Test
  fun `routine tweens land within the mockup's 90 to 300 millisecond window`() = test {
    val wrongAnswer = KineticMotion.Routine.wrongAnswer<Float>()
    val loadingSkeleton = KineticMotion.Routine.loadingSkeleton<Float>()

    wrongAnswer.shouldBeInstanceOf<TweenSpec<Float>>().durationMillis shouldBe 120
    loadingSkeleton.shouldBeInstanceOf<TweenSpec<Float>>().durationMillis shouldBe 300
  }

  @kotlin.test.Test
  fun `reduce motion collapses the correct answer spring to the flat tween`() = test {
    REDUCE_MOTION_SETTING.setValue(true)

    val spec = KineticMotion.Celebratory.correctAnswer<Float>()

    spec.shouldBeInstanceOf<TweenSpec<Float>>().durationMillis shouldBe 120
  }

  @kotlin.test.Test
  fun `reduce motion collapses the streak milestone spring to the flat tween`() = test {
    REDUCE_MOTION_SETTING.setValue(true)

    val spec = KineticMotion.Celebratory.streakMilestone<Float>()

    spec.shouldBeInstanceOf<TweenSpec<Float>>().durationMillis shouldBe 120
  }

  @kotlin.test.Test
  fun `reduce motion collapses every routine spring to the flat tween`() = test {
    REDUCE_MOTION_SETTING.setValue(true)

    val specs =
      listOf(
        KineticMotion.Routine.screenTransition<Float>(),
        KineticMotion.Routine.buttonPress<Float>(),
        KineticMotion.Routine.bottomSheet<Float>(),
        KineticMotion.Routine.iconPop<Float>(),
      )

    for (spec in specs) {
      spec.shouldBeInstanceOf<TweenSpec<Float>>().durationMillis shouldBe 120
    }
  }

  @kotlin.test.Test
  fun `routine tweens are unaffected by reduce motion because they are already flat`() = test {
    val before = KineticMotion.Routine.wrongAnswer<Float>().shouldBeInstanceOf<TweenSpec<Float>>()
    REDUCE_MOTION_SETTING.setValue(true)

    val after = KineticMotion.Routine.wrongAnswer<Float>().shouldBeInstanceOf<TweenSpec<Float>>()

    after.durationMillis shouldBe before.durationMillis
  }

  @kotlin.test.Test
  fun `celebratory spring resolves reduce motion fresh on every call rather than caching`() = test {
    KineticMotion.Celebratory.correctAnswer<Float>().shouldBeInstanceOf<SpringSpec<Float>>()

    REDUCE_MOTION_SETTING.setValue(true)
    val afterEnabling = KineticMotion.Celebratory.correctAnswer<Float>()

    afterEnabling.shouldBeInstanceOf<TweenSpec<Float>>().durationMillis shouldBe 120
  }

  @kotlin.test.Test
  fun `streak milestone overlay shows by default`() = test {
    KineticMotion.shouldShowStreakMilestone() shouldBe true
  }

  @kotlin.test.Test
  fun `reduce motion skips the streak milestone overlay entirely`() = test {
    REDUCE_MOTION_SETTING.setValue(true)

    KineticMotion.shouldShowStreakMilestone() shouldBe false
  }

  @kotlin.test.Test
  fun `board training feedback animates by default`() = test {
    KineticMotion.shouldAnimateBoardFeedback() shouldBe true
  }

  @kotlin.test.Test
  fun `reduce motion skips board training feedback animation`() = test {
    REDUCE_MOTION_SETTING.setValue(true)

    KineticMotion.shouldAnimateBoardFeedback() shouldBe false
  }

  @kotlin.test.Test
  fun `iconPop plays by default`() = test { KineticMotion.shouldPlayIconPop() shouldBe true }

  @kotlin.test.Test
  fun `reduce motion skips the icon pop entirely`() = test {
    REDUCE_MOTION_SETTING.setValue(true)

    KineticMotion.shouldPlayIconPop() shouldBe false
  }

  @kotlin.test.Test
  fun `reduce motion collapses tabEnter to the same plain fade regardless of direction`() = test {
    REDUCE_MOTION_SETTING.setValue(true)
    val plainFade = fadeIn(animationSpec = KineticMotion.Routine.screenTransition())

    val fromRight = KineticMotion.tabEnter(fromRight = true)
    val fromLeft = KineticMotion.tabEnter(fromRight = false)

    fromRight shouldBe plainFade
    fromLeft shouldBe plainFade
  }

  @kotlin.test.Test
  fun `full motion tabEnter also slides so it differs from the plain fade`() = test {
    val enter = KineticMotion.tabEnter(fromRight = true)

    enter shouldNotBe fadeIn(animationSpec = KineticMotion.Routine.screenTransition())
  }

  @kotlin.test.Test
  fun `tabExit is always a plain fade with or without reduce motion`() = test {
    KineticMotion.tabExit() shouldBe
      fadeOut(animationSpec = KineticMotion.Routine.screenTransition())
    REDUCE_MOTION_SETTING.setValue(true)
    KineticMotion.tabExit() shouldBe
      fadeOut(animationSpec = KineticMotion.Routine.screenTransition())
  }

  @kotlin.test.Test
  fun `piece slide duration follows the move animation speed`() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NONE)
    KineticMotion.pieceSlideDuration() shouldBe Duration.ZERO
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.FAST)
    KineticMotion.pieceSlideDuration() shouldBe 200.milliseconds
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    KineticMotion.pieceSlideDuration() shouldBe 500.milliseconds
  }

  @kotlin.test.Test
  fun `reduce motion collapses the piece slide to nothing at every speed`() = test {
    REDUCE_MOTION_SETTING.setValue(true)

    for (speed in MoveAnimationSpeed.entries) {
      MOVE_ANIMATION_SPEED_SETTING.setValue(speed)
      KineticMotion.pieceSlideDuration() shouldBe Duration.ZERO
    }
  }
}
