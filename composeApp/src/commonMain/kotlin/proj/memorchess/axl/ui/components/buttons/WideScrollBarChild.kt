package proj.memorchess.axl.ui.components.buttons

import androidx.compose.runtime.Composable

/**
 * Item of a [wide scrollable row][WideScrollableRow].
 *
 * @property drawContent Draws the item's content; receives whether the item is selected.
 */
data class WideScrollBarChild(
  val testTag: String,
  val onClick: () -> Unit,
  val drawContent: @Composable (Boolean) -> Unit,
)
