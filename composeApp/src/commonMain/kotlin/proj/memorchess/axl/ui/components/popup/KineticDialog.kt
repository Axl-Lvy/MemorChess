package proj.memorchess.axl.ui.components.popup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import proj.memorchess.axl.ui.theme.KineticMotion
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.kineticShadow

/** Space on the shadow side, so the offset shadow is not clipped by the dialog window. */
private val SHADOW_ROOM = 14.dp

/**
 * Kinetic "power-on" dialog: a hard-edged panel with an offset shadow and an accent strip on top,
 * animated in and out.
 *
 * The [Dialog] stays mounted through the exit, so the panel can animate out before the window is
 * torn down. Once the exit settles the dialog is fully absent, which the settings tests rely on.
 *
 * @param visible Whether the dialog should be shown.
 * @param onDismissRequest Invoked when the user dismisses via scrim tap or system back.
 * @param modifier Modifier applied to the dialog panel (e.g. a `testTag`).
 * @param buttons Trailing action buttons, laid out end-aligned beneath [content].
 * @param content The dialog body (typically a title/message).
 */
@Composable
fun KineticDialog(
  visible: Boolean,
  onDismissRequest: () -> Unit,
  modifier: Modifier = Modifier,
  buttons: @Composable RowScope.() -> Unit = {},
  content: @Composable () -> Unit,
) {
  val transitionState = remember { MutableTransitionState(false) }
  transitionState.targetState = visible

  // Keep the window alive while visible OR while the exit animation is still running.
  if (transitionState.currentState || transitionState.targetState) {
    val palette = LocalKineticPalette.current
    Dialog(
      onDismissRequest = onDismissRequest,
      properties = DialogProperties(usePlatformDefaultWidth = true),
    ) {
      AnimatedVisibility(
        visibleState = transitionState,
        enter = KineticMotion.hudEnter(),
        exit = KineticMotion.hudExit(),
      ) {
        // Room for the offset shadow, inside the animated subtree so it scales with the panel.
        Box(modifier = Modifier.padding(end = SHADOW_ROOM, bottom = SHADOW_ROOM)) {
          Column(
            // kineticShadow must precede background, or the shadow paints over the panel.
            modifier = modifier.fillMaxWidth().kineticShadow(big = true).background(palette.panel),
          ) {
            // Accent strip flush to the top edge.
            Box(Modifier.fillMaxWidth().height(2.dp).background(palette.actionGlow))
            Column(modifier = Modifier.padding(20.dp)) {
              // The body scrolls so the buttons below stay on screen whatever its height.
              Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
              ) {
                content()
              }
              Spacer(modifier = Modifier.height(16.dp))
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                content = buttons,
              )
            }
          }
        }
      }
    }
  }
}
