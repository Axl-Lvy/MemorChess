package proj.memorchess.axl.ui.components.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import proj.memorchess.axl.ui.theme.KineticMotion
import proj.memorchess.axl.ui.theme.LocalKineticPalette

/** Width of the bright accent seam between the two panels. */
private val SEAM_WIDTH = 2.dp

/**
 * Curtain wipe for a `NavHost` destination: the outgoing and incoming screens are both visible,
 * split by a moving accent seam. Only the clip boundary moves, and it is read inside
 * [drawWithContent], so the wipe runs in the draw phase.
 *
 * Apply inside a `composable<…> { }` block, where the receiver is the [AnimatedVisibilityScope].
 *
 * @param revealFromRight When `true` the incoming screen enters from the right edge, otherwise from
 *   the left.
 */
@Composable
fun AnimatedVisibilityScope.wipeReveal(revealFromRight: Boolean): Modifier {
  val seamColor = LocalKineticPalette.current.actionGlow
  val entering = transition.targetState == EnterExitState.Visible
  val progress =
    transition.animateFloat(transitionSpec = { KineticMotion.sweepTween() }, label = "wipe") {
      if (it == EnterExitState.Visible) 1f else 0f
    }
  return Modifier.drawWithContent {
    val raw = progress.value
    // Normalize so both panels share one 0 -> 1 wipe progress.
    val p = if (entering) raw else 1f - raw
    val w = size.width
    // Seam x. Reveal-from-right means the seam starts at the right edge and travels left.
    val x = if (revealFromRight) (1f - p) * w else p * w
    // The new (entering) screen occupies the already-revealed side; the old one the remainder.
    val newOnLeft = !revealFromRight
    val left: Float
    val right: Float
    if (entering == newOnLeft) {
      left = 0f
      right = x
    } else {
      left = x
      right = w
    }
    clipRect(left = left, top = 0f, right = right, bottom = size.height) {
      this@drawWithContent.drawContent()
    }
    // Only the incoming panel draws the seam, unclipped and on top, so it is drawn exactly once.
    if (entering && raw > 0f && raw < 1f) {
      val lineWidth = SEAM_WIDTH.toPx()
      drawRect(
        color = seamColor,
        topLeft = Offset(x - lineWidth / 2f, 0f),
        size = Size(lineWidth, size.height),
      )
    }
  }
}
