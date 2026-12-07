package proj.memorchess.axl.core.auth

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.test_util.TestSettings

class TestPendingOidcRedirectStore {

  @Test
  fun saveThenLoadRoundTrips() {
    val store = PendingOidcRedirectStore(TestSettings())

    store.save(PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = "#settings"))

    store.load() shouldBe
      PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = "#settings")
  }

  @Test
  fun loadWithNothingStoredReturnsNull() {
    val store = PendingOidcRedirectStore(TestSettings())

    store.load() shouldBe null
  }

  @Test
  fun saveOverwritesAnEarlierAbandonedAttempt() {
    val store = PendingOidcRedirectStore(TestSettings())
    store.save(PendingOidcRedirect(state = "old", codeVerifier = "old-v", returnHash = "#old"))

    store.save(PendingOidcRedirect(state = "new", codeVerifier = "new-v", returnHash = "#new"))

    store.load() shouldBe
      PendingOidcRedirect(state = "new", codeVerifier = "new-v", returnHash = "#new")
  }

  @Test
  fun clearRemovesTheRecord() {
    val store = PendingOidcRedirectStore(TestSettings())
    store.save(PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = "#settings"))

    store.clear()

    store.load() shouldBe null
  }

  @Test
  fun emptyReturnHashRoundTrips() {
    val store = PendingOidcRedirectStore(TestSettings())

    store.save(PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = ""))

    store.load() shouldBe PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = "")
  }

  @Test
  fun `a link record round-trips its purpose`() {
    val store = PendingOidcRedirectStore(TestSettings())
    val record = PendingOidcRedirect("s1", "v1", "#settings", purpose = OidcRedirectPurpose.LINK)

    store.save(record)

    store.load() shouldBe record
  }

  @Test
  fun `a pending record without a purpose reads as a sign-in`() {
    val settings = TestSettings()
    settings.putString("sync.oidc.pending.state", "s1")
    settings.putString("sync.oidc.pending.verifier", "v1")
    settings.putString("sync.oidc.pending.return_hash", "#settings")

    PendingOidcRedirectStore(settings).load()!!.purpose shouldBe OidcRedirectPurpose.SIGN_IN
  }

  @Test
  fun `clear removes the purpose too`() {
    val settings = TestSettings()
    val store = PendingOidcRedirectStore(settings)
    store.save(PendingOidcRedirect("s1", "v1", "", purpose = OidcRedirectPurpose.LINK))
    store.clear()

    store.save(PendingOidcRedirect("s2", "v2", ""))

    store.load()!!.purpose shouldBe OidcRedirectPurpose.SIGN_IN
  }
}
