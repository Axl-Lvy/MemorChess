package proj.memorchess.axl.ui.components.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.FastForward
import compose.icons.feathericons.Play
import compose.icons.feathericons.SkipForward
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.settings_move_animation
import memorchess.composeapp.generated.resources.settings_move_animation_fast
import memorchess.composeapp.generated.resources.settings_move_animation_none
import memorchess.composeapp.generated.resources.settings_move_animation_normal
import memorchess.composeapp.generated.resources.settings_reduce_motion
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.config.APP_THEME_SETTING
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.config.REDUCE_MOTION_SETTING
import proj.memorchess.axl.ui.components.controls.KineticSegmentedControl
import proj.memorchess.axl.ui.components.controls.KineticToggleRow
import proj.memorchess.axl.ui.theme.AppThemeSetting
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/**
 * Display & Theme settings section content. Renders the app theme picker (LIGHT/DARK/SYSTEM), the
 * reduce motion toggle, and the move animation speed picker.
 *
 * @param reloadKey value used to force re-reading the persisted settings on external reloads.
 * @param onReload called after the user changes the app theme so the parent can refresh dependent
 *   composables.
 */
@Composable
fun DisplayAndThemeSection(reloadKey: Any, onReload: () -> Unit = {}) {
  var theme by remember(reloadKey) { mutableStateOf<AppThemeSetting>(APP_THEME_SETTING.getValue()) }
  var reduceMotion by remember(reloadKey) { mutableStateOf(REDUCE_MOTION_SETTING.getValue()) }
  var animationSpeed by
    remember(reloadKey) { mutableStateOf(MOVE_ANIMATION_SPEED_SETTING.getValue()) }
  val reduceMotionLabel = stringResource(Res.string.settings_reduce_motion)

  Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    KineticSegmentedControl(
      options = AppThemeSetting.entries.toList(),
      selected = theme,
      onSelect = {
        theme = it
        APP_THEME_SETTING.setValue(it)
        onReload()
      },
      modifier = Modifier.fillMaxWidth().testTag(APP_THEME_SETTING.name),
      label = { it.displayName },
    )

    KineticToggleRow(
      label = reduceMotionLabel,
      checked = reduceMotion,
      onCheckedChange = {
        reduceMotion = it
        REDUCE_MOTION_SETTING.setValue(it)
      },
      testTag = REDUCE_MOTION_SETTING.name,
    )

    MoveAnimationSpeedPicker(
      selected = animationSpeed,
      onSelect = {
        animationSpeed = it
        MOVE_ANIMATION_SPEED_SETTING.setValue(it)
      },
    )
  }
}

/** Titled segmented control choosing how fast pieces slide on the board. */
@Composable
private fun MoveAnimationSpeedPicker(
  selected: MoveAnimationSpeed,
  onSelect: (MoveAnimationSpeed) -> Unit,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val labels =
    mapOf(
      MoveAnimationSpeed.NONE to stringResource(Res.string.settings_move_animation_none),
      MoveAnimationSpeed.FAST to stringResource(Res.string.settings_move_animation_fast),
      MoveAnimationSpeed.NORMAL to stringResource(Res.string.settings_move_animation_normal),
    )

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      text = stringResource(Res.string.settings_move_animation),
      style = typography.body.copy(color = palette.ink2),
    )
    KineticSegmentedControl(
      options = MoveAnimationSpeed.entries,
      selected = selected,
      onSelect = onSelect,
      modifier = Modifier.fillMaxWidth().testTag(MOVE_ANIMATION_SPEED_SETTING.name),
      label = { labels.getValue(it) },
      icon = { it.icon },
    )
  }
}

private val MoveAnimationSpeed.icon: ImageVector
  get() =
    when (this) {
      MoveAnimationSpeed.NONE -> FeatherIcons.SkipForward
      MoveAnimationSpeed.FAST -> FeatherIcons.FastForward
      MoveAnimationSpeed.NORMAL -> FeatherIcons.Play
    }
