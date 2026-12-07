package proj.memorchess.axl.core.sync

import androidx.room.Room
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import java.io.File
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.auth.AccessToken
import proj.memorchess.axl.core.auth.Account
import proj.memorchess.axl.core.auth.AuthProvider
import proj.memorchess.axl.core.auth.SignInResult
import proj.memorchess.axl.core.auth.TokenResult
import proj.memorchess.axl.core.data.CustomDatabase
import proj.memorchess.axl.core.data.NonJsLocalDatabaseQueryManager
import proj.memorchess.axl.core.data.getRoomDatabase
import proj.memorchess.axl.test_util.TestSettings
import proj.memorchess.axl.test_util.testSyncApplier

/** A newly created Room database makes the next sync report a reset and pull everything. */
class TestNewDatabaseResync {

  private val directory = createTempDirectory("new_database_resync")
  private val databaseFile = File(directory.toFile(), "memorchess.db")

  @OptIn(ExperimentalPathApi::class)
  @AfterTest
  fun tearDown() {
    directory.deleteRecursively()
  }

  @Test
  fun aNewDatabaseFileMakesTheNextRegisterReportAReset() = runTest {
    val jobStore = SyncJobStore(TestSettings())
    val database = getRoomDatabase(builder(), jobStore)

    val resetFlags = syncOnce(database, jobStore)

    resetFlags shouldBe listOf(true)
    database.close()
  }

  @Test
  fun reopeningAnExistingDatabaseFileDoesNotReportAReset() = runTest {
    val created = getRoomDatabase(builder(), SyncJobStore(TestSettings()))
    NonJsLocalDatabaseQueryManager(created).getOutbox()
    created.close()
    val jobStore = SyncJobStore(TestSettings())
    val reopened = getRoomDatabase(builder(), jobStore)

    val resetFlags = syncOnce(reopened, jobStore)

    resetFlags shouldBe listOf(false)
    reopened.close()
  }

  private fun builder() = Room.databaseBuilder<CustomDatabase>(name = databaseFile.absolutePath)

  /** Runs one sync cycle on [database] and returns the `afterReset` flag of each register call. */
  private suspend fun syncOnce(database: CustomDatabase, jobStore: SyncJobStore): List<Boolean> {
    val resetFlags = mutableListOf<Boolean>()
    val engine = MockEngine { request ->
      when (request.method.value) {
        "PUT" -> {
          resetFlags += (request.body as TextContent).text.contains(""""afterReset":true""")
          respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
        }
        else ->
          respond(
            content = ByteReadChannel(EMPTY_PULL_BODY),
            status = HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
          )
      }
    }
    val manager = NonJsLocalDatabaseQueryManager(database)
    runSyncCycle(
      authProvider = SignedInAuthProvider,
      database = manager,
      applier = testSyncApplier(manager),
      apiClient =
        SyncApiClient(
          HttpClient(engine) { install(ContentNegotiation) { json(SYNC_JSON) } },
          baseUrl = "https://issuer.example/v1",
        ),
      deviceIdentity = DeviceIdentity.ephemeral(),
      jobStore = jobStore,
    )
    return resetFlags
  }

  private object SignedInAuthProvider : AuthProvider {
    override val currentAccount: StateFlow<Account?> = MutableStateFlow(null)

    override suspend fun signIn(): SignInResult = error("not used")

    override fun signOut() = error("not used")

    override suspend fun accessToken(): TokenResult = TokenResult.Ok(AccessToken("tok"))

    override fun markAccessTokenRejected() = Unit

    override suspend fun linkSignIn(): SignInResult = error("not used")
  }

  private companion object {
    const val EMPTY_PULL_BODY =
      """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":null,"pageToken":"tok-1","nodes":[],"edges":[],"settings":[]}"""
  }
}
