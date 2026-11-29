package proj.memorchess.axl.ui.components.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.ArrowLeft
import compose.icons.feathericons.ArrowRight
import compose.icons.feathericons.BarChart2
import compose.icons.feathericons.Repeat
import compose.icons.feathericons.Rewind
import compose.icons.feathericons.Save
import compose.icons.feathericons.Trash
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.description_board_back
import memorchess.composeapp.generated.resources.description_board_delete
import memorchess.composeapp.generated.resources.description_board_save
import memorchess.composeapp.generated.resources.description_forward
import memorchess.composeapp.generated.resources.description_reset
import memorchess.composeapp.generated.resources.description_reverse
import memorchess.composeapp.generated.resources.description_toggle_eval_bar
import memorchess.composeapp.generated.resources.explore_black
import memorchess.composeapp.generated.resources.explore_save
import memorchess.composeapp.generated.resources.explore_white
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.ui.components.buttons.KineticButton
import proj.memorchess.axl.ui.components.buttons.KineticButtonLabel
import proj.memorchess.axl.ui.components.buttons.KineticButtonStyle
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/**
 * Callbacks for the [ExploreCtrlBar] buttons.
 *
 * @property onReset Invoked when the reset button is tapped.
 * @property onReverse Invoked when the reverse (flip board) button is tapped.
 * @property onBack Invoked when the back arrow is tapped.
 * @property onForward Invoked when the forward arrow is tapped.
 * @property onToggleEval Invoked when the eval-bar toggle is tapped.
 * @property onSave Invoked when the save button is tapped (Primary style).
 * @property onDelete Invoked when the delete button is tapped (Danger style).
 */
data class ExploreCtrlBarActions(
  val onReset: () -> Unit,
  val onReverse: () -> Unit,
  val onBack: () -> Unit,
  val onForward: () -> Unit,
  val onToggleEval: () -> Unit,
  val onSave: () -> Unit,
  val onDelete: () -> Unit,
)

/**
 * Narrowest bar width that fits a labelled Save beside the other controls in both English and
 * French. Narrower bars show Save icon-only: a Row this tight shrinks later non-weighted children,
 * so a labelled Save that does not fit would make Delete disappear.
 */
private val SAVE_LABEL_MIN_WIDTH = 500.dp

/**
 * Compact control bar with icon-only [KineticButton]s. Save is labelled once the bar is at least
 * [SAVE_LABEL_MIN_WIDTH] wide. The turn indicator sits mid-row as a pill showing whose move it is.
 *
 * @param actions Callbacks for each button.
 * @param evalEnabled `true` if the eval bar is currently enabled (drives Primary vs Default style).
 * @param sideToMove The side to move, used for the central player-turn pill.
 * @param modifier External modifier applied to the bar.
 * @param showSaveDelete `true` to render the save and delete buttons; `false` hides them for read
 *   only contexts such as the repertoire viewer.
 */
@Composable
fun ExploreCtrlBar(
  actions: ExploreCtrlBarActions,
  evalEnabled: Boolean,
  sideToMove: Player,
  modifier: Modifier = Modifier,
  showSaveDelete: Boolean = true,
) {
  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    ExploreCtrlBarRow(
      actions = actions,
      evalEnabled = evalEnabled,
      sideToMove = sideToMove,
      showSaveDelete = showSaveDelete,
      showSaveLabel = maxWidth >= SAVE_LABEL_MIN_WIDTH,
    )
  }
}

/** The bar's actual content row, split out so [ExploreCtrlBar] can measure width above it. */
@Composable
private fun ExploreCtrlBarRow(
  actions: ExploreCtrlBarActions,
  evalEnabled: Boolean,
  sideToMove: Player,
  showSaveDelete: Boolean,
  showSaveLabel: Boolean,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val pillShape = MaterialTheme.shapes.extraSmall

  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    KineticButton(onClick = actions.onReset, iconOnly = true) {
      Icon(FeatherIcons.Rewind, contentDescription = stringResource(Res.string.description_reset))
    }
    KineticButton(onClick = actions.onReverse, iconOnly = true) {
      Icon(FeatherIcons.Repeat, contentDescription = stringResource(Res.string.description_reverse))
    }
    KineticButton(onClick = actions.onBack, iconOnly = true) {
      Icon(
        FeatherIcons.ArrowLeft,
        contentDescription = stringResource(Res.string.description_board_back),
      )
    }
    KineticButton(onClick = actions.onForward, iconOnly = true) {
      Icon(
        FeatherIcons.ArrowRight,
        contentDescription = stringResource(Res.string.description_forward),
      )
    }

    // No clip needed: the text is inset by the padding.
    Box(
      modifier =
        Modifier.background(palette.panel2, pillShape)
          .border(width = 1.5.dp, color = palette.line, shape = pillShape)
          .padding(horizontal = 10.dp, vertical = 8.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text =
          if (sideToMove == Player.WHITE) stringResource(Res.string.explore_white)
          else stringResource(Res.string.explore_black),
        style = typography.labelSm.copy(color = palette.ink2),
      )
    }

    KineticButton(
      onClick = actions.onToggleEval,
      iconOnly = true,
      style = if (evalEnabled) KineticButtonStyle.Primary else KineticButtonStyle.Default,
    ) {
      Icon(
        FeatherIcons.BarChart2,
        contentDescription = stringResource(Res.string.description_toggle_eval_bar),
      )
    }

    Box(modifier = Modifier.weight(1f).fillMaxWidth())

    if (showSaveDelete) {
      KineticButton(
        onClick = actions.onSave,
        style = KineticButtonStyle.Primary,
        iconOnly = !showSaveLabel,
      ) {
        Icon(
          FeatherIcons.Save,
          contentDescription = stringResource(Res.string.description_board_save),
        )
        if (showSaveLabel) {
          KineticButtonLabel(stringResource(Res.string.explore_save))
        }
      }
      KineticButton(
        onClick = actions.onDelete,
        style = KineticButtonStyle.Danger,
        iconOnly = true,
      ) {
        Icon(
          FeatherIcons.Trash,
          contentDescription = stringResource(Res.string.description_board_delete),
        )
      }
    }
  }
}
