package proj.memorchess.axl.ui.components.board

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Full-width strip above the board column, tinted to show the current position's state.
 *
 * @param backGroundColor Fill of the strip, a state-derived tint supplied by the caller.
 * @param content Row content centred inside the strip, typically an icon and a label.
 */
@Composable
fun BoardTopping(
  backGroundColor: Color,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit = {},
) {
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(42.dp)
        .clip(MaterialTheme.shapes.extraSmall)
        .background(backGroundColor)
        .padding(vertical = 8.dp),
    contentAlignment = Alignment.Center,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) { content() }
  }
}
