package proj.memorchess.axl.ui.components.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.datetime.TimeZone
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.description_board_next_move
import memorchess.composeapp.generated.resources.explore_continuation_due_in
import memorchess.composeapp.generated.resources.explore_continuation_due_today
import memorchess.composeapp.generated.resources.explore_continuation_new
import memorchess.composeapp.generated.resources.explore_no_continuations
import memorchess.composeapp.generated.resources.explore_notes_coming_soon
import memorchess.composeapp.generated.resources.explore_prune_marked
import memorchess.composeapp.generated.resources.explore_tab_continuations
import memorchess.composeapp.generated.resources.explore_tab_lichess
import memorchess.composeapp.generated.resources.explore_tab_notes
import memorchess.composeapp.generated.resources.repertoire_view_yours
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.data.explorer.ExplorerViewModel
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.interactions.Continuation
import proj.memorchess.axl.core.interactions.ContinuationReview
import proj.memorchess.axl.ui.components.controls.KineticSegmentedControl
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/** Tabs shown in the Explore side info panel. */
enum class ExploreInfoTab {
  CONTINUATIONS,
  LICHESS,
  NOTES,
}

/**
 * Info panel for the right rail or below the board. The parent's [modifier] sets its footprint.
 *
 * A [PositionStatsBar] sits above three tabs: continuations, the embedded [LichessExplorerPanel]
 * and a notes placeholder.
 *
 * @param continuations Stored moves at the current position, with their review state.
 * @param onPlayMove Invoked with the SAN when the user taps one of the continuation chips.
 * @param explorerViewModel View model driving the Lichess opening explorer tab.
 * @param onPlayLichessMove Invoked when the user taps a Lichess move.
 * @param isMine Returns whether a SAN continuation is already a classified move to remember in the
 *   viewer's own repertoire. Matching continuations are tagged YOURS. Null disables the tagging.
 * @param markedForPruning Whether the continuations belong to a branch selected for pruning, which
 *   paints them in the destructive pink.
 * @param showReview Whether chips show the recall bar and due label.
 * @param modifier Outer modifier (caller sets the panel size).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExploreSidebar(
  continuations: List<Continuation>,
  onPlayMove: (String) -> Unit,
  explorerViewModel: ExplorerViewModel,
  onPlayLichessMove: (String) -> Unit,
  isMine: ((String) -> Boolean)? = null,
  markedForPruning: Boolean = false,
  showReview: Boolean = true,
  modifier: Modifier = Modifier,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  var selected by remember { mutableStateOf(ExploreInfoTab.CONTINUATIONS) }
  val continuationsLabel = stringResource(Res.string.explore_tab_continuations)
  val lichessLabel = stringResource(Res.string.explore_tab_lichess)
  val notesLabel = stringResource(Res.string.explore_tab_notes)
  val panelShape = MaterialTheme.shapes.medium

  // Padding comes after the border, so no child can paint into the corners.
  Column(
    modifier =
      modifier
        .background(palette.panel, panelShape)
        .border(width = 1.5.dp, color = palette.line, shape = panelShape)
        .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    PositionStatsBar(viewModel = explorerViewModel)
    KineticSegmentedControl(
      options = ExploreInfoTab.entries.toList(),
      selected = selected,
      onSelect = { selected = it },
      modifier = Modifier.fillMaxWidth(),
      label = {
        when (it) {
          ExploreInfoTab.CONTINUATIONS -> continuationsLabel
          ExploreInfoTab.LICHESS -> lichessLabel
          ExploreInfoTab.NOTES -> notesLabel
        }
      },
    )

    when (selected) {
      ExploreInfoTab.CONTINUATIONS ->
        ContinuationsContent(
          continuations = continuations,
          onPlay = onPlayMove,
          isMine = isMine,
          markedForPruning = markedForPruning,
          showReview = showReview,
        )
      ExploreInfoTab.LICHESS ->
        LichessExplorerPanel(
          viewModel = explorerViewModel,
          onClickMove = onPlayLichessMove,
          modifier = Modifier.fillMaxWidth(),
        )
      ExploreInfoTab.NOTES ->
        Box(
          modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = stringResource(Res.string.explore_notes_coming_soon),
            style = typography.labelSm.copy(color = palette.ink3),
          )
        }
    }
  }
}

/** Flowing row of SAN pills for the Continuations tab. Pills turn pink when [markedForPruning]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContinuationsContent(
  continuations: List<Continuation>,
  onPlay: (String) -> Unit,
  isMine: ((String) -> Boolean)?,
  markedForPruning: Boolean,
  showReview: Boolean,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val chipShape = MaterialTheme.shapes.extraSmall
  val chipBackground = if (markedForPruning) palette.destructiveSoft else palette.panel2
  val chipBorder = if (markedForPruning) palette.destructive else palette.line
  val sanColor = if (markedForPruning) palette.destructiveText else palette.ink
  val prunedState = stringResource(Res.string.explore_prune_marked)
  val pruningSemantics =
    if (markedForPruning) Modifier.semantics { stateDescription = prunedState } else Modifier

  if (continuations.isEmpty()) {
    Box(
      modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = stringResource(Res.string.explore_no_continuations),
        style = typography.labelSm.copy(color = palette.ink3),
      )
    }
    return
  }

  FlowRow(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    continuations.forEach { continuation ->
      val san = continuation.move
      // Clip before clickable, or the ripple squares off the rounded corners. Keep clickable and
      // testTag adjacent so the click and the tag share one semantics node, which tests resolve.
      Box(
        modifier =
          Modifier.background(chipBackground, chipShape)
            .border(width = 1.5.dp, color = chipBorder, shape = chipShape)
            .then(pruningSemantics)
            .clip(chipShape)
            .clickable { onPlay(san) }
            .testTag(stringResource(Res.string.description_board_next_move, san))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          if (isMine?.invoke(san) == true) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(text = san, style = typography.mono.copy(color = sanColor))
              Text(
                text = stringResource(Res.string.repertoire_view_yours),
                style =
                  typography.labelSm.copy(
                    fontSize = 7.5.sp,
                    letterSpacing = 0.08.em,
                    color = palette.onProgress,
                  ),
                modifier =
                  Modifier.background(palette.progress, RoundedCornerShape(7.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
              )
            }
          } else {
            Text(text = san, style = typography.mono.copy(color = sanColor))
          }
          val review = continuation.review
          if (showReview && review != null) ContinuationReviewLine(review)
        }
      }
    }
  }
}

/** Recall bar with percentage and due label, or a NEW label for a never reviewed card. */
@Composable
private fun ContinuationReviewLine(review: ContinuationReview) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val labelStyle = typography.labelSm.copy(fontSize = 9.sp, color = palette.ink3)
  val recall = review.recall
  if (recall == null) {
    Text(text = stringResource(Res.string.explore_continuation_new), style = labelStyle)
    return
  }
  val days = review.daysUntilDue(DateUtil.today(), TimeZone.currentSystemDefault())
  val dueLabel =
    if (days == 0) stringResource(Res.string.explore_continuation_due_today)
    else stringResource(Res.string.explore_continuation_due_in, days)
  Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    val barShape = RoundedCornerShape(2.dp)
    Box(modifier = Modifier.width(56.dp).height(4.dp).clip(barShape).background(palette.line)) {
      Box(
        modifier =
          Modifier.fillMaxHeight()
            .fillMaxWidth(recall.value.toFloat())
            .background(palette.progress, barShape),
      )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(text = "${recall.toPercent()}%", style = labelStyle)
      Text(text = dueLabel, style = labelStyle)
    }
  }
}
