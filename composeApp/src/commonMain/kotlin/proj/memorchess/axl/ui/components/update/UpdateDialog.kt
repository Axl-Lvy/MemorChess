package proj.memorchess.axl.ui.components.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.rememberMarkdownState
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.update_download
import memorchess.composeapp.generated.resources.update_downloading
import memorchess.composeapp.generated.resources.update_later
import memorchess.composeapp.generated.resources.update_to_version
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import proj.memorchess.axl.core.update.AppUpdateController
import proj.memorchess.axl.core.update.AvailableRelease
import proj.memorchess.axl.core.update.UpdateState
import proj.memorchess.axl.ui.components.popup.KineticDialog
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

private const val NOTES_MAX_SCREEN_FRACTION = 0.6f

/** Cap of the release notes when the window size is not known yet; the dialog body scrolls. */
private val NOTES_FALLBACK_MAX_HEIGHT = 400.dp

/** Offers a newer release with its notes, then shows the download progress. */
@Composable
fun UpdateDialog(controller: AppUpdateController = koinInject()) {
  val state by controller.state.collectAsState()
  val current = state
  val release =
    when (current) {
      is UpdateState.Available -> current.release.takeIf { current.showDialog }
      is UpdateState.Downloading -> current.release
      UpdateState.None -> null
    }
  // Keeps the content in place while the dialog animates out.
  var lastRelease by remember { mutableStateOf<AvailableRelease?>(null) }
  if (release != null) lastRelease = release
  val shown = lastRelease ?: return

  KineticDialog(
    visible = release != null,
    onDismissRequest = { if (current is UpdateState.Available) controller.later() },
    modifier = Modifier.testTag("updateDialog"),
    buttons = {
      if (current !is UpdateState.Downloading) {
        TextButton(onClick = controller::later, modifier = Modifier.testTag("updateLaterButton")) {
          Text(stringResource(Res.string.update_later))
        }
        TextButton(
          onClick = controller::download,
          modifier = Modifier.testTag("updateDownloadButton"),
        ) {
          Text(stringResource(Res.string.update_download))
        }
      }
    },
  ) {
    UpdateDialogContent(shown, (current as? UpdateState.Downloading)?.progress)
  }
}

@Composable
private fun UpdateDialogContent(release: AvailableRelease, progress: Float?) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val windowHeight =
    with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
  val notesMaxHeight =
    if (windowHeight > 0.dp) windowHeight * NOTES_MAX_SCREEN_FRACTION else NOTES_FALLBACK_MAX_HEIGHT
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(
      text = stringResource(Res.string.update_to_version, release.version.toString()),
      style = typography.display.copy(color = palette.ink),
    )
    if (release.notes.isNotBlank()) {
      ReleaseNotes(
        notes = release.notes,
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = notesMaxHeight)
            .verticalScroll(rememberScrollState())
            .testTag("updateNotes"),
      )
    }
    if (progress != null) {
      Text(
        text = stringResource(Res.string.update_downloading),
        style = typography.bodySm.copy(color = palette.ink),
      )
      UpdateProgressBar(progress)
    }
  }
}

@Composable
private fun ReleaseNotes(notes: String, modifier: Modifier) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val text = typography.bodySm.copy(color = palette.ink3)
  val majorHeading = typography.displaySm.copy(color = palette.ink2)
  val minorHeading = typography.label.copy(color = palette.ink2)
  Markdown(
    // Parsed during composition: the notes are short, and the dialog then animates in with them.
    markdownState = rememberMarkdownState(notes, immediate = true),
    colors = markdownColor(text = palette.ink3),
    typography =
      markdownTypography(
        h1 = majorHeading,
        h2 = majorHeading,
        h3 = minorHeading,
        h4 = minorHeading,
        h5 = minorHeading,
        h6 = minorHeading,
        text = text,
        paragraph = text,
        ordered = text,
        bullet = text,
        list = text,
        textLink =
          TextLinkStyles(
            SpanStyle(color = palette.action, textDecoration = TextDecoration.Underline),
          ),
      ),
    modifier = modifier,
  )
}

/** The download progress: indeterminate while [progress] is 0, determinate after. */
@Composable
internal fun UpdateProgressBar(progress: Float) {
  val modifier = Modifier.fillMaxWidth().testTag("updateProgress")
  if (progress <= 0f) LinearProgressIndicator(modifier = modifier)
  else LinearProgressIndicator(progress = { progress }, modifier = modifier)
}
