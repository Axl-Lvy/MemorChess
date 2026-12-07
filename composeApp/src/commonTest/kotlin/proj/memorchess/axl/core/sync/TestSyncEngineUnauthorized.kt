package proj.memorchess.axl.core.sync

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import proj.memorchess.axl.core.auth.AccessToken
import proj.memorchess.axl.core.auth.Account
import proj.memorchess.axl.core.auth.AccountLinkClient
import proj.memorchess.axl.core.auth.OAuthLaunchResult
import proj.memorchess.axl.core.auth.OAuthTokenStore
import proj.memorchess.axl.core.auth.OidcClient
import proj.memorchess.axl.core.auth.OidcSignInController
import proj.memorchess.axl.core.auth.OidcTokenStore
import proj.memorchess.axl.core.auth.RefreshToken
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.test_util.TestSettings
import proj.memorchess.axl.test_util.testSyncApplier
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.START

/** Verifies that the sync cycle gets a new access token after the server refuses one. */
class TestSyncEngineUnauthorized {

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private val emptyPullBody =
    """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":null,"pageToken":"tok-1","nodes":[],"edges":[],"settings":[]}"""

  private val emptyPushBody = """{"serverTime":"2026-01-01T00:00:00Z","revision":1,"rejected":[]}"""

  private val refreshedBody = """{"access_token":"new","refresh_token":"ref-2","expires_in":3600}"""

  private var refreshes = 0

  private val database = InMemoryDatabaseQueryManager()

  private val tokenStore =
    OidcTokenStore(TestSettings()).apply {
      save(AccessToken("old"), RefreshToken("ref"), now + 1.hours, Account("user-1", null))
    }

  private fun MockRequestHandleScope.json(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
  ) =
    respond(
      content = ByteReadChannel(body),
      status = status,
      headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )

  /**
   * The issuer and the sync server in one engine. The sync server answers 401 to [refusedMethod]
   * while the request carries the old token. The issuer answers a refresh with [refreshStatus].
   */
  private fun engine(refusedMethod: String, refreshStatus: HttpStatusCode = HttpStatusCode.OK) =
    MockEngine { request ->
      when {
        request.url.encodedPath.endsWith("/oauth/token") -> {
          refreshes++
          if (refreshStatus == HttpStatusCode.OK) json(refreshedBody)
          else json("""{"error":"invalid_grant"}""", refreshStatus)
        }
        request.method.value == refusedMethod && request.bearer() == "old" ->
          respond(content = "", status = HttpStatusCode.Unauthorized)
        request.method.value == "PUT" ->
          respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        request.method.value == "GET" -> json(emptyPullBody)
        else -> json(emptyPushBody)
      }
    }

  private fun HttpRequestData.bearer(): String? =
    headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")

  private fun httpClient(engine: MockEngine) =
    HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }

  private fun controller(engine: MockEngine) =
    OidcSignInController(
      launch = { _, _, _ -> OAuthLaunchResult.Cancelled },
      oidcClient = OidcClient(httpClient(engine), issuer = "https://issuer.example"),
      tokenStore = tokenStore,
      explorerTokenStore = OAuthTokenStore(TestSettings()),
      linkClient = AccountLinkClient(httpClient(engine), issuer = "https://issuer.example"),
      redirectUri = "app.memorchess://oauth",
      clientId = "client-1",
      now = { now },
    )

  private suspend fun cycle(engine: MockEngine, jobStore: SyncJobStore): CycleOutcome =
    runSyncCycle(
      authProvider = controller(engine),
      database = database,
      applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined)),
      apiClient =
        SyncApiClient(
          HttpClient(engine) { install(ContentNegotiation) { json(SYNC_JSON) } },
          baseUrl = "https://issuer.example/v1",
        ),
      deviceIdentity = DeviceIdentity.ephemeral(),
      jobStore = jobStore,
    )

  private suspend fun queueAMove() {
    testTreeStore(database, CoroutineScope(Dispatchers.Unconfined))
      .addMove(
        from = START,
        move = "e4",
        to = AFTER_E4,
        marking = MoveMarking.TO_REMEMBER,
        fromDepth = 0,
      )
  }

  @Test
  fun `a 401 on push makes the next cycle refresh the token`() = runTest {
    queueAMove()
    val engine = engine(refusedMethod = "POST")
    val jobStore = SyncJobStore(TestSettings())

    cycle(engine, jobStore) shouldBe CycleOutcome.Transient
    refreshes shouldBe 0

    cycle(engine, jobStore) shouldBe CycleOutcome.Success
    refreshes shouldBe 1
    tokenStore.getAccessToken() shouldBe AccessToken("new")
  }

  @Test
  fun `a 401 on pull makes the next cycle refresh the token`() = runTest {
    val engine = engine(refusedMethod = "GET")
    val jobStore = SyncJobStore(TestSettings())

    cycle(engine, jobStore) shouldBe CycleOutcome.Transient
    refreshes shouldBe 0

    cycle(engine, jobStore) shouldBe CycleOutcome.Success
    refreshes shouldBe 1
  }

  @Test
  fun `a 401 on register makes the next cycle refresh the token`() = runTest {
    val engine = engine(refusedMethod = "PUT")
    val jobStore = SyncJobStore(TestSettings())

    cycle(engine, jobStore) shouldBe CycleOutcome.Transient
    refreshes shouldBe 0

    cycle(engine, jobStore) shouldBe CycleOutcome.Success
    refreshes shouldBe 1
  }

  @Test
  fun `a rejected refresh after a 401 signs the device out`() = runTest {
    val engine = engine(refusedMethod = "GET", refreshStatus = HttpStatusCode.BadRequest)
    val jobStore = SyncJobStore(TestSettings())
    cycle(engine, jobStore) shouldBe CycleOutcome.Transient

    val outcome = cycle(engine, jobStore)

    outcome shouldBe CycleOutcome.PausedNoAuth
    tokenStore.currentAccount.value.shouldBeNull()
  }

  @Test
  fun `a cycle without a 401 does not refresh a token far from expiry`() = runTest {
    val engine = engine(refusedMethod = "NONE")
    val jobStore = SyncJobStore(TestSettings())

    cycle(engine, jobStore) shouldBe CycleOutcome.Success
    cycle(engine, jobStore) shouldBe CycleOutcome.Success

    refreshes shouldBe 0
  }
}
