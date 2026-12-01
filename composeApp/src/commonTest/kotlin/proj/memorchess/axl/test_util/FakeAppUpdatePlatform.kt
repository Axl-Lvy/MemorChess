package proj.memorchess.axl.test_util

import proj.memorchess.axl.core.update.AppUpdatePlatform
import proj.memorchess.axl.core.update.AppVersion
import proj.memorchess.axl.core.update.DownloadUrl
import proj.memorchess.axl.core.update.UpdateState

/** An [AppUpdatePlatform] that records its calls and runs [onDownload] as the download. */
class FakeAppUpdatePlatform : AppUpdatePlatform {
  override var installedVersion: AppVersion? = AppVersion.parse("0.1.4")
  var canInstall = true
  var permissionSettingsOpened = 0
  var downloads = 0
  var lastUrl: DownloadUrl? = null
  var onDownload: suspend ((Float) -> Unit) -> Unit = {}
  val seenStates = mutableListOf<UpdateState>()

  override fun canInstallPackages(): Boolean = canInstall

  override fun openInstallPermissionSettings() {
    permissionSettingsOpened++
  }

  override suspend fun downloadAndInstall(url: DownloadUrl, onProgress: (Float) -> Unit) {
    downloads++
    lastUrl = url
    onDownload(onProgress)
  }
}
