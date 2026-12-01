package proj.memorchess.axl.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import proj.memorchess.axl.AndroidContextProvider

private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
private const val BUFFER_SIZE = 64 * 1024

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
    val intent =
      Intent(
          Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
          Uri.parse("package:${context.packageName}"),
        )
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
  }

  override suspend fun downloadAndInstall(url: DownloadUrl, onProgress: (Float) -> Unit) {
    val file = File(context.cacheDir, "updates/update.apk")
    withContext(Dispatchers.IO) { download(url, file, onProgress) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
    val intent =
      Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, APK_MIME_TYPE)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
  }

  private suspend fun download(url: DownloadUrl, file: File, onProgress: (Float) -> Unit) {
    file.parentFile?.mkdirs()
    downloadClient.prepareGet(url.value).execute { response ->
      check(response.status.isSuccess()) { "Update download returned ${response.status}" }
      val total = response.contentLength() ?: 0L
      val channel = response.bodyAsChannel()
      val buffer = ByteArray(BUFFER_SIZE)
      var received = 0L
      file.outputStream().use { output ->
        while (true) {
          val read = channel.readAvailable(buffer, 0, buffer.size)
          if (read == -1) break
          output.write(buffer, 0, read)
          received += read
          if (total > 0) onProgress((received.toFloat() / total).coerceAtMost(1f))
        }
      }
      check(total <= 0 || received == total) { "Update download ended at $received of $total" }
    }
  }
}
