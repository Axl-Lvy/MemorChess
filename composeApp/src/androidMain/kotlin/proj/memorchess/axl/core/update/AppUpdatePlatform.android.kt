package proj.memorchess.axl.core.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import proj.memorchess.axl.AndroidContextProvider

private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

private val LOGGER = Logger.withTag("AndroidAppUpdatePlatform")

actual fun getPlatformSpecificAppUpdatePlatform(httpClient: HttpClient): AppUpdatePlatform =
  AndroidAppUpdatePlatform(httpClient)

/** Downloads release APKs into the cache and hands them to the Android package installer. */
private class AndroidAppUpdatePlatform(httpClient: HttpClient) : AppUpdatePlatform {

  private val context: Context
    get() = AndroidContextProvider.context

  // CIO's 15 second default request timeout would cut a large download short.
  private val downloadClient = httpClient.config {
    install(HttpTimeout) {
      requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
      connectTimeoutMillis = 15_000
      socketTimeoutMillis = 30_000
    }
  }

  override val installedVersion: AppVersion? by lazy {
    val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    if (debuggable) null
    else {
      val versionName = context.packageManager.getPackageInfo(context.packageName, 0).versionName
      AppVersion.parse(versionName.orEmpty())
    }
  }

  override fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

  override fun openInstallPermissionSettings() {
    val forThisApp =
      Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
      )
    // Some devices only handle the setting without a package, or not at all.
    val opened =
      startActivity(forThisApp) || startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
    if (!opened) LOGGER.w { "No activity handles the install unknown apps setting" }
  }

  override suspend fun downloadAndInstall(release: AvailableRelease, onProgress: (Float) -> Unit) {
    val directory = File(context.cacheDir, "updates")
    val apk = File(directory, "memorchess-${release.version}.apk")
    if (apk.length() != release.apkSizeBytes || release.apkSizeBytes <= 0) {
      withContext(Dispatchers.IO) { download(release.apkUrl, directory, apk, onProgress) }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
    val intent =
      Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, APK_MIME_TYPE)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    check(startActivity(intent)) { "No activity can install the update" }
  }

  private suspend fun download(
    url: DownloadUrl,
    directory: File,
    apk: File,
    onProgress: (Float) -> Unit,
  ) {
    directory.deleteRecursively()
    directory.mkdirs()
    val partial = File(directory, "${apk.name}.part")
    partial.outputStream().use { output ->
      downloadClient.downloadApk(
        url,
        { buffer, count -> output.write(buffer, 0, count) },
        onProgress,
      )
    }
    check(partial.renameTo(apk)) { "Could not move the update to ${apk.name}" }
  }

  private fun startActivity(intent: Intent): Boolean =
    try {
      context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      true
    } catch (e: ActivityNotFoundException) {
      LOGGER.w(e) { "No activity for ${intent.action}" }
      false
    }
}
