package proj.memorchess.axl.core.update

import co.touchlab.kermit.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.update_check_failed
import memorchess.composeapp.generated.resources.update_download_failed
import memorchess.composeapp.generated.resources.update_up_to_date
import proj.memorchess.axl.ui.components.popup.ToastRenderer

private val LOGGER = Logger.withTag("AppUpdateController")

/** What the UI shows about app updates. */
sealed interface UpdateState {
  /** No newer release is known. */
  data object None : UpdateState

  /** [release] can be installed; [showDialog] is false once the user chose "Later". */
  data class Available(val release: AvailableRelease, val showDialog: Boolean) : UpdateState

  /** [release] is downloading, [progress] from 0 to 1 (0 while the size is unknown). */
  data class Downloading(val release: AvailableRelease, val progress: Float) : UpdateState
}

/** Runs update checks and downloads on [scope] and publishes the result as [state]. */
class AppUpdateController(
  private val checker: UpdateChecker,
  private val platform: AppUpdatePlatform,
  private val scope: CoroutineScope,
  private val toast: ToastRenderer,
) {
  private val mutableState = MutableStateFlow<UpdateState>(UpdateState.None)

  /** The current update state. */
  val state: StateFlow<UpdateState> = mutableState.asStateFlow()

  /** The installed version, or `null` when this build never updates itself. */
  val installedVersion: AppVersion?
    get() = platform.installedVersion

  /** Checks for a newer release in the background, silently and at most once per 6 hours. */
  fun checkOnStart() {
    scope.launch { publish(checker.check(force = false), userStarted = false) }
  }

  /** Checks for a newer release now, and toasts when there is none or the check fails. */
  fun checkNow() {
    scope.launch { publish(checker.check(force = true), userStarted = true) }
  }

  /** Hides the dialog for the available release until a newer one is published. */
  fun later() {
    val current = mutableState.value as? UpdateState.Available ?: return
    checker.dismiss(current.release.version)
    mutableState.value = current.copy(showDialog = false)
  }

  /**
   * Downloads the available release and opens the installer, then offers the release as before.
   * Without the install permission, opens its system setting instead.
   */
  fun download() {
    val current = mutableState.value as? UpdateState.Available ?: return
    if (!platform.canInstallPackages()) {
      platform.openInstallPermissionSettings()
      return
    }
    val release = current.release
    mutableState.value = UpdateState.Downloading(release, 0f)
    scope.launch {
      try {
        platform.downloadAndInstall(release) { progress ->
          mutableState.value = UpdateState.Downloading(release, progress)
        }
        // The installer may not open (the app was in the background), so offer it again.
        mutableState.value = current
      } catch (e: CancellationException) {
        mutableState.value = current
        throw e
      } catch (e: Exception) {
        LOGGER.w(e) { "Update download failed" }
        mutableState.value = current
        toast.info(Res.string.update_download_failed)
      }
    }
  }

  private fun publish(result: UpdateCheck, userStarted: Boolean) {
    when (result) {
      is UpdateCheck.Available ->
        mutableState.update { previous ->
          if (previous is UpdateState.Downloading) previous
          else UpdateState.Available(result.release, result.showDialog)
        }
      UpdateCheck.UpToDate -> if (userStarted) toast.info(Res.string.update_up_to_date)
      UpdateCheck.Failed -> if (userStarted) toast.info(Res.string.update_check_failed)
      UpdateCheck.Throttled,
      UpdateCheck.Unsupported -> Unit
    }
  }
}
