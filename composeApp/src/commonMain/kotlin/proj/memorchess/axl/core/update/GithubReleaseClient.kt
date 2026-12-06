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

private val HTML_COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
private val PULL_REQUEST_CREDIT = Regex("""\s+by @\S+ in https://\S+$""")
private val FIRST_CONTRIBUTION = Regex("""^\* @\S+ made their first contribution in https://\S+$""")
private val FULL_CHANGELOG = Regex("""^\*\*Full Changelog\*\*:.*$""")
private val BLANK_RUN = Regex("""\n{3,}""")
private const val NEW_CONTRIBUTORS_HEADING = "## New Contributors"

/** The URL a release asset downloads from. */
@JvmInline @Serializable value class DownloadUrl(val value: String)

/** A published release with an installable APK. */
data class AvailableRelease(
  val version: AppVersion,
  /** The release notes as markdown, without GitHub's author credits and links. */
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
    return AvailableRelease(
      version,
      readableNotes(release.body.orEmpty()),
      apk.downloadUrl,
      apk.size,
    )
  }
}

/** Removes what GitHub adds to generated notes for developers: comments, credits, and links. */
private fun readableNotes(body: String): String =
  body
    .replace(HTML_COMMENT, "")
    .lineSequence()
    .map { it.trimEnd().replace(PULL_REQUEST_CREDIT, "") }
    .filterNot {
      it == NEW_CONTRIBUTORS_HEADING || FIRST_CONTRIBUTION.matches(it) || FULL_CHANGELOG.matches(it)
    }
    .joinToString("\n")
    .replace(BLANK_RUN, "\n\n")
    .trim()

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
