package proj.memorchess.axl.server

import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking
import proj.memorchess.axl.server.auth.TestJwkProvider
import proj.memorchess.axl.server.auth.TestSigningKey
import proj.memorchess.axl.server.auth.testIssuerDependencies
import proj.memorchess.axl.server.auth.testServerConfig
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.sync.SyncStore

/**
 * Every request of an end to end run comes from 127.0.0.1, so the IP keyed tiers must never trip.
 */
private val UNLIMITED = RateLimitTier(limit = 1_000_000, refillPeriod = 1.minutes)

private val E2E_CONFIG = testServerConfig()

/** A real `:server` on a random local port, backed by the shared test Postgres. */
class E2eServer
internal constructor(
  private val server: EmbeddedServer<*, *>,
  private val key: TestSigningKey,
  port: Int,
) : AutoCloseable {

  /** Root URL without a trailing slash, for example `http://127.0.0.1:41234`. */
  val baseUrl: String = "http://127.0.0.1:$port"

  /** A user id no other caller of this server has used. */
  fun newUserId(): String = "e2e-${UUID.randomUUID()}"

  /** A signed access token the server accepts for [userId] until [expiresIn] from now. */
  fun tokenFor(userId: String, expiresIn: Duration = 1.hours): String =
    key.token(subject = userId, expiresIn = expiresIn)

  /** Stops the server. */
  override fun close() {
    server.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
  }
}

/**
 * Starts an [E2eServer] serving the production routes on [port] (`0` picks a free one). Blocks
 * until the port is bound.
 */
fun startE2eServer(port: Int = 0): E2eServer {
  val key = TestSigningKey("e2e")
  val dataSource = PostgresTestDb.dataSource()
  val server =
    embeddedServer(Netty, port = port, host = "127.0.0.1") {
        serverModules(
          config = E2E_CONFIG,
          jwkProvider = TestJwkProvider(key),
          stores =
            ServerStores(
              SyncStore(dataSource),
              RepertoireStore(dataSource),
              CoachKeyStore(dataSource, clock = Clock.System::now),
            ),
          readiness = { true },
          clock = Clock.System::now,
          rateLimits = RateLimitTiers(UNLIMITED, UNLIMITED, UNLIMITED, UNLIMITED, UNLIMITED),
          // No upstream: an e2e run signs in with tokenFor, never through the browser flow.
          issuer = testIssuerDependencies(dataSource, E2E_CONFIG, Clock.System::now),
        )
      }
      .start(wait = false)
  val port = runBlocking { server.engine.resolvedConnectors().first().port }
  return E2eServer(server, key, port)
}
