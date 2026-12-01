package proj.memorchess.axl.ui.components.training

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.streak_milestone_back_on_it
import memorchess.composeapp.generated.resources.streak_milestone_days
import memorchess.composeapp.generated.resources.streak_milestone_first_day
import memorchess.composeapp.generated.resources.streak_milestone_second_day
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import proj.memorchess.axl.core.config.CELEBRATE_STREAK_MILESTONES_SETTING
import proj.memorchess.axl.core.streak.StreakMilestone
import proj.memorchess.axl.core.streak.StreakTracker
import proj.memorchess.axl.ui.theme.KineticMotion
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

private val DISPLAY_DURATION = 2.seconds
private val EXIT_DURATION = 200.milliseconds

/**
 * Shows a short pill for each milestone [streakTracker] emits, unless
 * [CELEBRATE_STREAK_MILESTONES_SETTING] is off or reduce motion is on.
 */
@Composable
fun StreakMilestoneCelebration(
  modifier: Modifier = Modifier,
  streakTracker: StreakTracker = koinInject(),
) {
  val visibility = remember { MutableTransitionState(false) }
  // Kept after the pill hides, so its text stays during the exit animation.
  var shown by remember { mutableStateOf<StreakMilestone?>(null) }
  LaunchedEffect(streakTracker) {
    streakTracker.milestones.collectLatest { milestone ->
      if (
        CELEBRATE_STREAK_MILESTONES_SETTING.getValue() && KineticMotion.shouldShowStreakMilestone()
      ) {
        shown = milestone
        visibility.targetState = true
        delay(DISPLAY_DURATION)
        visibility.targetState = false
      }
    }
  }
  AnimatedVisibility(
    visibleState = visibility,
    modifier = modifier,
    enter = scaleIn(KineticMotion.Celebratory.streakMilestone()) + fadeIn(),
    exit = fadeOut(tween(EXIT_DURATION.inWholeMilliseconds.toInt())),
  ) {
    shown?.let { StreakMilestonePill(it) }
  }
}

@Composable
private fun StreakMilestonePill(milestone: StreakMilestone) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  Text(
    text = milestoneText(milestone),
    modifier =
      Modifier.testTag("streak_milestone_pill")
        .background(palette.streak, MaterialTheme.shapes.small)
        .padding(vertical = 10.dp, horizontal = 16.dp),
    maxLines = 1,
    style = typography.labelSm.copy(fontWeight = FontWeight.Black, color = palette.onStreak),
  )
}

@Composable
private fun milestoneText(milestone: StreakMilestone): String =
  when (milestone) {
    StreakMilestone.FirstDay -> stringResource(Res.string.streak_milestone_first_day)
    StreakMilestone.BackOnIt -> stringResource(Res.string.streak_milestone_back_on_it)
    StreakMilestone.SecondDay -> stringResource(Res.string.streak_milestone_second_day)
    is StreakMilestone.Streak -> stringResource(Res.string.streak_milestone_days, milestone.days)
  }
