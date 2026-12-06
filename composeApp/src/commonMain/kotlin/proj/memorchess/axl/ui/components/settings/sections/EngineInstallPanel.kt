package proj.memorchess.axl.ui.components.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import co.touchlab.kermit.Logger
import fr.axl_lvy.stockfish_multiplatform.EngineDownload
import fr.axl_lvy.stockfish_multiplatform.StockfishInstall
import fr.axl_lvy.stockfish_multiplatform.StockfishVariant
import fr.axl_lvy.stockfish_multiplatform.installStockfish
import fr.axl_lvy.stockfish_multiplatform.installedStockfish
import fr.axl_lvy.stockfish_multiplatform.stockfishDownload
import fr.axl_lvy.stockfish_multiplatform.stockfishDownloadSize
import fr.axl_lvy.stockfish_multiplatform.stockfishSizeOnDisk
import fr.axl_lvy.stockfish_multiplatform.uninstallStockfish
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.engine_delete
import memorchess.composeapp.generated.resources.engine_download_failed
import memorchess.composeapp.generated.resources.engine_install_full
import memorchess.composeapp.generated.resources.engine_install_lite
import memorchess.composeapp.generated.resources.engine_retry
import memorchess.composeapp.generated.resources.engine_size_mb
import memorchess.composeapp.generated.resources.engine_status_built_in
import memorchess.composeapp.generated.resources.engine_status_full
import memorchess.composeapp.generated.resources.engine_status_lite
import memorchess.composeapp.generated.resources.engine_status_none
import memorchess.composeapp.generated.resources.engine_switch_full
import memorchess.composeapp.generated.resources.engine_switch_lite
import memorchess.composeapp.generated.resources.engine_with_size
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import proj.memorchess.axl.ENGINE_INSTALL_SCOPE
import proj.memorchess.axl.core.engine.evaluation.Megabytes
import proj.memorchess.axl.core.engine.evaluation.engineDownloadLabel
import proj.memorchess.axl.ui.components.buttons.KineticButton
import proj.memorchess.axl.ui.components.buttons.KineticButtonLabel
import proj.memorchess.axl.ui.components.buttons.KineticButtonStyle
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

private const val TAG = "EngineInstall"

/**
 * Installs, switches and deletes the engine with the library's install API. The install runs on the
 * application scope, so it goes on when the user leaves Settings.
 */
@Composable
fun EngineInstallSection(scope: CoroutineScope = koinInject(named(ENGINE_INSTALL_SCOPE))) {
  val install by installedStockfish.collectAsState()
  val download by stockfishDownload.collectAsState()
  val sizeOnDisk = remember(install, download) { Megabytes.of(stockfishSizeOnDisk()) }
  EngineInstallPanel(
    install = install,
    download = download,
    downloadSize = { Megabytes.of(stockfishDownloadSize(it)) },
    sizeOnDisk = sizeOnDisk,
    onInstall = { variant ->
      scope.launch {
        try {
          installStockfish(variant)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          // The library reports the failure through stockfishDownload, which the panel shows.
          Logger.w(tag = TAG, throwable = e) { "Engine install failed" }
        }
      }
    },
    onUninstall = { scope.launch { uninstallStockfish() } },
  )
}

/**
 * Shows the installed engine and the actions available from [install]: download, switch, delete.
 * During a [download] the actions are disabled; after a failed one, Retry repeats the last request.
 */
