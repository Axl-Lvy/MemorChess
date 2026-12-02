package proj.memorchess.axl.core.update

import io.ktor.client.HttpClient

/** The platform side of self-updates: the installed version, the download, and the installer. */
interface AppUpdatePlatform {
  /** The installed version, or `null` when this build never updates itself. */
  val installedVersion: AppVersion?

  /** Whether the app may open the package installer. */
  fun canInstallPackages(): Boolean

  /** Opens the system setting that lets this app install packages. */
  fun openInstallPermissionSettings()

  /**
   * Downloads the APK of [release], reporting progress from 0 to 1, then opens the installer.
   *
   * @throws Exception when the download fails.
   */
  suspend fun downloadAndInstall(release: AvailableRelease, onProgress: (Float) -> Unit)
}

/** A platform that never updates itself. */
object NoAppUpdatePlatform : AppUpdatePlatform {
  override val installedVersion: AppVersion? = null

  override fun canInstallPackages(): Boolean = false

  override fun openInstallPermissionSettings() {
    // This build has no install permission to grant.
  }

  override suspend fun downloadAndInstall(
    release: AvailableRelease,
    onProgress: (Float) -> Unit,
  ) {
    // Unreachable: canInstallPackages() is false, so nothing ever starts a download.
  }
}

/** Retrieves the platform specific [AppUpdatePlatform]. */
expect fun getPlatformSpecificAppUpdatePlatform(httpClient: HttpClient): AppUpdatePlatform
