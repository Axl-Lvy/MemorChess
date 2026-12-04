package proj.memorchess.axl.core.update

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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import proj.memorchess.axl.test_util.TestSettings

class TestUpdateChecker {

  private val clock = FakeClock()
  private val github = FakeGithub()

  @Test
  fun aNullInstalledVersionIsUnsupportedAndSendsNoRequest() = runTest {
    val checker = checker(installed = null)

    checker.check(force = false) shouldBe UpdateCheck.Unsupported
    checker.check(force = true) shouldBe UpdateCheck.Unsupported

    github.requests shouldBe 0
  }

  @Test
  fun aNewerReleaseIsAvailableWithDialog() = runTest {
    github.tag = "v0.1.5"

    val result = checker().check(force = false)

    result.shouldBeInstanceOf<UpdateCheck.Available>()
    result.release.version shouldBe version("0.1.5")
    result.showDialog shouldBe true
  }

  @Test
  fun theSameVersionIsUpToDate() = runTest {
    github.tag = "v0.1.4"

    checker().check(force = false) shouldBe UpdateCheck.UpToDate
  }

  @Test
  fun anOlderReleaseIsUpToDate() = runTest {
    github.tag = "v0.1.3"

    checker().check(force = false) shouldBe UpdateCheck.UpToDate
  }

  @Test
  fun aCheckJustBeforeSixHoursIsThrottled() = runTest {
    val checker = checker()
    checker.check(force = false)
    clock.advance(6.hours - 1.seconds)

    checker.check(force = false) shouldBe UpdateCheck.Throttled

    github.requests shouldBe 1
  }

  @Test
  fun aCheckAtSixHoursSendsARequest() = runTest {
    val checker = checker()
    checker.check(force = false)
    clock.advance(6.hours)

    checker.check(force = false) shouldBe UpdateCheck.UpToDate

    github.requests shouldBe 2
  }

  @Test
  fun theThrottleSurvivesARestart() = runTest {
    checker().check(force = false)
    clock.advance(1.hours)

    checker().check(force = false) shouldBe UpdateCheck.Throttled

    github.requests shouldBe 1
  }

  @Test
  fun aNewerReleaseSurvivesARestartWithinTheThrottle() = runTest {
    github.tag = "v0.1.5"
    checker().check(force = false)
    clock.advance(1.hours)

    val result = checker().check(force = false)

    result.shouldBeInstanceOf<UpdateCheck.Available>()
    result.release.version shouldBe version("0.1.5")
    result.release.apkUrl shouldBe DownloadUrl("https://example.org/memorchess-0.1.5.apk")
    result.release.apkSizeBytes shouldBe 2048
    result.release.notes shouldBe "Notes"
    result.showDialog shouldBe true
    github.requests shouldBe 1
  }

  @Test
  fun aDismissedReleaseSurvivesARestartWithoutDialog() = runTest {
    github.tag = "v0.1.5"
    val first = checker()
    first.check(force = false)
    first.dismiss(version("0.1.5"))

    val result = checker().check(force = false)

    result.shouldBeInstanceOf<UpdateCheck.Available>()
    result.showDialog shouldBe false
  }

  @Test
  fun forceIgnoresTheThrottle() = runTest {
    val checker = checker()
    checker.check(force = false)

    checker.check(force = true) shouldBe UpdateCheck.UpToDate

    github.requests shouldBe 2
  }

  @Test
  fun aFailedRequestIsFailedAndDoesNotStartTheThrottle() = runTest {
    val checker = checker()
    github.status = HttpStatusCode.Forbidden

    checker.check(force = false) shouldBe UpdateCheck.Failed
    github.status = HttpStatusCode.OK
    checker.check(force = false) shouldBe UpdateCheck.UpToDate

    github.requests shouldBe 2
  }

  @Test
  fun aDismissedVersionHasNoDialog() = runTest {
    val checker = checker()
    github.tag = "v0.1.5"
    checker.dismiss(version("0.1.5"))

    val result = checker.check(force = true)

    result.shouldBeInstanceOf<UpdateCheck.Available>()
    result.showDialog shouldBe false
  }

  @Test
  fun aReleaseNewerThanTheDismissedOneHasADialog() = runTest {
    val checker = checker()
    checker.dismiss(version("0.1.5"))
    github.tag = "v0.1.6"

    val result = checker.check(force = true)

    result.shouldBeInstanceOf<UpdateCheck.Available>()
    result.showDialog shouldBe true
  }

  @Test
  fun aThrottledCheckWithALostReleaseIsThrottled() = runTest {
    github.tag = "v0.1.5"
    checker().check(force = false)
    settings.keys.filter { "release" in it }.forEach(settings::remove)
    clock.advance(1.hours)

    checker().check(force = false) shouldBe UpdateCheck.Throttled

    github.requests shouldBe 1
  }

  private val settings = TestSettings()

  private fun checker(installed: AppVersion? = version("0.1.4")) =
    UpdateChecker(installed, GithubReleaseClient(github.httpClient), settings, clock)

  private fun version(text: String) = AppVersion.parse(text)!!

  private class FakeClock : Clock {
    private var current = Instant.parse("2026-12-01T08:00:00Z")

    override fun now(): Instant = current

    fun advance(duration: Duration) {
      current += duration
    }
  }

  private class FakeGithub {
    var tag = "v0.1.4"
    var status = HttpStatusCode.OK
    var requests = 0

    val httpClient =
      HttpClient(
        MockEngine { _ ->
          requests++
          respond(
            content = releaseJson(tag),
            status = status,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
        },
      ) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
      }
  }
}
