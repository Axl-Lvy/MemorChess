package proj.memorchess.axl.core.sync

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.time.Instant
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
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.graph.InstalledMove
import proj.memorchess.axl.test_util.TestSettings
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testSyncApplier
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.START

/** Minimal fake: always returns the same [TokenResult]. */
private class FakeAuthProvider(private val result: TokenResult) : AuthProvider {
  override val currentAccount: StateFlow<Account?> = MutableStateFlow(null)

  override suspend fun signIn(): SignInResult = error("not used")

  override fun signOut() = error("not used")

  override suspend fun accessToken(): TokenResult = result

  override fun markAccessTokenRejected() = Unit

  override suspend fun linkSignIn(): SignInResult = error("not used")
}

class TestSyncEngineCycle {

  private fun jsonClient(engine: MockEngine): HttpClient =
    HttpClient(engine) { install(ContentNegotiation) { json(SYNC_JSON) } }

  private val emptyPullBody =
    """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":null,"pageToken":"tok-1","nodes":[],"edges":[],"settings":[]}"""
  private val emptyPushBody = """{"serverTime":"2026-01-01T00:00:00Z","revision":1,"rejected":[]}"""

  private fun MockRequestHandleScope.jsonResponse(body: String) =
    respond(
      content = ByteReadChannel(body),
      status = HttpStatusCode.OK,
      headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )

  private fun emptyPullEngine() = MockEngine { request ->
    when (request.method.value) {
      "PUT" -> respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
      "GET" -> jsonResponse(emptyPullBody)
      else -> jsonResponse(emptyPushBody)
    }
  }

  private fun treeStore(database: InMemoryDatabaseQueryManager = InMemoryDatabaseQueryManager()) =
    testTreeStore(database, CoroutineScope(Dispatchers.Unconfined))

