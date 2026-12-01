package proj.memorchess.axl.core.auth

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class TestRedirectScheme {

  @Test
  fun releasePackageKeepsTheHistoricScheme() {
    redirectUriFor("proj.memorchess.axl") shouldBe "app.memorchess://oauth"
  }

  @Test
  fun debugPackageGetsItsOwnScheme() {
    redirectUriFor("proj.memorchess.axl.debug") shouldBe "app.memorchess.debug://oauth"
  }

  @Test
  fun benchmarkPackageGetsItsOwnScheme() {
    redirectUriFor("proj.memorchess.axl.benchmark") shouldBe "app.memorchess.benchmark://oauth"
  }

  @Test
  fun anUnknownPackageIsRejected() {
    shouldThrow<IllegalArgumentException> { redirectUriFor("com.other") }
  }

  @Test
  fun aPackageThatOnlySharesThePrefixIsRejected() {
    shouldThrow<IllegalArgumentException> { redirectUriFor("proj.memorchess.axlother") }
  }
}
