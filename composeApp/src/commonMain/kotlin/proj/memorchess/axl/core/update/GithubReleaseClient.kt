package proj.memorchess.axl.core.update

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException
import kotlin.jvm.JvmInline
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val LATEST_RELEASE_URL =
  "https://api.github.com/repos/Axl-Lvy/MemorChess/releases/latest"

private val LOGGER = Logger.withTag("GithubReleaseClient")

/** The URL a release asset downloads from. */
@JvmInline @Serializable value class DownloadUrl(val value: String)

/** A published release with an installable APK. */
data class AvailableRelease(
  val version: AppVersion,
  val notes: String,
  val apkUrl: DownloadUrl,
  val apkSizeBytes: Long,
)

/** Reads the latest MemorChess release from the GitHub API, without authentication. */
class GithubReleaseClient(private val httpClient: HttpClient) {

  /** The latest release with an APK asset, or `null` on any failure or when none qualifies. */
  suspend fun latest(): AvailableRelease? =
    try {
      fetchLatest()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      LOGGER.w(e) { "Could not read the latest release" }
      null
    }

  private suspend fun fetchLatest(): AvailableRelease? {
    val response =
      httpClient.get(LATEST_RELEASE_URL) {
        header(HttpHeaders.Accept, "application/vnd.github+json")
      }
    if (!response.status.isSuccess()) {
      LOGGER.i { "Latest release request returned ${response.status}" }
      return null
    }
    val release: ReleaseDto = response.body()
    val version = AppVersion.parse(release.tagName) ?: return null
    val apk = release.assets.firstOrNull { it.name.endsWith(".apk") } ?: return null
    return AvailableRelease(version, release.body.orEmpty(), apk.downloadUrl, apk.size)
  }
}

@Serializable
private data class ReleaseDto(
  @SerialName("tag_name") val tagName: String,
  val body: String? = null,
  val assets: List<AssetDto> = emptyList(),
)

@Serializable
private data class AssetDto(
  val name: String,
  @SerialName("browser_download_url") val downloadUrl: DownloadUrl,
  val size: Long,
)