  private fun syncApplier(database: InMemoryDatabaseQueryManager) =
    testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))

  @Test
  fun emptyCycleSucceedsAndLeavesCursorUntouched() = runTest {
    val database = InMemoryDatabaseQueryManager()

    val outcome =
      runSyncCycle(
        authProvider = FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database = database,
        applier = syncApplier(database),
        apiClient =
          SyncApiClient(jsonClient(emptyPullEngine()), baseUrl = "https://issuer.example/v1"),
        deviceIdentity = DeviceIdentity.ephemeral(),
        jobStore = SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Success
  }

  @Test
  fun transientTokenFailureSkipsTheApiClientEntirely() = runTest {
    var calls = 0
    val engine = MockEngine { _ ->
      calls++
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }
    val database = InMemoryDatabaseQueryManager()

    val outcome =
      runSyncCycle(
        authProvider = FakeAuthProvider(TokenResult.Failed.Transient),
        database = database,
        applier = syncApplier(database),
        apiClient = SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        deviceIdentity = DeviceIdentity.ephemeral(),
        jobStore = SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Transient
    calls shouldBe 0
  }

  @Test
  fun terminalTokenFailureAndSignedOutBothPauseTheEngine() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val engine = MockEngine { _ -> error("should not call HTTP") }
    val apiClient = SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1")

    runSyncCycle(
      FakeAuthProvider(TokenResult.Failed.Terminal),
      database,
      syncApplier(database),
      apiClient,
      DeviceIdentity.ephemeral(),
      SyncJobStore(TestSettings()),
    ) shouldBe CycleOutcome.PausedNoAuth

    runSyncCycle(
      FakeAuthProvider(TokenResult.SignedOut),
      database,
      syncApplier(database),
      apiClient,
      DeviceIdentity.ephemeral(),
      SyncJobStore(TestSettings()),
    ) shouldBe CycleOutcome.PausedNoAuth
  }

  @Test
  fun aRejectedPushRowHasItsOutboxEntryCleared() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    store.addMove(
      from = START,
      move = "e4",
      to = AFTER_D4,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val rejectBody =
      """{"serverTime":"2026-01-01T00:00:00Z","revision":1,"rejected":[{"kind":"node","id":"start","code":"clock_too_far_ahead","reason":"nope"}]}"""
    val engine = MockEngine { request ->
      if (request.method.value == "GET") jsonResponse(emptyPullBody) else jsonResponse(rejectBody)
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Success
    database.getOutbox() shouldBe emptyList()
  }

  @Test
  fun quotaExceededPushPausesTheCycleWithoutClearingTheOutbox() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    store.addMove(
      from = START,
      move = "e4",
      to = AFTER_D4,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val engine = MockEngine { request ->
      if (request.method.value == "PUT") {
        respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
      } else if (request.method.value == "GET") {
        jsonResponse(emptyPullBody)
      } else {
        respond(
          content = ByteReadChannel("""{"code":"quota_exceeded","message":"too many nodes"}"""),
          status = HttpStatusCode.Forbidden,
          headers = headersOf(HttpHeaders.ContentType, "application/json"),
        )
      }
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.QuotaExceeded
    database.getOutbox().shouldNotBeEmpty()
  }

  @Test
  fun quotaExceededPushStillPullsAndAppliesTheServedRows() = runTest {
    val database = InMemoryDatabaseQueryManager()
    treeStore(database)
      .addMove(
        from = START,
        move = "e4",
        to = AFTER_D4,
        marking = MoveMarking.TO_REMEMBER,
        fromDepth = 0,
      )
    var pullCalls = 0
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        "GET" -> {
          pullCalls++
          jsonResponse(if (pullCalls == 1) REMOTE_NODE_PAGE_BODY else emptyPullBody)
        }
        else ->
          respond(
            content = ByteReadChannel("""{"code":"quota_exceeded","message":"too many nodes"}"""),
            status = HttpStatusCode.Forbidden,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
      }
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.QuotaExceeded
    pullCalls shouldBe 2
    database.getPosition(PULLED_KEY).shouldNotBeNull()
    database.getOutbox().shouldNotBeEmpty()
  }

  @Test
  fun rateLimitedPushIsTreatedAsTransient() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    store.addMove(
      from = START,
      move = "e4",
      to = AFTER_D4,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val engine = MockEngine { request ->
      if (request.method.value == "GET") jsonResponse(emptyPullBody)
      else respond(content = "", status = HttpStatusCode.TooManyRequests)
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Transient
  }

  @Test
  fun rateLimitedPullIsTreatedAsTransient() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.TooManyRequests) }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Transient
  }

  @Test
  fun aMultiPagePullDrainsEveryPageAndStopsOnTheEmptyOne() = runTest {
    val database = InMemoryDatabaseQueryManager()
    var pullCalls = 0
    val firstPageBody =
      """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":7,"pageToken":"tok-page-1","nodes":[{"positionKey":"${PULLED_KEY.toBase64()}","dueDate":"2026-01-01T00:00:00Z","lastReview":null,"firstReview":null,"stability":0.0,"difficulty":0.0,"reps":0,"lapses":0,"phase":"NEW","step":0,"isDeleted":false,"updatedAt":"2026-01-01T00:00:00Z","originDevice":"remote","deviceSeq":1}],"edges":[],"settings":[]}"""
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        "GET" -> {
          pullCalls++
          jsonResponse(if (pullCalls == 1) firstPageBody else emptyPullBody)
        }
        else -> jsonResponse(emptyPushBody)
      }
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Success
    pullCalls shouldBe 2 // the second page came back empty, which confirmed the first
    database.getPosition(PULLED_KEY).shouldNotBeNull()
  }

  @Test
  fun pushCycleIncludesADirtyRepertoireAndADirtyTagInTheRequest() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    val tagStore = testRepertoireTagStore(database, CoroutineScope(Dispatchers.Unconfined))
    tagStore.register("italian-game", "Italian Game", RepertoireColor.WHITE)
    val origin = PositionKey.START_POSITION
    val destination = AFTER_C4
    store.addMove(
      from = origin,
      move = "e4",
      to = destination,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    tagStore.tag(origin, destination, "italian-game")
    var pushBody: String? = null
    val engine = MockEngine { request ->
      if (request.method.value == "PUT") {
        respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
      } else if (request.method.value == "GET") {
        jsonResponse(emptyPullBody)
      } else {
        pushBody = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        jsonResponse(emptyPushBody)
      }
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Success
    val sentRequest = SYNC_JSON.decodeFromString<SyncPushRequest>(pushBody!!)
    sentRequest.repertoires.map { it.id } shouldBe listOf("italian-game")
    sentRequest.tags.map { it.repertoireId } shouldBe listOf("italian-game")
  }

  @Test
  fun pushSendsTheHoldRowForAQueuedEdge() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val hold =
      DataManualHold(
        origin = PositionKey.START_POSITION,
        destination = AFTER_C4,
        move = "c4",
        marking = MoveMarking.TO_COUNTER,
        updatedAt = Instant.parse("2026-01-01T00:00:00Z"),
        originDevice = DeviceId("this-device"),
        deviceSeq = DeviceSeq(3L),
      )
    database.insertHold(hold)
    var pushBody: String? = null
    val engine = MockEngine { request ->
      if (request.method.value == "PUT") {
        respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
      } else if (request.method.value == "GET") {
        jsonResponse(emptyPullBody)
      } else {
        pushBody = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        jsonResponse(emptyPushBody)
      }
    }

    runSyncCycle(
      FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
      database,
      syncApplier(database),
      SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
      DeviceIdentity.ephemeral(),
      SyncJobStore(TestSettings()),
    )

    SYNC_JSON.decodeFromString<SyncPushRequest>(pushBody!!).edges shouldBe
      listOf(hold.toEdgeSyncRow())
  }

  @Test
  fun aPushAfterAnInstallSendsTagsAndNodesButNoEdge() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    val origin = PositionKey.START_POSITION
    val destination = AFTER_C4
    store.install(
      "london",
      listOf(
        InstalledMove(origin, "d4", destination, marking = MoveMarking.TO_REMEMBER, fromDepth = 0),
      ),
    )
    var pushBody: String? = null
    val engine = MockEngine { request ->
      if (request.method.value == "PUT") {
        respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
      } else if (request.method.value == "GET") {
        jsonResponse(emptyPullBody)
      } else {
        pushBody = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        jsonResponse(emptyPushBody)
      }
    }

    runSyncCycle(
      FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
      database,
      syncApplier(database),
      SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
      DeviceIdentity.ephemeral(),
      SyncJobStore(TestSettings()),
    )

    val sent = SYNC_JSON.decodeFromString<SyncPushRequest>(pushBody!!)
    sent.edges shouldBe emptyList()
    sent.nodes.map { it.positionKey }.toSet() shouldBe setOf(origin, destination)
    sent.tags.map { Triple(it.repertoireId, it.move, it.marking) } shouldBe
      listOf(Triple("london", "d4", MoveMarking.TO_REMEMBER))
  }

  @Test
  fun thePushedBodyNamesTheDeviceItCameFrom() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    store.addMove(
      from = START,
      move = "e4",
      to = AFTER_D4,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val identity = DeviceIdentity.ephemeral()
    var pushBody: String? = null
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        "GET" -> jsonResponse(emptyPullBody)
        else -> {
          pushBody = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
          jsonResponse(emptyPushBody)
        }
      }
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        identity,
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Success
    SYNC_JSON.decodeFromString<SyncPushRequest>(pushBody!!).device shouldBe identity.originDevice
  }

  @Test
  fun theCycleNeverPushesBeforeRegistrationSucceeds() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val methods = mutableListOf<String>()
    val engine = MockEngine { request ->
      methods += request.method.value
      respond(
        content = ByteReadChannel("""{"code":"internal","message":"nope"}"""),
        status = HttpStatusCode.InternalServerError,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Transient
    methods shouldBe listOf("PUT")
  }

  @Test
  fun theFirstPullOfACycleSendsNoAckAndLaterOnesSendTheLastToken() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val acks = mutableListOf<String?>()
    var pullCalls = 0
    val firstPageBody =
      """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":7,"pageToken":"tok-page-1","nodes":[{"positionKey":"${PULLED_KEY.toBase64()}","dueDate":"2026-01-01T00:00:00Z","lastReview":null,"firstReview":null,"stability":0.0,"difficulty":0.0,"reps":0,"lapses":0,"phase":"NEW","step":0,"isDeleted":false,"updatedAt":"2026-01-01T00:00:00Z","originDevice":"remote","deviceSeq":1}],"edges":[],"settings":[]}"""
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        "GET" -> {
          acks += request.url.parameters["ack"]
          pullCalls++
          jsonResponse(if (pullCalls == 1) firstPageBody else emptyPullBody)
        }
        else -> jsonResponse(emptyPushBody)
      }
    }

    runSyncCycle(
      FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
      database,
      syncApplier(database),
      SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
      DeviceIdentity.ephemeral(),
      SyncJobStore(TestSettings()),
    )

    acks shouldBe listOf(null, "tok-page-1")
  }

  @Test
  fun aPendingResetIsReportedOnTheNextRegisterThenCleared() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val jobStore = SyncJobStore(TestSettings())
    jobStore.resetPending = true
    val resetFlags = mutableListOf<Boolean>()
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> {
          val body = (request.body as io.ktor.http.content.TextContent).text
          resetFlags += body.contains(""""afterReset":true""")
          respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        }
        "GET" -> jsonResponse(emptyPullBody)
        else -> jsonResponse(emptyPushBody)
      }
    }
    val apiClient = SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1")
    val identity = DeviceIdentity.ephemeral()
    val auth = FakeAuthProvider(TokenResult.Ok(AccessToken("tok")))

    runSyncCycle(auth, database, syncApplier(database), apiClient, identity, jobStore)
    val pendingAfterFirst = jobStore.resetPending
    runSyncCycle(auth, database, syncApplier(database), apiClient, identity, jobStore)

    resetFlags shouldBe listOf(true, false)
    pendingAfterFirst shouldBe false
  }

  @Test
  fun aPendingResetSurvivesAFailedRegister() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val jobStore = SyncJobStore(TestSettings())
    jobStore.resetPending = true
    val engine = MockEngine { _ ->
      respond(
        content = ByteReadChannel("""{"code":"internal","message":"nope"}"""),
        status = HttpStatusCode.InternalServerError,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        jobStore,
      )

    outcome shouldBe CycleOutcome.Transient
    jobStore.resetPending shouldBe true
  }

  @Test
  fun aResyncFromRegisterWipesTheSyncedRowsAndReportsTheWipe() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    store.addMove(
      from = START,
      move = "e4",
      to = AFTER_D4,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    database.getPosition(AFTER_D4).shouldNotBeNull()
    val resetFlags = mutableListOf<Boolean>()
    val engine = MockEngine { request ->
      if (request.method.value == "PUT") {
        val body = (request.body as io.ktor.http.content.TextContent).text
        val reported = body.contains(""""afterReset":true""")
        resetFlags += reported
        if (reported) {
          respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        } else {
          respond(
            content = ByteReadChannel("""{"code":"resync_required","message":"start over"}"""),
            status = HttpStatusCode.Gone,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
        }
      } else {
        jsonResponse(emptyPushBody)
      }
    }

    val outcome =
      runSyncCycle(
        FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
        database,
        syncApplier(database),
        SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
        DeviceIdentity.ephemeral(),
        SyncJobStore(TestSettings()),
      )

    outcome shouldBe CycleOutcome.Transient
    resetFlags shouldBe listOf(false, true)
    database.getPosition(AFTER_D4) shouldBe null
    database.getOutbox() shouldBe emptyList()
  }

  @Test
  fun aResyncFromPushWipesAndReportsTheWipeToo() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    store.addMove(
      from = START,
      move = "e4",
      to = AFTER_D4,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val resetFlags = mutableListOf<Boolean>()
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> {
          val body = (request.body as io.ktor.http.content.TextContent).text
          resetFlags += body.contains(""""afterReset":true""")
          respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        }
        "GET" -> jsonResponse(emptyPullBody)
        else ->
          respond(
            content = ByteReadChannel("""{"code":"resync_required","message":"start over"}"""),
            status = HttpStatusCode.Gone,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
      }
    }

    runSyncCycle(
      FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
      database,
      syncApplier(database),
      SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
      DeviceIdentity.ephemeral(),
      SyncJobStore(TestSettings()),
    )

    resetFlags shouldBe listOf(false, true)
    database.getPosition(AFTER_D4) shouldBe null
  }

  @Test
  fun aResyncFromPullWipesAndReportsTheWipeToo() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = treeStore(database)
    store.addMove(
      from = START,
      move = "e4",
      to = AFTER_D4,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val resetFlags = mutableListOf<Boolean>()
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> {
          val body = (request.body as io.ktor.http.content.TextContent).text
          resetFlags += body.contains(""""afterReset":true""")
          respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        }
        "GET" ->
          respond(
            content = ByteReadChannel("""{"code":"resync_required","message":"start over"}"""),
            status = HttpStatusCode.Gone,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
        else -> jsonResponse(emptyPushBody)
      }
    }

    runSyncCycle(
      FakeAuthProvider(TokenResult.Ok(AccessToken("tok"))),
      database,
      syncApplier(database),
      SyncApiClient(jsonClient(engine), baseUrl = "https://issuer.example/v1"),
      DeviceIdentity.ephemeral(),
      SyncJobStore(TestSettings()),
    )

    resetFlags shouldBe listOf(false, true)
    database.getPosition(AFTER_D4) shouldBe null
  }

  private companion object {
    val PULLED_KEY = AFTER_E4

    val REMOTE_NODE_PAGE_BODY =
      """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":7,"pageToken":"tok-page-1","nodes":[{"positionKey":"${PULLED_KEY.toBase64()}","dueDate":"2026-01-01T00:00:00Z","lastReview":null,"firstReview":null,"stability":0.0,"difficulty":0.0,"reps":0,"lapses":0,"phase":"NEW","step":0,"isDeleted":false,"updatedAt":"2026-01-01T00:00:00Z","originDevice":"remote","deviceSeq":1}],"edges":[],"settings":[]}"""
  }
}
