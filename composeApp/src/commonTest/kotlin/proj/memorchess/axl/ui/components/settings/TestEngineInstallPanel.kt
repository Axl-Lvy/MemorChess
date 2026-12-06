package proj.memorchess.axl.ui.components.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import fr.axl_lvy.stockfish_multiplatform.EngineDownload
import fr.axl_lvy.stockfish_multiplatform.StockfishInstall
import fr.axl_lvy.stockfish_multiplatform.StockfishVariant
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.engine.evaluation.Megabytes
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.ui.assertNodeWithTagDoesNotExists
import proj.memorchess.axl.ui.components.settings.sections.EngineInstallPanel
import proj.memorchess.axl.ui.setKineticContent
import proj.memorchess.axl.ui.waitUntilNodeExists

private const val SMALL_NETWORK_BYTES = 3_519_630L
private const val BIG_NETWORK_BYTES = 108_919_594L
private const val WEB_LITE_BYTES = 7_093_151L

@OptIn(ExperimentalTestApi::class)
class TestEngineInstallPanel : TestWithKoin() {

  private val requested = mutableListOf<StockfishVariant>()
  private var uninstalls = 0

  private fun downloadSize(install: StockfishInstall): (StockfishVariant) -> Megabytes =
    { variant ->
      when {
        install == StockfishInstall.Installed(variant) -> Megabytes.of(0)
        install == StockfishInstall.Installed(StockfishVariant.FULL) -> Megabytes.of(0)
        variant == StockfishVariant.LITE -> Megabytes.of(SMALL_NETWORK_BYTES)
        install == StockfishInstall.Installed(StockfishVariant.LITE) ->
          Megabytes.of(BIG_NETWORK_BYTES)
        else -> Megabytes.of(SMALL_NETWORK_BYTES + BIG_NETWORK_BYTES)
      }
    }

  // Kinetic buttons read settings through Koin when clicked.
  private fun panelTest(block: suspend ComposeUiTest.() -> Unit) = runComposeUiTest {
    koinSetUp()
    try {
      block()
    } finally {
      koinTearDown()
    }
  }

  private suspend fun ComposeUiTest.showPanel(
    install: StockfishInstall,
    download: EngineDownload = EngineDownload.Done,
    downloadSize: (StockfishVariant) -> Megabytes = downloadSize(install),
    sizeOnDisk: Megabytes = Megabytes.of(SMALL_NETWORK_BYTES),
  ) {
    setKineticContent {
      EngineInstallPanel(
        install = install,
        download = download,
        downloadSize = downloadSize,
        sizeOnDisk = sizeOnDisk,
        onInstall = { requested += it },
        onUninstall = { uninstalls++ },
      )
    }
  }

  private suspend fun ComposeUiTest.assertTagShows(tag: String, text: String) {
    waitUntilNodeExists(hasTestTag(tag).and(hasText(text, substring = true, ignoreCase = true)))
  }

  @Test
  fun noneShowsBothDownloadsWithSizes() = panelTest {
    showPanel(StockfishInstall.None)

    assertTagShows("engineStatus", "No engine")
    assertTagShows("engineInstallLite", "3.5 MB")
    assertTagShows("engineInstallFull", "112.4 MB")
    assertNodeWithTagDoesNotExists("engineDelete")
  }

  @Test
  fun liteOffersSwitchToFullAndDelete() = panelTest {
    showPanel(StockfishInstall.Installed(StockfishVariant.LITE))

    assertTagShows("engineStatus", "Lite engine · 3.5 MB")
    assertTagShows("engineInstallFull", "Switch to full · 108.9 MB")
    assertTagShows("engineDelete", "Delete")
    assertNodeWithTagDoesNotExists("engineInstallLite")
  }

  @Test
  fun fullOffersSwitchToLiteWithoutSize() = panelTest {
    showPanel(StockfishInstall.Installed(StockfishVariant.FULL))

    assertTagShows("engineStatus", "Full engine")
    waitUntilNodeExists(hasTestTag("engineInstallLite"))
      .assert(hasText("Switch to lite", ignoreCase = true))
    assertTagShows("engineDelete", "Delete")
    assertNodeWithTagDoesNotExists("engineInstallFull")
  }

  @Test
  fun nothingOnDiskShowsStatusWithoutSize() = panelTest {
    showPanel(StockfishInstall.Installed(StockfishVariant.FULL), sizeOnDisk = Megabytes.of(0))

    waitUntilNodeExists(hasTestTag("engineStatus").and(hasText("Full engine")))
  }

  @Test
  fun switchToLiteShowsItsDownloadSizeWhenItDownloads() = panelTest {
    showPanel(
      StockfishInstall.Installed(StockfishVariant.FULL),
      downloadSize = { Megabytes.of(if (it == StockfishVariant.LITE) WEB_LITE_BYTES else 0) },
    )

    assertTagShows("engineInstallLite", "Switch to lite · 7.1 MB")
  }

  @Test
  fun builtInShowsStatusOnly() = panelTest {
    showPanel(StockfishInstall.BuiltIn(StockfishVariant.LITE))

    assertTagShows("engineStatus", "Built-in engine")
    assertNodeWithTagDoesNotExists("engineInstallLite")
    assertNodeWithTagDoesNotExists("engineInstallFull")
    assertNodeWithTagDoesNotExists("engineDelete")
  }

  @Test
  fun clickingDownloadLiteRequestsLite() = panelTest {
    showPanel(StockfishInstall.None)

    waitUntilNodeExists(hasTestTag("engineInstallLite")).performClick()

    requested shouldBe listOf(StockfishVariant.LITE)
  }

  @Test
  fun clickingDeleteUninstalls() = panelTest {
    showPanel(StockfishInstall.Installed(StockfishVariant.FULL))

    waitUntilNodeExists(hasTestTag("engineDelete")).performClick()

    uninstalls shouldBe 1
  }

  @Test
  fun progressDisablesInstallButtons() = panelTest {
    showPanel(StockfishInstall.None, EngineDownload.InProgress(1_759_815, SMALL_NETWORK_BYTES))

    waitUntilNodeExists(hasTestTag("engineProgress")).assertIsDisplayed()
    waitUntilNodeExists(hasText("50%")).assertIsDisplayed()
    onNodeWithTag("engineInstallFull").assertIsNotEnabled()
    onNodeWithTag("engineInstallLite").assertIsNotEnabled()
  }

  @Test
  fun failureShowsRetryForTheLastVariant() = panelTest {
    var download by mutableStateOf<EngineDownload>(EngineDownload.Done)
    setKineticContent {
      EngineInstallPanel(
        install = StockfishInstall.None,
        download = download,
        downloadSize = downloadSize(StockfishInstall.None),
        sizeOnDisk = Megabytes.of(0),
        onInstall = { requested += it },
        onUninstall = { uninstalls++ },
      )
    }
    waitUntilNodeExists(hasTestTag("engineInstallFull")).performClick()

    download = EngineDownload.Failed("x")

    assertTagShows("engineError", "Download failed")
    waitUntilNodeExists(hasTestTag("engineRetry")).performClick()
    requested shouldBe listOf(StockfishVariant.FULL, StockfishVariant.FULL)
  }
}
