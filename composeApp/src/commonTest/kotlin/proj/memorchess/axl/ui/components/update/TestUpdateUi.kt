package proj.memorchess.axl.ui.components.update

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import proj.memorchess.axl.core.update.AppUpdateController
import proj.memorchess.axl.core.update.GithubReleaseClient
import proj.memorchess.axl.core.update.UpdateChecker
import proj.memorchess.axl.core.update.UpdateState
import proj.memorchess.axl.core.update.releaseJson
import proj.memorchess.axl.test_util.FakeAppUpdatePlatform
import proj.memorchess.axl.test_util.TestSettings
import proj.memorchess.axl.ui.assertNodeWithTagDoesNotExists
import proj.memorchess.axl.ui.assertNodeWithTagExists
import proj.memorchess.axl.ui.assertNodeWithTextExists
import proj.memorchess.axl.ui.components.settings.sections.AboutSection
import proj.memorchess.axl.ui.setKineticContent
import proj.memorchess.axl.ui.waitUntilNodeDoesNotExist
import proj.memorchess.axl.ui.waitUntilSuspending

@OptIn(ExperimentalTestApi::class)
class TestUpdateUi {

  private val platform = FakeAppUpdatePlatform()

  @Test
  fun anAvailableReleaseShowsTheDialogWithNotesAndButtons() = runComposeUiTest {
    val controller = availableController(notes = "Faster board")
    show(controller)

    assertNodeWithTagExists("updateDialog")
    onAllNodesWithText("Update to 0.1.5").assertCountEquals(2)
    assertNodeWithTextExists("Faster board")
    assertNodeWithTagExists("updateLaterButton")
    assertNodeWithTagExists("updateDownloadButton")
    assertNodeWithTagExists("updateNowButton")
  }

  @Test
  fun laterClosesTheDialogButSettingsStillOffersTheUpdate() = runComposeUiTest {
    val controller = availableController()
    show(controller)

    assertNodeWithTagExists("updateLaterButton").performClick()

    waitUntilNodeDoesNotExist(hasTestTag("updateDialog"))
    assertNodeWithTagExists("updateNowButton")
    assertNodeWithTagExists("checkForUpdatesButton")
  }

  @Test
  fun markdownNotesShowAsFormattedText() = runComposeUiTest {
    val controller = availableController(notes = "## What's Changed\\n* **Faster** board")
    show(controller)

    assertNodeWithTextExists("What's Changed")
    assertNodeWithTextExists("Faster board")
    onAllNodesWithText("#", substring = true).assertCountEquals(0)
    onAllNodesWithText("**", substring = true).assertCountEquals(0)
  }

  @Test
  fun emptyNotesShowNoNotes() = runComposeUiTest {
    val controller = availableController(notes = "")
    show(controller)

    assertNodeWithTagExists("updateDownloadButton")
    assertNodeWithTagDoesNotExists("updateNotes")
  }

  @Test
  fun veryLongNotesKeepTheButtonsOnScreen() = runComposeUiTest {
    val notes = (1..300).joinToString("\\n") { "Line $it of the release notes" }
    val controller = availableController(notes = notes)
    show(controller)

    assertNodeWithTagExists("updateNotes")
    assertNodeWithTagExists("updateDownloadButton").assertIsDisplayed()
    assertNodeWithTagExists("updateLaterButton").assertIsDisplayed()
  }

  @Test
  fun downloadingShowsProgressInsteadOfButtons() = runComposeUiTest {
    val controller = availableController()
    val halfway = CompletableDeferred<Unit>()
    val finish = CompletableDeferred<Unit>()
    platform.onDownload = { onProgress ->
      halfway.await()
      onProgress(0.5f)
      finish.await()
    }
    show(controller)

    assertNodeWithTagExists("updateDownloadButton").performClick()

    waitUntilSuspending {
      controller.state.value == UpdateState.Downloading(release(controller), 0f)
    }
    onAllNodesWithTag("updateProgress").assertCountEquals(2)
    assertNodeWithTagDoesNotExists("updateDownloadButton")
    assertNodeWithTagDoesNotExists("updateNowButton")
    assertNodeWithTagExists("checkForUpdatesButton").assertIsNotEnabled()
    halfway.complete(Unit)
    waitUntilSuspending { (controller.state.value as? UpdateState.Downloading)?.progress == 0.5f }
    onAllNodesWithTag("updateProgress").assertCountEquals(2)
    finish.complete(Unit)
    assertNodeWithTagExists("updateDownloadButton")
    assertNodeWithTagDoesNotExists("updateProgress")
  }

  @Test
  fun aBuildWithoutVersionShowsDevelopmentBuildAndNoButtons() = runComposeUiTest {
    platform.installedVersion = null
    val controller = controller()
    controller.checkOnStart()
    show(controller)

    assertNodeWithTextExists("Development build")
    assertNodeWithTagDoesNotExists("checkForUpdatesButton")
    assertNodeWithTagDoesNotExists("updateNowButton")
    assertNodeWithTagDoesNotExists("updateDialog")
  }

  @Test
  fun noUpdateShowsTheVersionAndOnlyCheckNow() = runComposeUiTest {
    val controller = controller()
    show(controller)

    assertNodeWithTextExists("Installed version: 0.1.4")
    assertNodeWithTagExists("checkForUpdatesButton")
    assertNodeWithTagDoesNotExists("updateNowButton")
    assertNodeWithTagDoesNotExists("updateDialog")
  }

  private suspend fun ComposeUiTest.show(controller: AppUpdateController) {
    setKineticContent {
      Column {
        AboutSection(controller)
        UpdateDialog(controller)
      }
    }
  }

  private suspend fun ComposeUiTest.availableController(
    notes: String = "Notes",
  ): AppUpdateController {
    val controller = controller(notes)
    controller.checkOnStart()
    waitUntilSuspending { controller.state.value is UpdateState.Available }
    return controller
  }

  private fun release(controller: AppUpdateController) =
    when (val state = controller.state.value) {
      is UpdateState.Available -> state.release
      is UpdateState.Downloading -> state.release
      UpdateState.None -> error("No release")
    }

  private fun controller(notes: String = "Notes"): AppUpdateController {
    val httpClient =
      HttpClient(
        MockEngine { _ ->
          respond(
            content = releaseJson("v0.1.5", notes),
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
        TestSettings(),
        Clock.System,
      )
    return AppUpdateController(
      checker,
      platform,
      CoroutineScope(SupervisorJob() + Dispatchers.Default),
    ) { _, _ ->
    }
  }
}
