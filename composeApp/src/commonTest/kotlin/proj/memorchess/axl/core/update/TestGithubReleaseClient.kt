package proj.memorchess.axl.core.update

import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

class TestGithubReleaseClient {

  @Test
  fun latestReturnsTheApkAsset() = runTest {
    val client = client(releaseJson(tag = "v0.1.4"))

    val release = client.latest()

    release shouldBe
      AvailableRelease(
        version = AppVersion.parse("0.1.4")!!,
        notes = "Notes",
        apkUrl = DownloadUrl("https://example.org/memorchess-0.1.4.apk"),
        apkSizeBytes = 2048,
      )
  }

  @Test
  fun latestIsNullWithoutApkAsset() = runTest {
    val json =
      """{"tag_name":"v0.1.4","body":"Notes","assets":[{"name":"notes.txt","browser_download_url":"https://example.org/notes.txt","size":10}]}"""

    client(json).latest() shouldBe null
  }

  @Test
  fun latestIsNullOn403() = runTest {
    client(releaseJson(tag = "v0.1.4"), HttpStatusCode.Forbidden).latest() shouldBe null
  }

  @Test
  fun latestIsNullOn404() = runTest {
    client(releaseJson(tag = "v0.1.4"), HttpStatusCode.NotFound).latest() shouldBe null
  }

  @Test
  fun latestIsNullOnMalformedJson() = runTest { client("""{"tag_name":""").latest() shouldBe null }

  @Test
  fun latestIsNullOnAnUnparseableTag() = runTest {
    client(releaseJson(tag = "nightly")).latest() shouldBe null
  }

  @Test
  fun aNullBodyGivesEmptyNotes() = runTest {
    val json =
      """{"tag_name":"v0.1.4","body":null,"assets":[{"name":"a.apk","browser_download_url":"https://example.org/a.apk","size":1}]}"""

    client(json).latest()?.notes shouldBe ""
  }

  @Test
  fun generatedNotesDropTheCommentCreditsContributorsAndChangelogLink() = runTest {
    val body =
      listOf(
          "<!-- Release notes generated using configuration in .github/release.yml at abc -->",
          "",
          "## What's Changed",
          "### Features",
          "* feat(board): drag and drop pieces by @Axl-Lvy in https://github.com/Axl-Lvy/MemorChess/pull/515",
          "### Other",
          "* chore(deps): update ktor by @renovate[bot] in https://github.com/Axl-Lvy/MemorChess/pull/512",
          "",
          "## New Contributors",
          "* @someone made their first contribution in https://github.com/Axl-Lvy/MemorChess/pull/510",
          "",
          "",
          "**Full Changelog**: https://github.com/Axl-Lvy/MemorChess/compare/v0.1.0...v0.1.1",
        )
        // Escaped for the JSON body. Notes edited on github.com come back with CRLF.
        .joinToString("\\r\\n")

    val notes = client(releaseJson(tag = "v0.1.4", notes = body)).latest()?.notes

    notes shouldBe
      listOf(
          "## What's Changed",
          "### Features",
          "* feat(board): drag and drop pieces",
          "### Other",
          "* chore(deps): update ktor",
        )
        .joinToString("\n")
  }

  @Test
  fun notesWithOnlyTheChangelogLinkBecomeEmpty() = runTest {
    val body = "**Full Changelog**: https://github.com/Axl-Lvy/MemorChess/compare/v0.1.0...v0.1.1"

    client(releaseJson(tag = "v0.1.4", notes = body)).latest()?.notes shouldBe ""
  }

  @Test
  fun handWrittenNotesKeepTheirLinks() = runTest {
    val body = "* Faster board, see [the guide](https://example.org/guide)"

    client(releaseJson(tag = "v0.1.4", notes = body)).latest()?.notes shouldBe body
  }

  @Test
  fun latestRethrowsCancellation() = runTest {
    val started = CompletableDeferred<Unit>()
    val client =
      GithubReleaseClient(
        HttpClient(
          MockEngine { _ ->
            started.complete(Unit)
            awaitCancellation()
          },
        ),
      )
    var returned = false

    val call = launch {
      client.latest()
      returned = true
    }
    started.await()
    call.cancelAndJoin()

    returned shouldBe false
  }

  private fun client(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
    GithubReleaseClient(
      HttpClient(
        MockEngine { _ ->
          respond(
            content = body,
            status = status,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
        },
      ) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
      },
    )
}

/** A GitHub "latest release" response with an APK asset and a text asset. */
internal fun releaseJson(tag: String, notes: String = "Notes"): String =
  """
  {
    "tag_name": "$tag",
    "name": "release",
    "body": "$notes",
    "assets": [
      {"name": "checksums.txt", "browser_download_url": "https://example.org/checksums.txt", "size": 64},
      {"name": "memorchess-${tag.removePrefix("v")}.apk", "browser_download_url": "https://example.org/memorchess-${tag.removePrefix("v")}.apk", "size": 2048}
    ]
  }
  """
