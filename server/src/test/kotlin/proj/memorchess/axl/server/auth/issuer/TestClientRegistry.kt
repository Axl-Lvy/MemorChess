package proj.memorchess.axl.server.auth.issuer

import io.kotest.matchers.shouldBe
import kotlin.test.Test

class TestClientRegistry {

  private val registry = ClientRegistry("https://memorchess.example/")

  private fun accepts(client: String, redirect: String): Boolean =
    registry.find(ClientId(client))?.redirectUris?.contains(RedirectUri(redirect)) == true

  @Test
  fun `android accepts release and debug schemes, not benchmark`() {
    accepts("memorchess-android", "app.memorchess://oauth") shouldBe true
    accepts("memorchess-android", "app.memorchess.debug://oauth") shouldBe true
    accepts("memorchess-android", "app.memorchess.benchmark://oauth") shouldBe false
  }

  @Test
  fun `ios accepts its scheme only`() {
    accepts("memorchess-ios", "app.memorchess://oauth") shouldBe true
    accepts("memorchess-ios", "app.memorchess.debug://oauth") shouldBe false
  }

  @Test
  fun `desktop accepts the loopback callback`() {
    accepts("memorchess-desktop", "http://127.0.0.1:9009/callback") shouldBe true
  }

  @Test
  fun `web redirect is under the issuer`() {
    accepts("memorchess-web", "https://memorchess.example/sync-oauth-callback") shouldBe true
    accepts("memorchess-web", "https://evil.example/sync-oauth-callback") shouldBe false
  }

  @Test
  fun `redirect uris match exactly`() {
    accepts("memorchess-desktop", "http://127.0.0.1:9010/callback") shouldBe false
    accepts("memorchess-desktop", "http://127.0.0.1:9009/callback/") shouldBe false
    accepts("memorchess-desktop", "http://localhost:9009/callback") shouldBe false
    accepts("memorchess-android", "APP.MEMORCHESS://oauth") shouldBe false
  }

  @Test
  fun `a redirect uri of one client is refused for another`() {
    accepts("memorchess-web", "http://127.0.0.1:9009/callback") shouldBe false
  }

  @Test
  fun `unknown client is not found`() {
    registry.find(ClientId("unknown-app")) shouldBe null
  }
}
