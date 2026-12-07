package proj.memorchess.axl.core.auth

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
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
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import proj.memorchess.axl.test_util.TestSettings

class TestOidcSignInController {

  private val tokenJson =
    """{"access_token":"tok-xyz","refresh_token":"ref-abc","expires_in":3600}"""

  private fun successEngine() = MockEngine { _ ->
    respond(
      content = ByteReadChannel(tokenJson),
      status = HttpStatusCode.OK,
      headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )
  }

  private fun httpClient(engine: MockEngine): HttpClient =
    HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }

  private fun controllerWith(
    engine: MockEngine,
    launch: suspend (String, String, String) -> OAuthLaunchResult = { _, _, _ ->
      OAuthLaunchResult.Ok("code-abc")
    },
    tokenStore: OidcTokenStore = OidcTokenStore(TestSettings()),
    explorerTokenStore: OAuthTokenStore = OAuthTokenStore(TestSettings()),
    now: () -> Instant = { Instant.parse("2026-01-01T00:00:00Z") },
  ) =
    OidcSignInController(
      launch = launch,
      oidcClient = OidcClient(httpClient(engine), issuer = "https://issuer.example"),
      tokenStore = tokenStore,
      explorerTokenStore = explorerTokenStore,
      linkClient = AccountLinkClient(httpClient(engine), issuer = "https://issuer.example"),
      redirectUri = "app.memorchess://oauth",
      clientId = "client-1",
      now = now,
    ) to tokenStore

  private fun engineAnswering(body: String) = MockEngine { _ ->
    respond(
      content = ByteReadChannel(body),
      status = HttpStatusCode.OK,
      headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )
  }

  @Test
  fun `a lichess sign-in also signs in the explorer with the lichess username`() = runTest {
    val explorer = OAuthTokenStore(TestSettings())
    val idToken =
      "eyJhbGciOiJub25lIn0." + "eyJzdWIiOiJ1c2VyLTEiLCJuYW1lIjoiTWFnbnVzRmFuIn0." + "sig"
    val engine =
      engineAnswering(
        """{"access_token":"tok","refresh_token":"ref","expires_in":3600,"id_token":"$idToken","upstream_access_token":"lio_abc","upstream_provider":"lichess"}""",
      )
    val (controller, _) = controllerWith(engine, explorerTokenStore = explorer)

    controller.signIn() shouldBe SignInResult.Success

    explorer.account.value shouldBe LichessAccount(LichessToken("lio_abc"), "MagnusFan")
  }

  @Test
  fun `a sign-in without a lichess token keeps the explorer sign-in`() = runTest {
    val explorer = OAuthTokenStore(TestSettings())
    explorer.save(LichessToken("existing"), "Someone")
    val (controller, _) = controllerWith(successEngine(), explorerTokenStore = explorer)

    controller.signIn()

    explorer.account.value shouldBe LichessAccount(LichessToken("existing"), "Someone")
  }

  @Test
  fun successPersistsSession() = runTest {
    val (controller, tokenStore) = controllerWith(successEngine())

    val result = controller.signIn()

    result shouldBe SignInResult.Success
    tokenStore.getAccessToken() shouldBe AccessToken("tok-xyz")
    tokenStore.getRefreshToken() shouldBe RefreshToken("ref-abc")
  }

  @Test
  fun cancelledLaunchYieldsCancelled() = runTest {
    val (controller, tokenStore) =
      controllerWith(successEngine(), launch = { _, _, _ -> OAuthLaunchResult.Cancelled })

    val result = controller.signIn()

    result shouldBe SignInResult.Cancelled
    tokenStore.getAccessToken() shouldBe null
  }

  @Test
  fun everyLaunchErrorSurfacesFailed() = runTest {
    for (error in OAuthLaunchError.entries) {
      val (controller, tokenStore) =
        controllerWith(successEngine(), launch = { _, _, _ -> OAuthLaunchResult.Error(error) })

      val result = controller.signIn()

      result.shouldBeInstanceOf<SignInResult.Failed>()
      tokenStore.getAccessToken() shouldBe null
    }
  }

  @Test
  fun tokenExchangeRejectionSurfacesFailed() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.BadRequest) }
    val (controller, tokenStore) = controllerWith(engine)

    val result = controller.signIn()

    result.shouldBeInstanceOf<SignInResult.Failed>()
    tokenStore.getAccessToken() shouldBe null
  }

  @Test
  fun signOutClearsStore() {
    val tokenStore = OidcTokenStore(TestSettings())
    tokenStore.save(
      AccessToken("tok-1"),
      RefreshToken("ref-1"),
      Instant.parse("2026-01-01T00:00:00Z"),
      Account("user-1", null),
    )
    val (controller, _) = controllerWith(successEngine(), tokenStore = tokenStore)

    controller.signOut()

    tokenStore.getAccessToken() shouldBe null
  }

  @Test
  fun accessTokenWithNoStoredSessionReturnsSignedOut() = runTest {
    val (controller, _) = controllerWith(successEngine())

    controller.accessToken() shouldBe TokenResult.SignedOut
  }

  @Test
  fun accessTokenWithTimeRemainingReturnsStoredTokenWithoutRefreshing() = runTest {
    var refreshCalls = 0
    val engine = MockEngine { _ ->
      refreshCalls++
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }
    val tokenStore = OidcTokenStore(TestSettings())
    val fixedNow = Instant.parse("2026-01-01T00:00:00Z")
    tokenStore.save(
      AccessToken("tok-1"),
      RefreshToken("ref-1"),
      fixedNow + 3600.seconds,
      Account("user-1", null),
    )
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { fixedNow })

    val result = controller.accessToken()

    result shouldBe TokenResult.Ok(AccessToken("tok-1"))
    refreshCalls shouldBe 0
  }

  @Test
  fun accessTokenWithinBufferOfExpiryRefreshes() = runTest {
    val engine = MockEngine { _ ->
      respond(
        content =
          ByteReadChannel(
            """{"access_token":"tok-refreshed","refresh_token":"ref-new","expires_in":3600}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }
    val tokenStore = OidcTokenStore(TestSettings())
    val fixedNow = Instant.parse("2026-01-01T00:00:00Z")
    // 30s left, inside the 60s buffer.
    tokenStore.save(
      AccessToken("tok-1"),
      RefreshToken("ref-1"),
      fixedNow + 30.seconds,
      Account("user-1", null),
    )
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { fixedNow })

    val result = controller.accessToken()

    result shouldBe TokenResult.Ok(AccessToken("tok-refreshed"))
    tokenStore.getAccessToken() shouldBe AccessToken("tok-refreshed")
    tokenStore.getRefreshToken() shouldBe RefreshToken("ref-new")
  }

  @Test
  fun accessTokenExactlyAtBufferBoundaryRefreshes() = runTest {
    val engine = MockEngine { _ ->
      respond(
        content = ByteReadChannel("""{"access_token":"tok-refreshed","expires_in":3600}"""),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }
    val tokenStore = OidcTokenStore(TestSettings())
    val fixedNow = Instant.parse("2026-01-01T00:00:00Z")
    // Exactly 60s left: the buffer boundary itself must still refresh (not "more than" 60s).
    tokenStore.save(
      AccessToken("tok-1"),
      RefreshToken("ref-1"),
      fixedNow + 60.seconds,
      Account("user-1", null),
    )
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { fixedNow })

    controller.accessToken() shouldBe TokenResult.Ok(AccessToken("tok-refreshed"))
  }

  @Test
  fun accessTokenOneSecondOutsideBufferDoesNotRefresh() = runTest {
    var refreshCalls = 0
    val engine = MockEngine { _ ->
      refreshCalls++
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }
    val tokenStore = OidcTokenStore(TestSettings())
    val fixedNow = Instant.parse("2026-01-01T00:00:00Z")
    tokenStore.save(
      AccessToken("tok-1"),
      RefreshToken("ref-1"),
      fixedNow + 61.seconds,
      Account("user-1", null),
    )
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { fixedNow })

    controller.accessToken() shouldBe TokenResult.Ok(AccessToken("tok-1"))
    refreshCalls shouldBe 0
  }

  @Test
  fun transientRefreshFailureKeepsSession() = runTest {
    val engine = MockEngine { _ ->
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }
    val tokenStore = OidcTokenStore(TestSettings())
    val fixedNow = Instant.parse("2026-01-01T00:00:00Z")
    tokenStore.save(AccessToken("tok-1"), RefreshToken("ref-1"), fixedNow, Account("user-1", null))
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { fixedNow })

    val result = controller.accessToken()

    result shouldBe TokenResult.Failed.Transient
    tokenStore.getRefreshToken() shouldBe RefreshToken("ref-1")
    tokenStore.currentAccount.value shouldBe Account("user-1", null)
  }

  @Test
  fun terminalRefreshFailureClearsSession() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.BadRequest) }
    val tokenStore = OidcTokenStore(TestSettings())
    val fixedNow = Instant.parse("2026-01-01T00:00:00Z")
    tokenStore.save(AccessToken("tok-1"), RefreshToken("ref-1"), fixedNow, Account("user-1", null))
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { fixedNow })

    val result = controller.accessToken()

    result shouldBe TokenResult.Failed.Terminal
    tokenStore.getAccessToken() shouldBe null
    tokenStore.currentAccount.value shouldBe null
  }

  @Test
  fun refreshWithNoRefreshTokenIsTerminal() = runTest {
    var calls = 0
    val engine = MockEngine { _ ->
      calls++
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }
    val tokenStore = OidcTokenStore(TestSettings())
    val fixedNow = Instant.parse("2026-01-01T00:00:00Z")
    // A stored access token but no refresh token at all (e.g. the issuer never granted offline
    // access): expired means there is nothing left to try.
    tokenStore.save(AccessToken("tok-1"), null, fixedNow, Account("user-1", null))
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { fixedNow })

    val result = controller.accessToken()

    result shouldBe TokenResult.Failed.Terminal
    calls shouldBe 0
  }

  @Test
  fun `markAccessTokenRejected makes accessToken refresh before expiry`() = runTest {
    var refreshes = 0
    val engine = MockEngine { _ ->
      refreshes++
      respond(
        content =
          ByteReadChannel(
            """{"access_token":"tok-new","refresh_token":"ref-2","expires_in":3600}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }
    val now = Instant.parse("2026-01-01T00:00:00Z")
    val tokenStore = OidcTokenStore(TestSettings())
    tokenStore.save(AccessToken("tok-old"), RefreshToken("ref-1"), now + 3600.seconds, null)
    val (controller, _) = controllerWith(engine, tokenStore = tokenStore, now = { now })

    controller.markAccessTokenRejected()
    val result = controller.accessToken()

    result shouldBe TokenResult.Ok(AccessToken("tok-new"))
    refreshes shouldBe 1
  }

  @Test
  fun `markAccessTokenRejected while signed out keeps the device signed out`() = runTest {
    val (controller, tokenStore) = controllerWith(successEngine())

    controller.markAccessTokenRejected()

    controller.accessToken() shouldBe TokenResult.SignedOut
    tokenStore.getExpiresAt() shouldBe null
  }

  private val linkIdToken =
    "eyJhbGciOiJub25lIn0." + "eyJzdWIiOiJ1c2VyLTEiLCJuYW1lIjoiTWFnbnVzRmFuIn0." + "sig"

  /** The issuer of a link: a ticket from `/oauth/link`, then a token answer without refresh. */
  private fun linkEngine(tokenBody: String, ticketStatus: HttpStatusCode = HttpStatusCode.OK) =
    MockEngine { request ->
      val ticket = request.url.encodedPath.endsWith("/oauth/link")
      respond(
        content = ByteReadChannel(if (ticket) """{"link_ticket":"t-1"}""" else tokenBody),
        status = if (ticket) ticketStatus else HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

  private fun signedInStore(): OidcTokenStore =
    OidcTokenStore(TestSettings()).apply {
      save(
        AccessToken("tok-mine"),
        RefreshToken("ref-mine"),
        Instant.parse("2026-01-01T01:00:00Z"),
        Account("u1", "Ann"),
      )
    }

  @Test
  fun `linkSignIn keeps the current session`() = runTest {
    var launched: String? = null
    val tokenStore = signedInStore()
    val engine =
      linkEngine("""{"access_token":"tok-link","expires_in":3600,"id_token":"$linkIdToken"}""")
    val (controller, _) =
      controllerWith(
        engine,
        launch = { url, _, _ ->
          launched = url
          OAuthLaunchResult.Ok("code-abc")
        },
        tokenStore = tokenStore,
      )

    val result = controller.linkSignIn()

    result shouldBe SignInResult.Success
    launched!! shouldContain "link_ticket=t-1"
    tokenStore.getAccessToken() shouldBe AccessToken("tok-mine")
    tokenStore.getRefreshToken() shouldBe RefreshToken("ref-mine")
    tokenStore.currentAccount.value shouldBe Account("u1", "Ann")
  }

  @Test
  fun `a lichess link signs the explorer in`() = runTest {
    val explorer = OAuthTokenStore(TestSettings())
    val engine =
      linkEngine(
        """{"access_token":"tok-link","expires_in":3600,"id_token":"$linkIdToken","upstream_access_token":"lio_abc","upstream_provider":"lichess"}""",
      )
    val (controller, _) =
      controllerWith(engine, tokenStore = signedInStore(), explorerTokenStore = explorer)

    controller.linkSignIn() shouldBe SignInResult.Success

    explorer.account.value shouldBe LichessAccount(LichessToken("lio_abc"), "MagnusFan")
  }

  @Test
  fun `linkSignIn fails without a ticket`() = runTest {
    var launched = false
    val engine = linkEngine("{}", ticketStatus = HttpStatusCode.InternalServerError)
    val (controller, _) =
      controllerWith(
        engine,
        launch = { _, _, _ ->
          launched = true
          OAuthLaunchResult.Ok("code-abc")
        },
        tokenStore = signedInStore(),
      )

    val result = controller.linkSignIn()

    result.shouldBeInstanceOf<SignInResult.Failed>()
    launched shouldBe false
  }

  @Test
  fun `linkSignIn while signed out fails without launching`() = runTest {
    var launched = false
    val (controller, _) =
      controllerWith(
        linkEngine("{}"),
        launch = { _, _, _ ->
          launched = true
          OAuthLaunchResult.Ok("code-abc")
        },
      )

    controller.linkSignIn().shouldBeInstanceOf<SignInResult.Failed>()

    launched shouldBe false
  }

  @Test
  fun `a cancelled link keeps the session and reports cancelled`() = runTest {
    val tokenStore = signedInStore()
    val (controller, _) =
      controllerWith(
        linkEngine("{}"),
        launch = { _, _, _ -> OAuthLaunchResult.Cancelled },
        tokenStore = tokenStore,
      )

    controller.linkSignIn() shouldBe SignInResult.Cancelled

    tokenStore.getAccessToken() shouldBe AccessToken("tok-mine")
  }
}
