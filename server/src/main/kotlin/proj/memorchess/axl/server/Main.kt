package proj.memorchess.axl.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import javax.sql.DataSource
import kotlin.time.Clock
import proj.memorchess.axl.server.auth.issuer.ClientRegistry
import proj.memorchess.axl.server.auth.issuer.GrantStore
import proj.memorchess.axl.server.auth.issuer.IssuerDependencies
import proj.memorchess.axl.server.auth.issuer.IssuerKeys
import proj.memorchess.axl.server.auth.issuer.TokenSigner
import proj.memorchess.axl.server.auth.link.AccountLinker
import proj.memorchess.axl.server.auth.upstream.productionUpstreams
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.db.migrateSchema
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.routes.staticFrontendModule
import proj.memorchess.axl.server.sync.SyncStore

/** Connection pool size. Postgres, not the JVM, is the scarce resource. */
private const val POOL_SIZE = 10

/** Longest wait for one upstream sign-in request, so a slow upstream cannot hold a request open. */
private const val UPSTREAM_TIMEOUT_MS = 10_000L

/** Starts the sync server. Configuration is validated before anything binds. */
fun main() {
  val config = serverConfigFromEnv()
  val dataSource = config.pool()
  migrateSchema(dataSource)

  val issuerKeys = IssuerKeys.load(config.signingKeyFile, config.previousSigningKeyFile)
  val repertoireStore = RepertoireStore(dataSource)
  val syncStore = SyncStore(dataSource)
  val clock = Clock.System::now
  val grants = GrantStore(dataSource, clock = clock)
  val users = UserStore(dataSource, clock = clock)
  val upstreamHttp =
    HttpClient(CIO) { install(HttpTimeout) { requestTimeoutMillis = UPSTREAM_TIMEOUT_MS } }
  val issuer =
    IssuerDependencies(
      keys = issuerKeys,
      signer = TokenSigner(issuerKeys, config.jwtIssuer, config.jwtAudience, clock),
      clients = ClientRegistry(config.jwtIssuer),
      grants = grants,
      users = users,
      upstreams = productionUpstreams(config.upstreams, upstreamHttp),
      linker = AccountLinker(dataSource, syncStore, users, grants, repertoireStore, clock = clock),
    )

  embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
      serverModules(
        config = config,
        jwkProvider = issuerKeys.jwkProvider(),
        stores = ServerStores(syncStore, repertoireStore, CoachKeyStore(dataSource, clock = clock)),
        readiness = { dataSource.isReachable() },
        clock = clock,
        rateLimits = PRODUCTION_RATE_LIMITS,
        issuer = issuer,
      )
      staticFrontendModule(config.staticDir)
      schedulingModule(syncStore, issuer.grants)
    }
    .start(wait = true)
}

private fun ServerConfig.pool(): DataSource =
  HikariDataSource(
    HikariConfig().apply {
      jdbcUrl = this@pool.jdbcUrl
      username = dbUser
      password = dbPassword
      maximumPoolSize = POOL_SIZE
    },
  )

/** Whether a connection can be taken from the pool and used. */
private fun DataSource.isReachable(): Boolean = runCatching {
  connection.use { connection -> connection.createStatement().use { it.execute("SELECT 1") } }
}
  .isSuccess
