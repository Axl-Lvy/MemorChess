package proj.memorchess.axl.server

import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import proj.memorchess.axl.core.sync.ApiError
import proj.memorchess.axl.core.sync.ApiErrorCode
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DevicePlatform
import proj.memorchess.axl.core.sync.SYNC_JSON
import proj.memorchess.axl.server.auth.TestJwkProvider
import proj.memorchess.axl.server.auth.TestSigningKey
import proj.memorchess.axl.server.auth.testIssuerDependencies
import proj.memorchess.axl.server.auth.testServerConfig
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.sync.SyncStore

/** Verifies the per key request budgets [installRateLimiting] enforces on every tier. */
class TestRateLimiting {

  private val key = TestSigningKey("kid-1")

  private val config = testServerConfig()

  private val tiers =
    RateLimitTiers(
      syncWrite = RateLimitTier(limit = 2, refillPeriod = 1.minutes),
      syncRead = RateLimitTier(limit = 3, refillPeriod = 1.minutes),
      publicRead = RateLimitTier(limit = 2, refillPeriod = 1.minutes),
      admin = RateLimitTier(limit = 2, refillPeriod = 1.minutes),
      oauth = RateLimitTier(limit = 2, refillPeriod = 1.minutes),
    )

  private fun withServer(block: suspend (HttpClient) -> Unit) = testApplication {
    application {
      serverModules(
        config = config,
        jwkProvider = TestJwkProvider(key),
        stores =
          ServerStores(
            SyncStore(PostgresTestDb.dataSource()),
            RepertoireStore(PostgresTestDb.dataSource()),
            CoachKeyStore(
              PostgresTestDb.dataSource(),
              clock = { Instant.fromEpochSeconds(1_700_000_000) },
            ),
          ),
        readiness = { true },
        clock = { Instant.fromEpochSeconds(1_700_000_000) },
        rateLimits = tiers,
        issuer =
          testIssuerDependencies(
            PostgresTestDb.dataSource(),
            config,
            { Instant.fromEpochSeconds(1_700_000_000) },
          ),
      )
    }
    block(createClient { install(ContentNegotiation) { json(SYNC_JSON) } })
  }

  @Test
  fun `refuses a caller past its write budget with a rate limited api error`() =
    withServer { client ->
      val token = key.token(subject = PostgresTestDb.newUserId().value)
      repeat(tiers.syncWrite.limit) { client.deleteMe(token) }

      val response = client.deleteMe(token)

      response.status shouldBe HttpStatusCode.TooManyRequests
      SYNC_JSON.decodeFromString<ApiError>(response.bodyAsText()).code shouldBe
        ApiErrorCode.RATE_LIMITED
    }

  @Test
  fun `gives each caller its own write budget`() = withServer { client ->
    val exhausted = key.token(subject = PostgresTestDb.newUserId().value)
    val fresh = key.token(subject = PostgresTestDb.newUserId().value)
    repeat(tiers.syncWrite.limit + 1) { client.deleteMe(exhausted) }

    client.deleteMe(fresh).status shouldBe HttpStatusCode.NoContent
  }

  @Test
  fun `keeps the read budget independent from the write budget`() = withServer { client ->
    val subject = PostgresTestDb.newUserId()
    val device = "66666666-6666-4666-8666-666666666666"
    val token = key.token(subject = subject.value)
    repeat(tiers.syncWrite.limit + 1) { client.deleteMe(token) }
    // Account deletion clears device rows, so registration comes after it here.
    SyncStore(PostgresTestDb.dataSource())
      .registerDevice(
        subject,
        DeviceId(device),
        DevicePlatform.JVM,
        afterReset = false,
        Instant.fromEpochSeconds(1_700_000_000),
      )

    client
      .get("/v1/sync?device=$device") { header(HttpHeaders.Authorization, "Bearer $token") }
      .status shouldBe HttpStatusCode.OK
  }

  @Test
  fun `refuses an anonymous caller past its public read budget`() = withServer { client ->
    repeat(tiers.publicRead.limit) { client.manifest("1.2.3.4") }

    client.manifest("1.2.3.4").status shouldBe HttpStatusCode.TooManyRequests
  }

  @Test
  fun `gives each ip its own public read budget`() = withServer { client ->
    repeat(tiers.publicRead.limit + 1) { client.manifest("1.2.3.4") }

    client.manifest("5.6.7.8").status shouldBe HttpStatusCode.OK
  }

  @Test
  fun `rate limits the admin route by ip`() = withServer { client ->
    val token = key.token(subject = PostgresTestDb.newUserId().value)
    repeat(tiers.admin.limit) { client.adminStatus(token, "9.9.9.9") }

    client.adminStatus(token, "9.9.9.9").status shouldBe HttpStatusCode.TooManyRequests
  }

  private suspend fun HttpClient.deleteMe(token: String) =
    delete("/v1/me") { header(HttpHeaders.Authorization, "Bearer $token") }

  private suspend fun HttpClient.manifest(ip: String) =
    get("/v1/repertoires/manifest.json") { header("CF-Connecting-IP", ip) }

  private suspend fun HttpClient.adminStatus(token: String, ip: String) =
    post("/admin/repertoires/some-id/status") {
      header(HttpHeaders.Authorization, "Bearer $token")
      header("CF-Connecting-IP", ip)
    }
}
