package proj.memorchess.axl.core.update

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

class TestNoAppUpdatePlatform {

  private val release =
    AvailableRelease(
      version = AppVersion.parse("0.1.5")!!,
      notes = "",
      apkUrl = DownloadUrl("https://example.org/memorchess-0.1.5.apk"),
      apkSizeBytes = 1,
    )

  @Test
  fun neverInstallsPackages() {
    NoAppUpdatePlatform.installedVersion shouldBe null
    NoAppUpdatePlatform.canInstallPackages() shouldBe false
  }

  @Test
  fun aDownloadReportsNoProgress() = runTest {
    val progress = mutableListOf<Float>()

    NoAppUpdatePlatform.openInstallPermissionSettings()
    NoAppUpdatePlatform.downloadAndInstall(release) { progress += it }

    progress shouldBe emptyList()
  }
}
