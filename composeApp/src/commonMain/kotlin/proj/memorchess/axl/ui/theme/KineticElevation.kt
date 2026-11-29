package proj.memorchess.axl.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val LIGHT_SHADOW_ALPHA = 0.08f

private const val LIGHT_SHADOW_ALPHA_BIG = 0.06f

/**
 * Flat hard-offset shadow block behind the content, with an optional 1.dp outline. [big] uses the
 * larger offset, for board shells and modals.
 *
 * @param shape Outline of the shadow block and of the border.
 * @param drawBorder False when the caller draws its own border, so this one does not cover it.
 */
@Composable
fun Modifier.kineticShadow(
  big: Boolean = false,
  shape: Shape = RectangleShape,
  drawBorder: Boolean = true,
): Modifier = composed {
  val palette = LocalKineticPalette.current
  val offset: Dp = if (big) 12.dp else 5.dp
  val shadowColor: Color =
    if (palette.isLight) {
      palette.ink.copy(alpha = if (big) LIGHT_SHADOW_ALPHA_BIG else LIGHT_SHADOW_ALPHA)
    } else {
      palette.bg2
    }
  this.drawBehind {
      val o = offset.toPx()
      translate(left = o, top = o) {
        drawOutline(shape.createOutline(size, layoutDirection, this), color = shadowColor)
      }
    }
    .then(
      if (drawBorder) Modifier.border(width = 1.dp, color = palette.line, shape = shape)
      else Modifier,
    )
}

/**
 * Opaque edge color for [kineticPressableElevation]: the bright line token, one neutral edge for
 * every pressable. No palette token is darker than every fill in both themes, so per-fill edges are
 * not possible yet. In light it is lighter than the button faces, so it reads as a highlight.
 */
internal fun kineticPressableEdgeColor(palette: KineticPalette): Color = palette.lineBright

/**
 * Chunky pressable elevation for a button clipped to [shape]: a 4.dp hard edge at rest, which
 * translates down 3.dp and collapses to 1.dp while [pressed]. Not animated.
 *
 * Chain pointer input such as `clickable` before this modifier and `background(...)` after it. A
 * `clickable` placed after it moves with the button while the pointer stays put, which cancels
 * presses near the top edge.
 *
 * [outline] is drawn here so exactly one stroke lands on the face. Pass `null` for no outline.
 */
@Composable
internal fun Modifier.kineticPressableElevation(
  pressed: Boolean,
  shape: Shape,
  outline: BorderStroke?,
): Modifier = composed {
  val palette = LocalKineticPalette.current
  val restOffset: Dp = 4.dp
  val pressedOffset: Dp = 1.dp
  val edgeOffset: Dp = if (pressed) pressedOffset else restOffset
  val shadowColor: Color = kineticPressableEdgeColor(palette)
  this.offset(y = if (pressed) 3.dp else 0.dp)
    .drawBehind {
      translate(top = edgeOffset.toPx()) {
        drawOutline(shape.createOutline(size, layoutDirection, this), color = shadowColor)
      }
    }
    .then(if (outline == null) Modifier else Modifier.border(outline, shape))
}
