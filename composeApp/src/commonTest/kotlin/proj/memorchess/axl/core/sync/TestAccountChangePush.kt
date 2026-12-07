package proj.memorchess.axl.core.sync

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import proj.memorchess.axl.core.auth.AccessToken
import proj.memorchess.axl.core.auth.Account
import proj.memorchess.axl.core.auth.AccountLinkClient
import proj.memorchess.axl.core.auth.AuthProvider
import proj.memorchess.axl.core.auth.OAuthLaunchResult
import proj.memorchess.axl.core.auth.OAuthTokenStore
import proj.memorchess.axl.core.auth.OidcClient
import proj.memorchess.axl.core.auth.OidcSignInController
import proj.memorchess.axl.core.auth.OidcTokenStore
import proj.memorchess.axl.core.auth.RefreshToken
import proj.memorchess.axl.core.auth.SignInResult
import proj.memorchess.axl.core.auth.TokenResult
import proj.memorchess.axl.core.data.DataEdgeRepertoireTag
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.DirtyKey
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestSettings
import proj.memorchess.axl.test_util.testSyncApplier
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.START

/** An auth provider that always hands out a token, signed in as [account]. */
private class SignedInAuthProvider(account: Account?) : AuthProvider {
  val account = MutableStateFlow(account)
  override val currentAccount: StateFlow<Account?> = this.account

  override suspend fun signIn(): SignInResult = error("not used")

  override fun signOut() = error("not used")

  override suspend fun accessToken(): TokenResult = TokenResult.Ok(AccessToken("tok"))

  override fun markAccessTokenRejected() = Unit

  override suspend fun linkSignIn(): SignInResult = error("not used")
}

/** A sync server that accepts everything and records the register and push requests. */
private class RecordingSyncServer {
  val registrations = mutableListOf<SyncDeviceRegisterRequest>()
  val pushes = mutableListOf<SyncPushRequest>()

  val engine = MockEngine { request ->
    when (request.method.value) {
      "PUT" -> {
        registrations += SYNC_JSON.decodeFromString<SyncDeviceRegisterRequest>(request.text())
        respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
      }
      "GET" -> json(EMPTY_PULL)
      else -> {
        pushes += SYNC_JSON.decodeFromString<SyncPushRequest>(request.text())
        json(EMPTY_PUSH)
      }
    }
  }

  val apiClient =
    SyncApiClient(
      HttpClient(engine) { install(ContentNegotiation) { json(SYNC_JSON) } },
      baseUrl = "https://sync.example/v1",
    )

  fun pushedKeys(): List<DirtyKey> = pushes.flatMap { push ->
    push.nodes.map { DirtyKey.NodeKey(it.positionKey) } +
      push.edges.map { DirtyKey.EdgeKey(it.origin, it.destination) } +
      push.repertoires.map { DirtyKey.RepertoireKey(it.id) } +
      push.tags.map { DirtyKey.TagKey(it.origin, it.destination, it.repertoireId) }
  }

  private fun HttpRequestData.text() =
    (body as OutgoingContent.ByteArrayContent).bytes().decodeToString()

  private fun MockRequestHandleScope.json(body: String) =
    respond(
      content = ByteReadChannel(body),
      status = HttpStatusCode.OK,
      headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )

  private companion object {
    const val EMPTY_PULL =
      """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":null,"pageToken":"tok-1","nodes":[],"edges":[],"settings":[]}"""
    const val EMPTY_PUSH = """{"serverTime":"2026-01-01T00:00:00Z","revision":1,"rejected":[]}"""
  }
}

class TestAccountChangePush {

  private val now = Instant.fromEpochSeconds(1_000)

  private val liveKeys =
    listOf(
      DirtyKey.NodeKey(START),
      DirtyKey.NodeKey(AFTER_E4),
      DirtyKey.EdgeKey(START, AFTER_E4),
      DirtyKey.RepertoireKey("italian"),
      DirtyKey.TagKey(START, AFTER_E4, "italian"),
    )