@Composable
fun EngineInstallPanel(
  install: StockfishInstall,
  download: EngineDownload,
  downloadSize: (StockfishVariant) -> Megabytes,
  sizeOnDisk: Megabytes,
  onInstall: (StockfishVariant) -> Unit,
  onUninstall: () -> Unit,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  var lastRequested by remember { mutableStateOf<StockfishVariant?>(null) }
  val request: (StockfishVariant) -> Unit = {
    lastRequested = it
    onInstall(it)
  }
  val idle = download !is EngineDownload.InProgress

  Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(
      text = statusText(install, sizeOnDisk),
      style = typography.body.copy(color = palette.ink),
      modifier = Modifier.testTag("engineStatus"),
    )
    if (download is EngineDownload.InProgress) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        LinearProgressIndicator(
          progress = { download.fraction },
          color = palette.progress,
          trackColor = palette.panel3,
          modifier = Modifier.weight(1f).testTag("engineProgress"),
        )
        Text(
          text = engineDownloadLabel(download).orEmpty(),
          style = typography.labelSm.copy(color = palette.ink2),
        )
      }
    }
    if (download is EngineDownload.Failed && install !is StockfishInstall.BuiltIn) {
      Text(
        text = stringResource(Res.string.engine_download_failed),
        style = typography.bodySm.copy(color = palette.destructiveText),
        modifier = Modifier.testTag("engineError"),
      )
      lastRequested?.let { variant ->
        KineticButton(onClick = { request(variant) }, modifier = Modifier.testTag("engineRetry")) {
          KineticButtonLabel(stringResource(Res.string.engine_retry))
        }
      }
    }
    InstallActions(install, idle, downloadSize, request, onUninstall)
  }
}

@Composable
private fun InstallActions(
  install: StockfishInstall,
  idle: Boolean,
  downloadSize: (StockfishVariant) -> Megabytes,
  request: (StockfishVariant) -> Unit,
  onUninstall: () -> Unit,
) {
  val liteSize = sizeText(downloadSize(StockfishVariant.LITE))
  val fullSize = sizeText(downloadSize(StockfishVariant.FULL))
  when (install) {
    StockfishInstall.None -> {
      InstallButton(
        StockfishVariant.LITE,
        stringResource(Res.string.engine_install_lite, liteSize),
        idle,
        KineticButtonStyle.Primary,
        request,
      )
      InstallButton(
        StockfishVariant.FULL,
        stringResource(Res.string.engine_install_full, fullSize),
        idle,
        KineticButtonStyle.Default,
        request,
      )
    }
    is StockfishInstall.Installed -> {
      if (install.variant == StockfishVariant.LITE) {
        InstallButton(
          StockfishVariant.FULL,
          stringResource(Res.string.engine_switch_full, fullSize),
          idle,
          KineticButtonStyle.Default,
          request,
        )
      } else {
        InstallButton(
          StockfishVariant.LITE,
          withSize(
            stringResource(Res.string.engine_switch_lite),
            downloadSize(StockfishVariant.LITE),
          ),
          idle,
          KineticButtonStyle.Default,
          request,
        )
      }
      KineticButton(
        onClick = onUninstall,
        enabled = idle,
        style = KineticButtonStyle.DangerOutline,
        modifier = Modifier.testTag("engineDelete"),
      ) {
        KineticButtonLabel(stringResource(Res.string.engine_delete))
      }
    }
    is StockfishInstall.BuiltIn -> Unit
  }
}

/** A button that requests [variant]. */
@Composable
private fun InstallButton(
  variant: StockfishVariant,
  label: String,
  enabled: Boolean,
  style: KineticButtonStyle,
  onRequest: (StockfishVariant) -> Unit,
) {
  val tag =
    when (variant) {
      StockfishVariant.LITE -> "engineInstallLite"
      StockfishVariant.FULL -> "engineInstallFull"
    }
  KineticButton(
    onClick = { onRequest(variant) },
    enabled = enabled,
    style = style,
    modifier = Modifier.testTag(tag),
  ) {
    KineticButtonLabel(label)
  }
}

@Composable
private fun statusText(install: StockfishInstall, sizeOnDisk: Megabytes): String =
  when (install) {
    StockfishInstall.None -> stringResource(Res.string.engine_status_none)
    is StockfishInstall.Installed ->
      withSize(
        if (install.variant == StockfishVariant.LITE) {
          stringResource(Res.string.engine_status_lite)
        } else {
          stringResource(Res.string.engine_status_full)
        },
        sizeOnDisk,
      )
    is StockfishInstall.BuiltIn -> stringResource(Res.string.engine_status_built_in)
  }

/** [label] followed by [size], or [label] alone when [size] is zero, as on the web. */
@Composable
private fun withSize(label: String, size: Megabytes): String =
  if (size == Megabytes.of(0)) label
  else stringResource(Res.string.engine_with_size, label, sizeText(size))

@Composable
private fun sizeText(size: Megabytes): String =
  stringResource(Res.string.engine_size_mb, size.whole, size.tenths)
