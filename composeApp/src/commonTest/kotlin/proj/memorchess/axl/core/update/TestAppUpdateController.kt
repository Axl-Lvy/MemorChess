package proj.memorchess.axl.core.update

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.update_check_failed
import memorchess.composeapp.generated.resources.update_download_failed
import memorchess.composeapp.generated.resources.update_up_to_date
import org.jetbrains.compose.resources.StringResource
import proj.memorchess.axl.test_util.TestSettings

class TestAppUpdateController {

  private val platform = FakePlatform()
  private val toasts = mutableListOf<StringResource>()
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var tag = "v0.1.5"
  private var status = HttpStatusCode.OK

  @Test
  fun checkOnStartPublishesAnAvailableRelease() = runTest {
    val controller = controller()

    controller.checkOnStart()
    awaitIdle()

    val state = controller.state.value
    state.shouldBeInstanceOf<UpdateState.Available>()
    state.release.version shouldBe AppVersion.parse("0.1.5")
    state.showDialog shouldBe true
  }

  @Test
  fun aFailedCheckOnStartShowsNothing() = runTest {
    status = HttpStatusCode.Forbidden
    val controller = controller()

    controller.checkOnStart()
    awaitIdle()

    controller.state.value shouldBe UpdateState.None
    toasts shouldBe emptyList()
  }

  @Test
  fun laterHidesTheDialogButKeepsTheRelease() = runTest {
    val controller = available()

    controller.later()

    val state = controller.state.value
    state.shouldBeInstanceOf<UpdateState.Available>()
    state.showDialog shouldBe false
  }

  @Test
  fun laterSurvivesARestart() = runTest {
    available().later()
    val restarted = controller()

    restarted.checkNow()
    awaitIdle()

    val state = restarted.state.value
    state.shouldBeInstanceOf<UpdateState.Available>()
    state.showDialog shouldBe false
  }

  @Test
  fun downloadWithoutPermissionOpensTheSettings() = runTest {
    val controller = available()
    val before = controller.state.value
    platform.canInstall = false

    controller.download()
    awaitIdle()

    platform.permissionSettingsOpened shouldBe 1
    platform.downloads shouldBe 0
    controller.state.value shouldBe before
  }

  @Test
  fun downloadReportsProgressThenReturnsToAvailable() = runTest {
    val controller = available()
    platform.onDownload = { onProgress ->
      onProgress(0.5f)
      platform.seenStates += controller.state.value
    }

    controller.download()
    awaitIdle()

    platform.seenStates shouldContain
      UpdateState.Downloading((controller.state.value as UpdateState.Available).release, 0.5f)
    val state = controller.state.value
    state.shouldBeInstanceOf<UpdateState.Available>()
    state.showDialog shouldBe false
    platform.lastUrl shouldBe DownloadUrl("https://example.org/memorchess-0.1.5.apk")
  }

  @Test
  fun aSecondDownloadWhileDownloadingIsIgnored() = runTest {
    val controller = available()
    val release = CompletableDeferred<Unit>()
    platform.onDownload = { release.await() }

    controller.download()
    controller.download()
    release.complete(Unit)
    awaitIdle()

    platform.downloads shouldBe 1
  }

  @Test
  fun aFailedDownloadReturnsToAvailableAndToasts() = runTest {
    val controller = available()
    platform.onDownload = { error("network dropped") }

    controller.download()
    awaitIdle()

    val state = controller.state.value
    state.shouldBeInstanceOf<UpdateState.Available>()
    state.showDialog shouldBe true
    toasts shouldBe listOf(Res.string.update_download_failed)
  }

  @Test
  fun aRetryAfterAFailedDownloadWorks() = runTest {
    val controller = available()
    platform.onDownload = { error("network dropped") }
    controller.download()
    awaitIdle()
    platform.onDownload = {}

    controller.download()
    awaitIdle()

    platform.downloads shouldBe 2
    (controller.state.value as UpdateState.Available).showDialog shouldBe false
  }

  @Test
  fun checkNowWithNothingNewStaysNoneAndToastsUpToDate() = runTest {
    tag = "v0.1.4"
    val controller = controller()

    controller.checkNow()
    awaitIdle()

    controller.state.value shouldBe UpdateState.None
    toasts shouldBe listOf(Res.string.update_up_to_date)
  }

  @Test
  fun aFailedCheckNowToasts() = runTest {
    status = HttpStatusCode.Forbidden
    val controller = controller()

    controller.checkNow()
    awaitIdle()

    controller.state.value shouldBe UpdateState.None
    toasts shouldBe listOf(Res.string.update_check_failed)
  }

  @Test
  fun anUnsupportedBuildNeverChecks() = runTest {
    platform.installedVersion = null
    val controller = controller()

    controller.checkOnStart()
    controller.checkNow()
    awaitIdle()

    controller.state.value shouldBe UpdateState.None
    toasts shouldBe emptyList()
  }

  private val settings = TestSettings()

  private fun controller(): AppUpdateController {
    val httpClient =
      HttpClient(
        MockEngine { _ ->
          respond(
            content = releaseJson(tag),
            status = status,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
        },
      ) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
      }
    val checker =
      UpdateChecker(
        platform.installedVersion,
        GithubReleaseClient(httpClient),
        settings,
        Clock.System,
      )
    return AppUpdateController(checker, platform, scope) { message, _ -> toasts += message }
  }

  private suspend fun available(): AppUpdateController {
    val controller = controller()
    controller.checkOnStart()
    awaitIdle()
    controller.state.value.shouldBeInstanceOf<UpdateState.Available>()
    return controller
  }

  private suspend fun awaitIdle() {
    scope.coroutineContext.job.children.forEach { it.join() }
  }

  private class FakePlatform : AppUpdatePlatform {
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
}