  private fun node(key: PositionKey, isDeleted: Boolean = false) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(emptyList(), emptyList()),
      cardState = CardState(now, null, null, 0.0, 0.0, 0, 0),
      isDeleted = isDeleted,
      updatedAt = now,
      createdAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  /** A database that already synced: live rows and one tombstone, with an empty outbox. */
  private suspend fun syncedDatabase(): InMemoryDatabaseQueryManager {
    val database = InMemoryDatabaseQueryManager()
    database.applyRemoteNode(node(START))
    database.applyRemoteNode(node(AFTER_E4))
    database.applyRemoteNode(node(AFTER_D4, isDeleted = true))
    database.applyRemoteHold(
      DataManualHold(
        origin = START,
        destination = AFTER_E4,
        move = "e4",
        marking = MoveMarking.TO_REMEMBER,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    database.applyRemoteRepertoire(
      DataRepertoire(
        id = "italian",
        name = "Italian",
        color = null,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    database.applyRemoteTag(
      DataEdgeRepertoireTag(
        origin = START,
        destination = AFTER_E4,
        repertoireId = "italian",
        move = "e4",
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    return database
  }

  private suspend fun cycle(
    authProvider: AuthProvider,
    database: InMemoryDatabaseQueryManager,
    server: RecordingSyncServer,
    jobStore: SyncJobStore,
  ): CycleOutcome =
    runSyncCycle(
      authProvider,
      database,
      testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined)),
      server.apiClient,
      DeviceIdentity.ephemeral(),
      jobStore,
    )

  private fun jobStoreSyncedAs(sub: String?) =
    SyncJobStore(TestSettings()).also { it.lastSyncedSub = sub }

  @Test
  fun `a new sub pushes every live row and registers after reset`() = runTest {
    val database = syncedDatabase()
    val server = RecordingSyncServer()
    val jobStore = jobStoreSyncedAs("old-sub")

    val outcome = cycle(SignedInAuthProvider(Account("new-sub", null)), database, server, jobStore)

    outcome shouldBe CycleOutcome.Success
    server.pushedKeys() shouldContainExactlyInAnyOrder liveKeys
    server.registrations.map { it.afterReset } shouldBe listOf(true)
    jobStore.lastSyncedSub shouldBe "new-sub"
    jobStore.resetPending shouldBe false
  }

  @Test
  fun `the same sub pushes only the outbox`() = runTest {
    val database = syncedDatabase()
    database.markDirty(DirtyKey.NodeKey(AFTER_E4), DeviceSeq(2L))
    val server = RecordingSyncServer()
    val jobStore = jobStoreSyncedAs("sub-1")

    cycle(SignedInAuthProvider(Account("sub-1", null)), database, server, jobStore)

    server.pushedKeys() shouldBe listOf(DirtyKey.NodeKey(AFTER_E4))
    server.registrations.map { it.afterReset } shouldBe listOf(false)
  }

  @Test
  fun `a missing stored sub pushes everything once then not again`() = runTest {
    val database = syncedDatabase()
    val server = RecordingSyncServer()
    val jobStore = jobStoreSyncedAs(null)
    val authProvider = SignedInAuthProvider(Account("sub-1", null))

    cycle(authProvider, database, server, jobStore)
    val firstPush = server.pushedKeys()
    server.pushes.clear()
    cycle(authProvider, database, server, jobStore)

    firstPush shouldContainExactlyInAnyOrder liveKeys
    server.pushes shouldBe emptyList()
    server.registrations.map { it.afterReset } shouldBe listOf(true, false)
  }

  @Test
  fun `deleted rows are not queued by an account change`() = runTest {
    val database = syncedDatabase()
    val server = RecordingSyncServer()

    cycle(SignedInAuthProvider(Account("new-sub", null)), database, server, jobStoreSyncedAs("old"))

    server.pushedKeys() shouldNotContain DirtyKey.NodeKey(AFTER_D4)
  }

  @Test
  fun `no current account skips the account check`() = runTest {
    val database = syncedDatabase()
    val server = RecordingSyncServer()
    val jobStore = jobStoreSyncedAs("sub-1")

    cycle(SignedInAuthProvider(null), database, server, jobStore)

    server.pushes shouldBe emptyList()
    jobStore.lastSyncedSub shouldBe "sub-1"
  }

  @Test
  fun `an old issuer session signs out on refresh 400 then the next sign-in pushes everything`() =
    runTest {
      val database = syncedDatabase()
      val server = RecordingSyncServer()
      val jobStore = jobStoreSyncedAs("old-issuer-sub")
      val tokenStore = OidcTokenStore(TestSettings())
      tokenStore.save(
        accessToken = AccessToken("old-issuer-access"),
        refreshToken = RefreshToken("old-issuer-refresh"),
        expiresAt = now - 1.hours,
        account = Account("old-issuer-sub", null),
      )
      val issuer = MockEngine { request ->
        val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        if ("grant_type=refresh_token" in body) {
          respond(content = """{"error":"invalid_grant"}""", status = HttpStatusCode.BadRequest)
        } else {
          respond(
            content =
              ByteReadChannel(
                """{"access_token":"new-access","refresh_token":"new-refresh","expires_in":3600,"id_token":"${idToken("new-sub")}"}""",
              ),
            status = HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
        }
      }
      val controller =
        OidcSignInController(
          launch = { _, _, _ -> OAuthLaunchResult.Ok("code-1") },
          oidcClient =
            OidcClient(
              HttpClient(issuer) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
              },
              issuer = "https://sync.example",
            ),
          tokenStore = tokenStore,
          explorerTokenStore = OAuthTokenStore(TestSettings()),
          linkClient =
            AccountLinkClient(HttpClient(MockEngine { error("not used") }), "https://sync.example"),
          redirectUri = "app.memorchess://oauth",
          clientId = "memorchess-android",
          now = { now },
        )

      val beforeSignIn = cycle(controller, database, server, jobStore)
      val signedOutAccount = controller.currentAccount.value
      controller.signIn() shouldBe SignInResult.Success
      val afterSignIn = cycle(controller, database, server, jobStore)

      beforeSignIn shouldBe CycleOutcome.PausedNoAuth
      signedOutAccount shouldBe null
      afterSignIn shouldBe CycleOutcome.Success
      server.pushedKeys() shouldContainExactlyInAnyOrder liveKeys
      server.registrations.map { it.afterReset } shouldBe listOf(true)
    }

  private fun idToken(sub: String): String {
    val payload =
      Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        .encode("""{"sub":"$sub"}""".encodeToByteArray())
    return "eyJhbGciOiJub25lIn0.$payload.sig"
  }
}
