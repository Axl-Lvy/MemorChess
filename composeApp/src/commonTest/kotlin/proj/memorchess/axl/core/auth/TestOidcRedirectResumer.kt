package proj.memorchess.axl.core.auth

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
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.sync_link_failed
import memorchess.composeapp.generated.resources.sync_sign_in_failed
import proj.memorchess.axl.test_util.TestSettings

class TestOidcRedirectResumer {

  @Test
  fun pathNotMatchingRedirectPathIsNotACallback() {
    val decision =
      decideOidcRedirectExchange(
        currentPath = "/",
        redirectPath = "/sync-oauth-callback",
        queryParams = emptyMap(),
        pending = null,
      )

    decision shouldBe OidcRedirectDecision.NotACallback
  }

  @Test
  fun matchingStateWithPendingRecordYieldsExchange() {
    val pending = PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = "#settings")

    val decision =
      decideOidcRedirectExchange(
        currentPath = "/sync-oauth-callback",
        redirectPath = "/sync-oauth-callback",
        queryParams = mapOf("code" to "abc", "state" to "s1"),
        pending = pending,
      )

    decision shouldBe
      OidcRedirectDecision.Callback(
        cleanedUrl = "/#settings",
        exchange = PendingExchange(code = "abc", codeVerifier = "v1"),
      )
  }

  @Test
  fun stateMismatchYieldsNoExchangeButStillCleansUrl() {
    val pending =
      PendingOidcRedirect(state = "expected", codeVerifier = "v1", returnHash = "#settings")

    val decision =
      decideOidcRedirectExchange(
        currentPath = "/sync-oauth-callback",
        redirectPath = "/sync-oauth-callback",
        queryParams = mapOf("code" to "abc", "state" to "different"),
        pending = pending,
      )

    decision shouldBe OidcRedirectDecision.Callback(cleanedUrl = "/#settings", exchange = null)
  }

  @Test
  fun noPendingRecordYieldsNoExchange() {
    val decision =
      decideOidcRedirectExchange(
        currentPath = "/sync-oauth-callback",
        redirectPath = "/sync-oauth-callback",
        queryParams = mapOf("code" to "abc", "state" to "s1"),
        pending = null,
      )

    decision shouldBe OidcRedirectDecision.Callback(cleanedUrl = "/", exchange = null)
  }

  @Test
  fun idpErrorResponseYieldsNoExchangeEvenWithMatchingState() {
    val pending = PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = "#settings")

    val decision =
      decideOidcRedirectExchange(
        currentPath = "/sync-oauth-callback",
        redirectPath = "/sync-oauth-callback",
        queryParams = mapOf("error" to "access_denied", "state" to "s1"),
        pending = pending,
      )

    decision shouldBe OidcRedirectDecision.Callback(cleanedUrl = "/#settings", exchange = null)
  }

  @Test
  fun missingCodeYieldsNoExchange() {
    val pending = PendingOidcRedirect(state = "s1", codeVerifier = "v1", returnHash = "#settings")

    val decision =
      decideOidcRedirectExchange(
        currentPath = "/sync-oauth-callback",
        redirectPath = "/sync-oauth-callback",
        queryParams = mapOf("state" to "s1"),
        pending = pending,
      )

    decision shouldBe OidcRedirectDecision.Callback(cleanedUrl = "/#settings", exchange = null)
  }

  private fun httpClient(engine: MockEngine): HttpClient =
    HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }

  @Test
  fun successfulExchangePersistsTokensAndReportsSuccess() = runTest {
    val engine = MockEngine { _ ->
      respond(
        content =
          ByteReadChannel(
            """{"access_token":"tok-xyz","refresh_token":"ref-abc","expires_in":3600}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }
    val tokenStore = OidcTokenStore(TestSettings())

    val result =
      exchangeOidcRedirectCode(
        oidcClient = OidcClient(httpClient(engine), issuer = "https://issuer.example"),
        tokenStore = tokenStore,
        explorerTokenStore = OAuthTokenStore(TestSettings()),
        clientId = "client-1",
        redirectUri = "https://app.example/sync-oauth-callback",
        exchange = PendingExchange(code = "abc", codeVerifier = "v1"),
      )

    tokenStore.getAccessToken() shouldBe AccessToken("tok-xyz")
    result shouldBe SignInResult.Success
  }

  @Test
  fun `a lichess redirect sign-in also signs in the explorer`() = runTest {
    val idToken =
      "eyJhbGciOiJub25lIn0." + "eyJzdWIiOiJ1c2VyLTEiLCJuYW1lIjoiTWFnbnVzRmFuIn0." + "sig"
    val engine = MockEngine { _ ->
      respond(
        content =
          ByteReadChannel(
            """{"access_token":"tok","expires_in":3600,"id_token":"$idToken","upstream_access_token":"lio_abc","upstream_provider":"lichess"}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }
    val explorer = OAuthTokenStore(TestSettings())

    val result =
      exchangeOidcRedirectCode(
        oidcClient = OidcClient(httpClient(engine), issuer = "https://issuer.example"),
        tokenStore = OidcTokenStore(TestSettings()),
        explorerTokenStore = explorer,
        clientId = "client-1",
        redirectUri = "https://app.example/sync-oauth-callback",
        exchange = PendingExchange(code = "abc", codeVerifier = "v1"),
      )

    explorer.account.value shouldBe LichessAccount(LichessToken("lio_abc"), "MagnusFan")
  }

  @Test
  fun rejectedExchangeReportsAFailure() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.BadRequest) }
    val tokenStore = OidcTokenStore(TestSettings())

    val result =
      exchangeOidcRedirectCode(
        oidcClient = OidcClient(httpClient(engine), issuer = "https://issuer.example"),
        tokenStore = tokenStore,
        explorerTokenStore = OAuthTokenStore(TestSettings()),
        clientId = "client-1",
        redirectUri = "https://app.example/sync-oauth-callback",
        exchange = PendingExchange(code = "abc", codeVerifier = "v1"),
      )

    tokenStore.getAccessToken() shouldBe null
    result.shouldBeInstanceOf<SignInResult.Failed>()
  }

  @Test
  fun errorExchangeReportsAFailure() = runTest {
    val engine = MockEngine { _ ->
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }
    val tokenStore = OidcTokenStore(TestSettings())

    val result =
      exchangeOidcRedirectCode(
        oidcClient = OidcClient(httpClient(engine), issuer = "https://issuer.example"),
        tokenStore = tokenStore,
        explorerTokenStore = OAuthTokenStore(TestSettings()),
        clientId = "client-1",
        redirectUri = "https://app.example/sync-oauth-callback",
        exchange = PendingExchange(code = "abc", codeVerifier = "v1"),
      )

    result.shouldBeInstanceOf<SignInResult.Failed>()
  }

  @Test
  fun `a link callback carries its purpose to the exchange`() {
    val pending = PendingOidcRedirect("s1", "v1", "#settings", purpose = OidcRedirectPurpose.LINK)

    val decision =
      decideOidcRedirectExchange(
        currentPath = "/sync-oauth-callback",
        redirectPath = "/sync-oauth-callback",
        queryParams = mapOf("code" to "abc", "state" to "s1"),
        pending = pending,
      )

    decision shouldBe
      OidcRedirectDecision.Callback(
        cleanedUrl = "/#settings",
        exchange = PendingExchange("abc", "v1", OidcRedirectPurpose.LINK),
      )
  }

  @Test
  fun `a link redirect exchange keeps the stored tokens`() = runTest {
    val idToken =
      "eyJhbGciOiJub25lIn0." + "eyJzdWIiOiJ1c2VyLTEiLCJuYW1lIjoiTWFnbnVzRmFuIn0." + "sig"
    val engine = MockEngine { _ ->
      respond(
        content =
          ByteReadChannel(
            """{"access_token":"tok-link","expires_in":3600,"id_token":"$idToken","upstream_access_token":"lio_abc","upstream_provider":"lichess"}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }
    val tokenStore = OidcTokenStore(TestSettings())
    tokenStore.save(
      AccessToken("tok-mine"),
      RefreshToken("ref-mine"),
      kotlin.time.Instant.parse("2100-01-01T00:00:00Z"),
      Account("u1", "Ann"),
    )
    val explorer = OAuthTokenStore(TestSettings())

    val result =
      exchangeOidcRedirectCode(
        oidcClient = OidcClient(httpClient(engine), issuer = "https://issuer.example"),
        tokenStore = tokenStore,
        explorerTokenStore = explorer,
        clientId = "client-1",
        redirectUri = "https://app.example/sync-oauth-callback",
        exchange = PendingExchange("abc", "v1", OidcRedirectPurpose.LINK),
      )

    tokenStore.getAccessToken() shouldBe AccessToken("tok-mine")
    tokenStore.getRefreshToken() shouldBe RefreshToken("ref-mine")
    tokenStore.currentAccount.value shouldBe Account("u1", "Ann")
    explorer.account.value shouldBe LichessAccount(LichessToken("lio_abc"), "MagnusFan")
    result shouldBe SignInResult.Success
  }

  private suspend fun refusedExchange(purpose: OidcRedirectPurpose): SignInResult =
    exchangeOidcRedirectCode(
      oidcClient =
        OidcClient(
          httpClient(MockEngine { _ -> respond(content = "", status = HttpStatusCode.BadRequest) }),
          issuer = "https://issuer.example",
        ),
      tokenStore = OidcTokenStore(TestSettings()),
      explorerTokenStore = OAuthTokenStore(TestSettings()),
      clientId = "client-1",
      redirectUri = "https://app.example/sync-oauth-callback",
      exchange = PendingExchange("abc", "v1", purpose),
    )

  @Test
  fun `a refused link redirect reports the link failure`() = runTest {
    refusedExchange(OidcRedirectPurpose.LINK) shouldBe
      SignInResult.Failed(Res.string.sync_link_failed, "rejected")
  }

  @Test
  fun `a refused sign-in redirect reports the sign-in failure`() = runTest {
    refusedExchange(OidcRedirectPurpose.SIGN_IN) shouldBe
      SignInResult.Failed(Res.string.sync_sign_in_failed, "rejected")
  }
}
