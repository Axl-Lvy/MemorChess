package proj.memorchess.axl.ui.components.repertoire

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import co.touchlab.kermit.Logger
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.readString
import kotlinx.coroutines.launch
import kotlinx.io.IOException
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.dialog_cancel
import memorchess.composeapp.generated.resources.library_create_choose_file
import memorchess.composeapp.generated.resources.library_create_dialog_title
import memorchess.composeapp.generated.resources.library_create_name_label
import memorchess.composeapp.generated.resources.library_create_pgn_label
import memorchess.composeapp.generated.resources.library_create_submit
import memorchess.composeapp.generated.resources.library_create_submit_moves
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.data.repertoire.PgnCheckState
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.ui.components.popup.KineticDialog
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/**
 * Create-repertoire dialog: a name, a side picker (`null` means mixed), and an optional PGN to seed
 * moves. The PGN is pasted or read from a file, then checked: [pgnState] shows what it holds and
 * whether it imports.
 *
 * Submit stays off while the name is blank, [working] is true, or the PGN is being checked or
 * failed its check. Failures of the create call come back through [errorMessage].
 *
 * @param onPgnChange Called with the PGN text and the side whenever either changes.
 *
 * Fields reset whenever [visible] turns true.
 */
@Composable
fun CreateRepertoireDialog(
  visible: Boolean,
  working: Boolean,
  errorMessage: String?,
  pgnState: PgnCheckState,
  onPgnChange: (text: String, color: RepertoireColor?) -> Unit,
  onSubmit: (name: String, color: RepertoireColor?, pgnText: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var color by remember { mutableStateOf<RepertoireColor?>(RepertoireColor.WHITE) }
  var pgnText by remember { mutableStateOf("") }
  LaunchedEffect(visible) {
    if (visible) {
      name = ""
      color = RepertoireColor.WHITE
      pgnText = ""
    }
  }
  // A reset to Empty leaves the old text behind: drop it so the raw PGN never reappears.
  LaunchedEffect(pgnState is PgnCheckState.Empty) {
    if (pgnState is PgnCheckState.Empty) pgnText = ""
  }
  val coroutineScope = rememberCoroutineScope()
  val pgnAllowsSubmit = pgnState is PgnCheckState.Empty || pgnState is PgnCheckState.Ready
  val submitLabel =
    if (pgnState is PgnCheckState.Ready && pgnState.preview.totalMoves > 0) {
      val moves = pgnState.preview.totalMoves
      pluralStringResource(Res.plurals.library_create_submit_moves, moves, moves)
    } else {
      stringResource(Res.string.library_create_submit)
    }

  KineticDialog(
    visible = visible,
    onDismissRequest = onDismiss,
    modifier = Modifier.testTag("createRepertoireDialog"),
    buttons = {
      TextButton(
        modifier = Modifier.testTag("createRepertoireDialogCancelButton"),
        onClick = onDismiss,
      ) {
        Text(stringResource(Res.string.dialog_cancel))
      }
      TextButton(
        modifier = Modifier.testTag("createRepertoireDialogSubmitButton"),
        enabled = !working && name.isNotBlank() && pgnAllowsSubmit,
        onClick = { onSubmit(name, color, pgnText) },
      ) {
        Text(submitLabel)
      }
    },
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text(
        text = stringResource(Res.string.library_create_dialog_title),
        style = LocalKineticTypography.current.display,
      )
      TextField(
        value = name,
        onValueChange = { name = it },
        label = { Text(stringResource(Res.string.library_create_name_label)) },
        isError = name.isBlank(),
        modifier = Modifier.fillMaxWidth().testTag("createRepertoireDialogNameField"),
      )
      RepertoireSideCards(
        selected = color,
        onSelect = {
          color = it
          onPgnChange(pgnText, it)
        },
        modifier = Modifier.testTag("createRepertoireDialogColorControl"),
      )
      if (pgnState is PgnCheckState.Empty && pgnText.isBlank()) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // A paste target: any text flips the dialog to the summary, so it never shows the raw
          // PGN.
          TextField(
            value = pgnText,
            onValueChange = {
              pgnText = it
              onPgnChange(it, color)
            },
            label = { Text(stringResource(Res.string.library_create_pgn_label)) },
            maxLines = 1,
            modifier = Modifier.weight(1f).testTag("createRepertoireDialogPgnField"),
          )
          TextButton(
            modifier = Modifier.testTag("createRepertoireDialogChooseFile"),
            onClick = {
              coroutineScope.launch {
                val file = FileKit.openFilePicker(type = FileKitType.File("pgn")) ?: return@launch
                pgnText =
                  try {
                    file.readString()
                  } catch (e: IOException) {
                    Logger.e("Could not read the PGN file", e)
                    return@launch
                  }
                onPgnChange(pgnText, color)
              }
            },
          ) {
            Text(stringResource(Res.string.library_create_choose_file))
          }
        }
      } else if (pgnState !is PgnCheckState.Empty) {
        PgnCheckSummary(
          state = pgnState,
          characters = pgnText.length,
          onReplace = {
            pgnText = ""
            onPgnChange("", color)
          },
        )
      }
      if (errorMessage != null) {
        Text(errorMessage)
      }
    }
  }
}
