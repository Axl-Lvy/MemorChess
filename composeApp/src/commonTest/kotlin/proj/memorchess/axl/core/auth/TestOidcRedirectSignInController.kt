package proj.memorchess.axl.core.auth

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import proj.memorchess.axl.test_util.TestSettings

class TestOidcRedirectSignInController {

  private fun httpClient(): HttpClient =
    HttpClient(MockEngine { respond(content = "", status = HttpStatusCode.InternalServerError) }) {
      install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

  @Test
  fun signInPersistsPendingRecordAndNavigatesButNeverReturns() = runTest {
    val pendingStore = PendingOidcRedirectStore(TestSettings())
    // The PKCE digest is async on wasmJs and never reaches the virtual scheduler, so the wait uses
    // real time.
    val navigatedTo = CompletableDeferred<String>()
    val delegate =
      OidcSignInController(
        launch = { _, _, _ -> error("popup launch must never be called on wasmJs") },
        oidcClient = OidcClient(httpClient(), issuer = "https://issuer.example"),
        explorerTokenStore = OAuthTokenStore(TestSettings()),
        tokenStore = OidcTokenStore(TestSettings()),
        linkClient = AccountLinkClient(httpClient(), issuer = "https://issuer.example"),
        redirectUri = "https://app.example/sync-oauth-callback",
        clientId = "client-1",
      )
    val controller =
      OidcRedirectSignInController(
        delegate = delegate,
        oidcClient = OidcClient(httpClient(), issuer = "https://issuer.example"),
        pendingStore = pendingStore,
        linkClient = AccountLinkClient(httpClient(), issuer = "https://issuer.example"),
        redirectUri = "https://app.example/sync-oauth-callback",
        clientId = "client-1",
        navigate = { navigatedTo.complete(it) },
        currentHash = { "#settings" },
      )

    val job = launch { controller.signIn() }
    val url =
      withContext(Dispatchers.Default.limitedParallelism(1)) {
        withTimeout(5.seconds) { navigatedTo.await() }
      }

    url shouldContain "https://issuer.example/oauth/authorize"
    val pending = pendingStore.load()
    pending shouldNotBe null
    pending!!.returnHash shouldBe "#settings"
    job.cancel()
  }

  @Test
  fun signOutDelegatesToWrappedController() {
    val tokenStore = OidcTokenStore(TestSettings())
    tokenStore.save(
      AccessToken("tok-1"),
      RefreshToken("ref-1"),
      Instant.parse("2026-01-01T00:00:00Z"),
      Account("u1", null),
    )
    val delegate =
      OidcSignInController(
        launch = { _, _, _ -> error("must not be called") },
        oidcClient = OidcClient(httpClient(), issuer = "https://issuer.example"),
        explorerTokenStore = OAuthTokenStore(TestSettings()),
        tokenStore = tokenStore,
        linkClient = AccountLinkClient(httpClient(), issuer = "https://issuer.example"),
        redirectUri = "https://app.example/sync-oauth-callback",
        clientId = "client-1",
      )
    val controller =
      OidcRedirectSignInController(
        delegate = delegate,
        oidcClient = OidcClient(httpClient(), issuer = "https://issuer.example"),
        pendingStore = PendingOidcRedirectStore(TestSettings()),
        linkClient = AccountLinkClient(httpClient(), issuer = "https://issuer.example"),
        redirectUri = "https://app.example/sync-oauth-callback",
        clientId = "client-1",
        navigate = {},
        currentHash = { "" },
      )

    controller.signOut()

    tokenStore.getAccessToken() shouldBe null
  }

  @Test
  fun `a redirect link saves its purpose`() = runTest {
    val pendingStore = PendingOidcRedirectStore(TestSettings())
    val navigatedTo = CompletableDeferred<String>()
    val ticketClient =
      HttpClient(
        MockEngine {
          respond(
            content = """{"link_ticket":"t-1"}""",
            status = HttpStatusCode.OK,
            headers = io.ktor.http.headersOf("Content-Type", "application/json"),
          )
        },
      ) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
      }
    val tokenStore = OidcTokenStore(TestSettings())
    tokenStore.save(
      AccessToken("tok-1"),
      RefreshToken("ref-1"),
      Instant.parse("2100-01-01T00:00:00Z"),
      Account("u1", null),
    )
    val linkClient = AccountLinkClient(ticketClient, issuer = "https://issuer.example")
    val delegate =
      OidcSignInController(
        launch = { _, _, _ -> error("popup launch must never be called on wasmJs") },
        oidcClient = OidcClient(httpClient(), issuer = "https://issuer.example"),
        explorerTokenStore = OAuthTokenStore(TestSettings()),
        tokenStore = tokenStore,
        linkClient = linkClient,
        redirectUri = "https://app.example/sync-oauth-callback",
        clientId = "client-1",
      )
    val controller =
      OidcRedirectSignInController(
        delegate = delegate,
        oidcClient = OidcClient(httpClient(), issuer = "https://issuer.example"),
        pendingStore = pendingStore,
        linkClient = linkClient,
        redirectUri = "https://app.example/sync-oauth-callback",
        clientId = "client-1",
        navigate = { navigatedTo.complete(it) },
        currentHash = { "#settings" },
      )

    val job = launch { controller.linkSignIn() }
    val url =
      withContext(Dispatchers.Default.limitedParallelism(1)) {
        withTimeout(5.seconds) { navigatedTo.await() }
      }

    url shouldContain "link_ticket=t-1"
    pendingStore.load()!!.purpose shouldBe OidcRedirectPurpose.LINK
    tokenStore.getAccessToken() shouldBe AccessToken("tok-1")
    job.cancel()
  }
}
