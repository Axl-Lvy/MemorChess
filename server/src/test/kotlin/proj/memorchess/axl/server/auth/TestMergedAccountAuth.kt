package proj.memorchess.axl.server.auth

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.server.RateLimitTier
import proj.memorchess.axl.server.RateLimitTiers
import proj.memorchess.axl.server.ServerStores
import proj.memorchess.axl.server.auth.issuer.ClientId
import proj.memorchess.axl.server.auth.issuer.IssuerKeys
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.db.inTransaction
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.serverModules
import proj.memorchess.axl.server.sync.SyncStore

/** Verifies that the sync API refuses the tokens of a merged account. */
class TestMergedAccountAuth {

  private val roomy = RateLimitTier(limit = 1_000, refillPeriod = 1.minutes)

  private val clock = { Instant.fromEpochSeconds(System.currentTimeMillis() / 1000) }

  private val config = testServerConfig()

  private val keys = IssuerKeys.generate()

  private val issuer =
    testIssuerDependencies(PostgresTestDb.dataSource(), config, clock, keys = keys)

  private fun newUser(): UserId = runBlocking {
    issuer.users.resolve(
      UpstreamIdentity(
        UpstreamProvider.GOOGLE,
        UpstreamUserId(UUID.randomUUID().toString()),
        null,
        null,
      ),
    )
  }

  private fun tokenFor(user: UserId) =
    issuer.signer.accessToken(user, ClientId("memorchess-desktop")).value

  private fun withServer(block: suspend (HttpClient) -> Unit) = testApplication {
    application {
      serverModules(
        config = config,
        jwkProvider = keys.jwkProvider(),
        stores =
          ServerStores(
            SyncStore(PostgresTestDb.dataSource()),
            RepertoireStore(PostgresTestDb.dataSource()),
            CoachKeyStore(PostgresTestDb.dataSource(), clock = clock),
          ),
        readiness = { true },
        clock = clock,
        rateLimits = RateLimitTiers(roomy, roomy, roomy, roomy, roomy),
        issuer = issuer,
      )
    }
    block(createClient {})
  }

  @Test
  fun `a merged account gets 401 on push and pull and register`() = withServer { client ->
    val target = newUser()
    val source = newUser()
    val token = tokenFor(source)
    PostgresTestDb.dataSource().inTransaction(Dispatchers.IO) {
      issuer.users.retireInto(it, source, target)
    }
    val bearer = "Bearer $token"

    client.get("/v1/sync") { header(HttpHeaders.Authorization, bearer) }.status shouldBe
      HttpStatusCode.Unauthorized
    client.post("/v1/sync") { header(HttpHeaders.Authorization, bearer) }.status shouldBe
      HttpStatusCode.Unauthorized
    client
      .put("/v1/me/devices/${DeviceId.random().value}") {
        header(HttpHeaders.Authorization, bearer)
      }
      .status shouldBe HttpStatusCode.Unauthorized
  }

  @Test
  fun `the coach key of a merged account gets 401`() = withServer { client ->
    val target = newUser()
    val source = newUser()
    val key = CoachKeyStore(PostgresTestDb.dataSource(), clock = clock).create(source).key
    suspend fun progress() =
      client
        .get("/v1/coach/progress") {
          header(HttpHeaders.Authorization, "Bearer ${key.value}")
        }
        .status
    val before = progress()

    PostgresTestDb.dataSource().inTransaction(Dispatchers.IO) {
      issuer.users.retireInto(it, source, target)
    }

    before shouldBe HttpStatusCode.OK
    progress() shouldBe HttpStatusCode.Unauthorized
  }

  @Test
  fun `an active account still syncs`() = withServer { client ->
    val user = newUser()

    val response =
      client.put("/v1/me/devices/${DeviceId.random().value}") {
        header(HttpHeaders.Authorization, "Bearer ${tokenFor(user)}")
      }

    response.status shouldNotBe HttpStatusCode.Unauthorized
  }
}
