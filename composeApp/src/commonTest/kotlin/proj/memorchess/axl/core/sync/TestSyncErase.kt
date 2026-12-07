package proj.memorchess.axl.core.sync

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.auth.AccessToken
import proj.memorchess.axl.core.auth.Account
import proj.memorchess.axl.core.auth.AuthProvider
import proj.memorchess.axl.core.auth.SignInResult
import proj.memorchess.axl.core.auth.TokenResult
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.test_util.TestSettings
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testSyncApplier
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4

/** Always returns the same [TokenResult]. */
private class FixedTokenAuthProvider(private val result: TokenResult) : AuthProvider {
  override val currentAccount: StateFlow<Account?> = MutableStateFlow(null)

  override suspend fun signIn(): SignInResult = error("not used")

  override fun signOut() = error("not used")

  override suspend fun accessToken(): TokenResult = result

  override fun markAccessTokenRejected() = Unit

  override suspend fun linkSignIn(): SignInResult = error("not used")
}

/** A database whose local wipe always fails. */
private class EraseFailingDatabase(delegate: DatabaseQueryManager) :
  DatabaseQueryManager by delegate {
  override suspend fun eraseAll() = error("disk full")
}

class TestSyncErase {

  private val origin = PositionKey.START_POSITION
  private val destination = AFTER_E4
  private val repertoireId = "italian-game"

  private fun jsonClient(engine: MockEngine): HttpClient =
    HttpClient(engine) { install(ContentNegotiation) { json(SYNC_JSON) } }

  private fun MockRequestHandleScope.jsonResponse(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
  ) =
    respond(
      content = ByteReadChannel(body),
      status = status,
      headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )

