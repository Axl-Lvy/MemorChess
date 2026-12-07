package proj.memorchess.axl.ui.components.repertoire

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.library_color_black
import memorchess.composeapp.generated.resources.library_color_white
import memorchess.composeapp.generated.resources.library_create_color_mixed
import memorchess.composeapp.generated.resources.piece_king_b
import memorchess.composeapp.generated.resources.piece_king_w
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

private val CARD_SHAPE = RoundedCornerShape(14.dp)

/** White, black or mixed (`null`) side picker drawn as three cards with king icons. */
@Composable
internal fun RepertoireSideCards(
  selected: RepertoireColor?,
  onSelect: (RepertoireColor?) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.selectableGroup(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    SideCard(
      label = stringResource(Res.string.library_color_white),
      icons = listOf(Res.drawable.piece_king_w),
      selected = selected == RepertoireColor.WHITE,
      onClick = { onSelect(RepertoireColor.WHITE) },
      tag = "createRepertoireSideWhite",
    )
    SideCard(
      label = stringResource(Res.string.library_color_black),
      icons = listOf(Res.drawable.piece_king_b),
      selected = selected == RepertoireColor.BLACK,
      onClick = { onSelect(RepertoireColor.BLACK) },
      tag = "createRepertoireSideBlack",
    )
    SideCard(
      label = stringResource(Res.string.library_create_color_mixed),
      icons = listOf(Res.drawable.piece_king_w, Res.drawable.piece_king_b),
      selected = selected == null,
      onClick = { onSelect(null) },
      tag = "createRepertoireSideMixed",
    )
  }
}

@Composable
private fun RowScope.SideCard(
  label: String,
  icons: List<DrawableResource>,
  selected: Boolean,
  onClick: () -> Unit,
  tag: String,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  Column(
    modifier =
      Modifier.weight(1f)
        .clip(CARD_SHAPE)
        .background(if (selected) palette.panel3 else Color.Transparent)
        .border(2.dp, if (selected) palette.action else palette.line, CARD_SHAPE)
        .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        .testTag(tag)
        .padding(vertical = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row {
      for (icon in icons) {
        Image(painter = painterResource(icon), contentDescription = null, Modifier.size(28.dp))
      }
    }
    Text(text = label, style = typography.label, color = palette.ink)
  }
}
