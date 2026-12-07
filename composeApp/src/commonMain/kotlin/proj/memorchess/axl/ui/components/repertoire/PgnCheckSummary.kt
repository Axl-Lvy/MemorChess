package proj.memorchess.axl.ui.components.repertoire

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.library_create_error_illegal_move
import memorchess.composeapp.generated.resources.library_create_first_line
import memorchess.composeapp.generated.resources.library_create_pgn_cannot_import
import memorchess.composeapp.generated.resources.library_create_pgn_characters
import memorchess.composeapp.generated.resources.library_create_pgn_checking
import memorchess.composeapp.generated.resources.library_create_pgn_nothing_created
import memorchess.composeapp.generated.resources.library_create_pgn_read
import memorchess.composeapp.generated.resources.library_create_replace
import memorchess.composeapp.generated.resources.library_create_stat_games
import memorchess.composeapp.generated.resources.library_create_stat_known
import memorchess.composeapp.generated.resources.library_create_stat_moves
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.data.repertoire.PgnCheckState
import proj.memorchess.axl.core.pgn.formatMoveText
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

private val BOX_SHAPE = RoundedCornerShape(14.dp)

/** Longest first line the summary shows, in characters. */
private const val FIRST_LINE_MAX_LENGTH = 60

/**
 * What the pasted PGN holds: a status chip, then counters and the first line when it imports, or
 * the error with the offending line when it does not. Draws nothing for [PgnCheckState.Empty].
 *
 * @param characters Length of the pasted text.
 * @param onReplace Called when the user wants to discard the pasted text.
 */
@Composable
internal fun PgnCheckSummary(
  state: PgnCheckState,
  characters: Int,
  onReplace: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (state is PgnCheckState.Empty) return
  Column(
    modifier = modifier.fillMaxWidth().testTag("createRepertoireDialogSummary"),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    StatusChip(state, characters, onReplace)
    when (state) {
      is PgnCheckState.Ready -> {
        Counters(state)
        FirstLine(state.firstLine)
      }
      is PgnCheckState.IllegalMove -> {
        ErrorText(
          stringResource(
            Res.string.library_create_error_illegal_move,
            state.game,
            (state.ply + 1) / 2,
            state.san,
          ),
        )
        MarkedLine(state)
      }
      is PgnCheckState.Unreadable -> ErrorText(state.message)
      PgnCheckState.Checking,
      PgnCheckState.Empty -> Unit
    }
  }
}

@Composable
private fun StatusChip(state: PgnCheckState, characters: Int, onReplace: () -> Unit) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val failed = state is PgnCheckState.Unreadable || state is PgnCheckState.IllegalMove
  val accent = if (failed) palette.destructive else palette.progress
  val title =
    when {
      failed -> stringResource(Res.string.library_create_pgn_cannot_import)
      state is PgnCheckState.Checking -> stringResource(Res.string.library_create_pgn_checking)
      else -> stringResource(Res.string.library_create_pgn_read)
    }
  val subtitle =
    if (failed) stringResource(Res.string.library_create_pgn_nothing_created)
    else stringResource(Res.string.library_create_pgn_characters, characters)
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .background(
          if (failed) palette.destructiveSoft else palette.progressSoft,
          BOX_SHAPE,
        )
        .border(2.dp, accent, BOX_SHAPE)
        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(text = title, style = typography.label, color = palette.ink)
      Text(text = subtitle, style = typography.bodySm, color = palette.ink3)
    }
    TextButton(onClick = onReplace, modifier = Modifier.testTag("createRepertoireDialogReplace")) {
      Text(stringResource(Res.string.library_create_replace))
    }
  }
}

@Composable
private fun Counters(state: PgnCheckState.Ready) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Counter(state.games, stringResource(Res.string.library_create_stat_games), "StatGames")
    Counter(
      state.preview.totalMoves,
      stringResource(Res.string.library_create_stat_moves),
      "StatMoves",
    )
    Counter(
      state.preview.movesInCommon,
      stringResource(Res.string.library_create_stat_known),
      "StatKnown",
    )
  }
}

@Composable
private fun RowScope.Counter(value: Int, label: String, tagSuffix: String) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  Column(
    modifier =
      Modifier.weight(1f)
        .background(palette.panel2, BOX_SHAPE)
        .padding(vertical = 8.dp, horizontal = 4.dp)
        .semantics(mergeDescendants = true) {}
        .testTag("createRepertoireDialog$tagSuffix"),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(text = value.toString(), style = typography.display, color = palette.ink)
    Text(text = label, style = typography.labelSm, color = palette.ink3)
  }
}

@Composable
private fun FirstLine(sans: List<String>) {
  if (sans.isEmpty()) return
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  Text(
    text = stringResource(Res.string.library_create_first_line),
    style = typography.labelSm,
    color = palette.ink3,
  )
  Text(
    text = formatMoveText(sans, FIRST_LINE_MAX_LENGTH),
    style = typography.mono,
    color = palette.ink,
    modifier =
      Modifier.fillMaxWidth()
        .background(palette.panel3, BOX_SHAPE)
        .padding(10.dp)
        .testTag("createRepertoireDialogFirstLine"),
  )
}

@Composable
private fun ErrorText(message: String) {
  Text(
    text = message,
    style = LocalKineticTypography.current.body,
    color = LocalKineticPalette.current.destructiveText,
    modifier = Modifier.testTag("createRepertoireDialogError"),
  )
}

@Composable
private fun MarkedLine(state: PgnCheckState.IllegalMove) {
  val palette = LocalKineticPalette.current
  val text = formatMoveText(state.line)
  Text(
    text =
      buildAnnotatedString {
        append(text)
        addStyle(
          SpanStyle(background = palette.destructive, color = palette.onDestructive),
          start = text.length - state.san.length,
          end = text.length,
        )
      },
    style = LocalKineticTypography.current.mono,
    color = palette.ink,
    modifier =
      Modifier.fillMaxWidth()
        .background(palette.panel3, BOX_SHAPE)
        .padding(10.dp)
        .testTag("createRepertoireDialogMarkedLine"),
  )
}
