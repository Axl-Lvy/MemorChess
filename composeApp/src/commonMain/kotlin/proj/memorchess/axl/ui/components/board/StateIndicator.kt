package proj.memorchess.axl.ui.components.board

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.AlertCircle
import compose.icons.feathericons.ArrowRightCircle
import compose.icons.feathericons.CheckCircle
import compose.icons.feathericons.HelpCircle
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.state_bad
import memorchess.composeapp.generated.resources.state_first
import memorchess.composeapp.generated.resources.state_partial
import memorchess.composeapp.generated.resources.state_partial_unknown
import memorchess.composeapp.generated.resources.state_saved
import memorchess.composeapp.generated.resources.state_saved_unknown
import memorchess.composeapp.generated.resources.state_unknown
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.graph.NodeState
import proj.memorchess.axl.ui.theme.LocalKineticPalette

/**
 * Shows the node [state] as an icon and label.
 *
 * @param state The state of the node.
 */
@Composable
fun StateIndicator(modifier: Modifier = Modifier, state: NodeState) {
  val palette = LocalKineticPalette.current
  val unknownColor = palette.ink3
  val (color, icon, label) =
    when (state) {
      NodeState.FIRST ->
        Triple(
          palette.progress,
          FeatherIcons.ArrowRightCircle,
          stringResource(Res.string.state_first),
        )
      NodeState.SAVED_TO_REMEMBER ->
        Triple(palette.progress, FeatherIcons.CheckCircle, stringResource(Res.string.state_saved))
      NodeState.SAVED_TO_COUNTER ->
        Triple(palette.progress, FeatherIcons.CheckCircle, stringResource(Res.string.state_partial))
      NodeState.SAVED_TO_REMEMBER_ARRIVAL_UNMARKED ->
        Triple(
          unknownColor,
          FeatherIcons.HelpCircle,
          stringResource(Res.string.state_saved_unknown),
        )
      NodeState.SAVED_TO_COUNTER_ARRIVAL_UNMARKED ->
        Triple(
          unknownColor,
          FeatherIcons.HelpCircle,
          stringResource(Res.string.state_partial_unknown),
        )
      NodeState.UNSAVED ->
        Triple(unknownColor, FeatherIcons.HelpCircle, stringResource(Res.string.state_unknown))
      NodeState.CONFLICT ->
        Triple(
          palette.destructive,
          FeatherIcons.AlertCircle,
          stringResource(Res.string.state_bad),
        )
    }
  BoardTopping(modifier = modifier, backGroundColor = color.copy(alpha = 0.15f)) {
    Icon(icon, contentDescription = label, tint = color)
    Text(
      text = label,
      color = color,
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.padding(start = 8.dp),
    )
  }
}
