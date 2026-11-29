package proj.memorchess.axl.ui.components.controls

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/**
 * Kinetic segmented control: equal-width segments in a rounded container, with the selected one
 * filled.
 *
 * Each segment shows a [label], plus an optional [subtext] caption that makes the row taller. A
 * label too wide for its segment wraps, and every segment grows together rather than clipping.
 *
 * When [enabled] is false the control dims and ignores clicks.
 *
 * @param T value type backing each segment — typically an enum or sealed subclass.
 * @param options the segments to render, in display order.
 * @param selected the currently selected value (must be present in [options] for a segment to
 *   highlight).
 * @param onSelect invoked with the chosen value when the user taps a segment.
 * @param modifier external modifier applied to the outer container.
 * @param label maps a value to its main display label.
 * @param subtext optional mapping from a value to a small uppercase caption shown beneath the
 *   label; pass `null` to omit the caption row entirely.
 * @param icon optional mapping from a value to an icon drawn left of the label in the label color;
 *   pass `null` for text-only segments.
 * @param enabled when false, clicks are disabled and the control is rendered at 0.5 alpha.
 */
@Composable
fun <T> KineticSegmentedControl(
  options: List<T>,
  selected: T,
  onSelect: (T) -> Unit,
  modifier: Modifier = Modifier,
  label: (T) -> String,
  subtext: ((T) -> String)? = null,
  icon: ((T) -> ImageVector)? = null,
  enabled: Boolean = true,
) {
  val palette = LocalKineticPalette.current
  val hasSubtext = subtext != null
  val rowHeight = if (hasSubtext) 44.dp else 36.dp
  val containerShape = RoundedCornerShape(14.dp)

  Row(
    modifier =
      modifier
        // Sizes to the tallest segment, so a wrapped label is not clipped.
        .height(IntrinsicSize.Min)
        .heightIn(min = rowHeight)
        .alpha(if (enabled) 1f else 0.5f)
        .clip(containerShape)
        .background(color = palette.bg2, shape = containerShape)
        .padding(4.dp),
    // No dividers: the gap alone separates segments, so the active pill's rounded corners never
    // meet a straight edge.
    horizontalArrangement = Arrangement.spacedBy(5.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    options.forEach { option ->
      KineticSegment(
        label = label(option),
        subtext = subtext?.invoke(option),
        icon = icon?.invoke(option),
        isActive = option == selected,
        enabled = enabled,
        onClick = { onSelect(option) },
      )
    }
  }
}

/**
 * One segment of a [KineticSegmentedControl]. Extracted so the active/idle styling branches don't
 * inflate the parent's cognitive complexity.
 *
 * @param label main display label.
 * @param subtext optional uppercase caption shown beneath the label.
 * @param icon optional icon drawn left of the label.
 * @param isActive whether this segment is the selected one.
 * @param enabled whether clicks are accepted.
 * @param onClick invoked when the segment is tapped.
 */
@Composable
private fun RowScope.KineticSegment(
  label: String,
  subtext: String?,
  icon: ImageVector?,
  isActive: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val indication = LocalIndication.current
  val background = if (isActive) palette.action else Color.Transparent
  val labelColor = if (isActive) palette.onAction else palette.ink3
  val subtextColor = if (isActive) palette.onAction.copy(alpha = 0.7f) else palette.ink4
  val labelWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold
  val interactionSource = remember { MutableInteractionSource() }
  // Its own shape, so a middle selection renders rounded too, not only an edge one.
  val segmentShape = RoundedCornerShape(11.dp)

  Box(
    modifier =
      Modifier.fillMaxHeight()
        .weight(1f)
        .clip(segmentShape)
        .background(color = background, shape = segmentShape)
        .clickable(
          interactionSource = interactionSource,
          indication = indication,
          enabled = enabled,
          role = Role.RadioButton,
          onClick = onClick,
        )
        .padding(horizontal = 8.dp, vertical = 9.dp),
    contentAlignment = Alignment.Center,
  ) {
    CompositionLocalProvider(
      LocalContentColor provides labelColor,
      LocalTextStyle provides
        typography.display.copy(fontSize = 12.sp, fontWeight = labelWeight, color = labelColor),
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        SegmentLabel(label = label, icon = icon)
        if (subtext != null) {
          Text(text = subtext.uppercase(), style = typography.labelSm.copy(color = subtextColor))
        }
      }
    }
  }
}

/** A segment's main label, preceded by [icon] when one is given. */
@Composable
private fun SegmentLabel(label: String, icon: ImageVector?) {
  if (icon == null) {
    Text(text = label)
    return
  }
  Row(
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // Decorative: the label right beside it already names the option.
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(14.dp))
    Text(text = label)
  }
}
