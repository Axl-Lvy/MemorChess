package proj.memorchess.axl.ui.components.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.settings_about_development_build
import memorchess.composeapp.generated.resources.settings_about_version
import memorchess.composeapp.generated.resources.update_check_now
import memorchess.composeapp.generated.resources.update_to_version
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import proj.memorchess.axl.core.update.AppUpdateController
import proj.memorchess.axl.core.update.UpdateState
import proj.memorchess.axl.ui.components.buttons.KineticButton
import proj.memorchess.axl.ui.components.buttons.KineticButtonStyle
import proj.memorchess.axl.ui.components.update.UpdateProgressBar
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/** About section: the installed version and, on builds that update themselves, the update row. */
@Composable
fun AboutSection(controller: AppUpdateController = koinInject()) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val state by controller.state.collectAsState()
  val installed = controller.installedVersion

  Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(
      text =
        if (installed == null) stringResource(Res.string.settings_about_development_build)
        else stringResource(Res.string.settings_about_version, installed.toString()),
      style = typography.bodySm.copy(color = palette.ink),
      modifier = Modifier.testTag("installedVersion"),
    )
    if (installed != null) {
      when (val current = state) {
        is UpdateState.Available ->
          KineticButton(
            onClick = controller::download,
            style = KineticButtonStyle.Primary,
            modifier = Modifier.fillMaxWidth().testTag("updateNowButton"),
          ) {
            Text(stringResource(Res.string.update_to_version, current.release.version.toString()))
          }
        is UpdateState.Downloading -> UpdateProgressBar(current.progress)
        UpdateState.None -> Unit
      }
      KineticButton(
        onClick = controller::checkNow,
        enabled = state !is UpdateState.Downloading,
        modifier = Modifier.fillMaxWidth().testTag("checkForUpdatesButton"),
      ) {
        Text(stringResource(Res.string.update_check_now))
      }
    }
  }
}