  private fun MockRequestHandleScope.noContent() =
    respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)

  private fun HttpRequestData.isErase() =
    method.value == "POST" && url.encodedPath == "/v1/me/erase"

  private fun HttpRequestData.textBody() = (body as TextContent).text

  /** Seeds one move, one repertoire and one tag, each leaving an outbox entry behind. */
  private suspend fun seed(
    database: InMemoryDatabaseQueryManager,
    identity: DeviceIdentity = DeviceIdentity.ephemeral(),
  ) {
    val scope = CoroutineScope(Dispatchers.Unconfined)
    val tagStore = testRepertoireTagStore(database, scope, identity)
    tagStore.register(repertoireId, "Italian Game", RepertoireColor.WHITE)
    testTreeStore(database, scope, identity)
      .addMove(
        from = origin,
        move = "e4",
        to = destination,
        marking = MoveMarking.TO_REMEMBER,
        fromDepth = 0,
      )
    tagStore.tag(origin, destination, repertoireId)
  }

  private suspend fun erase(
    database: InMemoryDatabaseQueryManager,
    token: TokenResult,
    engine: MockEngine,
    identity: DeviceIdentity = DeviceIdentity.ephemeral(),
    jobStore: SyncJobStore = SyncJobStore(TestSettings()),
  ): EraseOutcome =
    runErase(
      authProvider = FixedTokenAuthProvider(token),
      applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined)),
      apiClient = SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
      deviceIdentity = identity,
      jobStore = jobStore,
    )

  private suspend fun InMemoryDatabaseQueryManager.shouldBeWiped() {
    getNodesPage(null, 100).nodes.shouldBeEmpty()
    getRepertoires().shouldBeEmpty()
    getTags(origin, destination).shouldBeEmpty()
    getOutbox().shouldBeEmpty()
  }

  private suspend fun InMemoryDatabaseQueryManager.shouldBeIntact() {
    getNodesPage(null, 100).nodes.shouldNotBeEmpty()
    getRepertoires().map { it.id } shouldBe listOf(repertoireId)
    getTags(origin, destination).map { it.repertoireId } shouldBe listOf(repertoireId)
  }

  @Test
  fun signedOutErasesLocallyWithoutCallingTheServer() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    var requests = 0
    val engine = MockEngine { _ ->
      requests++
      noContent()
    }

    val outcome = erase(database, TokenResult.SignedOut, engine)

    outcome shouldBe EraseOutcome.Erased
    requests shouldBe 0
    database.shouldBeWiped()
  }

  @Test
  fun aSignedOutEraseLeavesAResetPendingForTheNextSignIn() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    val jobStore = SyncJobStore(TestSettings())

    erase(database, TokenResult.SignedOut, MockEngine { _ -> noContent() }, jobStore = jobStore)

    jobStore.resetPending shouldBe true
  }

  @Test
  fun aSignedInEraseLeavesNoResetPending() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    val jobStore = SyncJobStore(TestSettings())
    val engine = MockEngine { request ->
      if (request.isErase()) jsonResponse(ERASE_OK_BODY) else noContent()
    }

    erase(database, TokenResult.Ok(AccessToken("tok")), engine, jobStore = jobStore)

    jobStore.resetPending shouldBe false
  }

  @Test
  fun signedInErasesOnTheServerThenLocally() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    var eraseRequests = 0
    val engine = MockEngine { request ->
      if (request.isErase()) {
        eraseRequests++
        jsonResponse(ERASE_OK_BODY)
      } else {
        noContent()
      }
    }

    val outcome = erase(database, TokenResult.Ok(AccessToken("tok")), engine)

    outcome shouldBe EraseOutcome.Erased
    eraseRequests shouldBe 1
    database.shouldBeWiped()
  }

  @Test
  fun aFailedServerEraseDeletesNothing() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    val outboxBefore = database.getOutbox()
    val engine = MockEngine { request ->
      if (request.isErase()) {
        jsonResponse("""{"code":"internal","message":"nope"}""", HttpStatusCode.InternalServerError)
      } else {
        noContent()
      }
    }

    val outcome = erase(database, TokenResult.Ok(AccessToken("tok")), engine)

    outcome shouldBe EraseOutcome.Failed
    database.shouldBeIntact()
    database.getOutbox() shouldBe outboxBefore
  }

  @Test
  fun aTerminalTokenFailureAsksToSignInAgain() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    val outboxBefore = database.getOutbox()
    var requests = 0
    val engine = MockEngine { _ ->
      requests++
      noContent()
    }

    val outcome = erase(database, TokenResult.Failed.Terminal, engine)

    outcome shouldBe EraseOutcome.SignInRequired
    requests shouldBe 0
    database.shouldBeIntact()
    database.getOutbox() shouldBe outboxBefore
  }

  @Test
  fun aTransientTokenFailureFails() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    val outboxBefore = database.getOutbox()
    var requests = 0
    val engine = MockEngine { _ ->
      requests++
      noContent()
    }

    val outcome = erase(database, TokenResult.Failed.Transient, engine)

    outcome shouldBe EraseOutcome.Failed
    requests shouldBe 0
    database.shouldBeIntact()
    database.getOutbox() shouldBe outboxBefore
  }

  @Test
  fun aResyncRequiredRegisterFailsWithoutTouchingLocalData() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    val outboxBefore = database.getOutbox()
    val resetFlags = mutableListOf<Boolean>()
    var eraseRequests = 0
    val engine = MockEngine { request ->
      if (request.isErase()) {
        eraseRequests++
        jsonResponse(ERASE_OK_BODY)
      } else {
        resetFlags += request.textBody().contains(""""afterReset":true""")
        jsonResponse(RESYNC_REQUIRED_BODY, HttpStatusCode.Gone)
      }
    }

    val outcome = erase(database, TokenResult.Ok(AccessToken("tok")), engine)

    outcome shouldBe EraseOutcome.Failed
    resetFlags shouldBe listOf(false)
    eraseRequests shouldBe 0
    database.shouldBeIntact()
    database.getOutbox() shouldBe outboxBefore
  }

  @Test
  fun aResyncRequiredEraseDeletesNothing() = runTest {
    val database = InMemoryDatabaseQueryManager()
    seed(database)
    val outboxBefore = database.getOutbox()
    val engine = MockEngine { request ->
      if (request.isErase()) jsonResponse(RESYNC_REQUIRED_BODY, HttpStatusCode.Gone)
      else noContent()
    }

    val outcome = erase(database, TokenResult.Ok(AccessToken("tok")), engine)

    outcome shouldBe EraseOutcome.Failed
    database.shouldBeIntact()
    database.getOutbox() shouldBe outboxBefore
  }

  @Test
  fun aLocalWipeFailureAfterTheServerEraseStillReportsErased() = runTest {
    val database = EraseFailingDatabase(InMemoryDatabaseQueryManager())
    val engine = MockEngine { request ->
      if (request.isErase()) jsonResponse(ERASE_OK_BODY) else noContent()
    }

    val outcome =
      runErase(
        authProvider = FixedTokenAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined)),
        apiClient = SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        deviceIdentity = DeviceIdentity.ephemeral(),
        jobStore = SyncJobStore(TestSettings()),
      )

    outcome shouldBe EraseOutcome.Erased
  }

  @Test
  fun eraseSendsAFreshDeviceSeq() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val identity = DeviceIdentity.ephemeral()
    seed(database, identity)
    val stampedSeqs =
      database.getOutbox().map { it.deviceSeq } +
        database.getNodesPage(null, 100).nodes.map { it.deviceSeq }
    var sent: SyncEraseRequest? = null
    val engine = MockEngine { request ->
      if (request.isErase()) {
        sent = SYNC_JSON.decodeFromString<SyncEraseRequest>(request.textBody())
        jsonResponse(ERASE_OK_BODY)
      } else {
        noContent()
      }
    }

    erase(database, TokenResult.Ok(AccessToken("tok")), engine, identity)

    stampedSeqs.shouldNotBeEmpty()
    val request = sent.shouldNotBeNull()
    request.device shouldBe identity.originDevice
    request.deviceSeq.value shouldBeGreaterThan stampedSeqs.maxOf { it.value }
  }

  private companion object {
    const val ERASE_OK_BODY = """{"serverTime":"2026-01-01T00:00:00Z","revision":9}"""
    const val RESYNC_REQUIRED_BODY = """{"code":"resync_required","message":"start over"}"""
  }
}
