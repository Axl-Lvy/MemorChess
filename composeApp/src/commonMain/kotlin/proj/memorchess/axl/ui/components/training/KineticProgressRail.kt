package proj.memorchess.axl.ui.components.training

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import proj.memorchess.axl.ui.theme.LocalKineticPalette

/** Height of the rail. */
private val RAIL_HEIGHT = 10.dp

/** Corner radius of the track and the fill. */
private val RAIL_CORNER_RADIUS = 6.dp

/**
 * Kinetic horizontal progress rail.
 *
 * Horizontal progress rail: a track, a fill up to [progress], and a marker dot with a soft glow.
 *
 * Non-finite [progress] values fall back to `0f`. The value is exposed to accessibility as a
 * progress range.
 *
 * The marker glow overflows the rail's bounds, so the rounding is drawn with `drawRoundRect` rather
 * than a `clip`, which would cut the glow off. The fill radius is clamped to half its width so a
 * sliver-thin fill stays well formed.
 *
 * @param progress Training completion in `[0f, 1f]`. Values outside this range are clamped; `NaN`
 *   and infinities are treated as `0f`.
 * @param modifier Modifier applied to the outer 10.dp tall, full-width container.
 */
@Composable
fun KineticProgressRail(progress: Float, modifier: Modifier = Modifier) {
  val palette = LocalKineticPalette.current
  val safeProgress = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f

  val progressColor = palette.progress
  val progressGlow = palette.progressGlow
  val panel3 = palette.panel3

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(RAIL_HEIGHT)
        .semantics {
          progressBarRangeInfo = ProgressBarRangeInfo(current = safeProgress, range = 0f..1f)
        }
        .drawBehind {
          val railWidth = size.width
          val railHeight = size.height
          val markerX = railWidth * safeProgress
          val radiusPx = RAIL_CORNER_RADIUS.toPx()
          val trackRadius = minOf(radiusPx, railWidth / 2f, railHeight / 2f)

          drawRoundRect(
            color = panel3,
            topLeft = Offset.Zero,
            size = Size(railWidth, railHeight),
            cornerRadius = CornerRadius(trackRadius),
          )

          // Skipped when empty: a zero-width rect leaves a one-pixel sliver on some backends.
          if (safeProgress > 0f) {
            val fillWidth = railWidth * safeProgress
            val fillRadius = minOf(radiusPx, fillWidth / 2f, railHeight / 2f)
            drawRoundRect(
              color = progressColor,
              topLeft = Offset.Zero,
              size = Size(fillWidth, railHeight),
              cornerRadius = CornerRadius(fillRadius),
            )
          }

          // Always drawn, so the rail shows a head even at zero.
          val centerY = railHeight / 2f
          val glowRadiusPx = 6.dp.toPx()
          val markerRadiusPx = 4.dp.toPx()

          drawCircle(
            color = progressGlow.copy(alpha = 0.45f),
            radius = glowRadiusPx,
            center = Offset(markerX, centerY),
          )
          drawCircle(
            color = progressColor,
            radius = markerRadiusPx,
            center = Offset(markerX, centerY),
          )
        },
  )
}
