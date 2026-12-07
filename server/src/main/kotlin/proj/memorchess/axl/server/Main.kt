package proj.memorchess.axl.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import javax.sql.DataSource
import kotlin.time.Clock
import proj.memorchess.axl.server.auth.issuer.IssuerKeys
import proj.memorchess.axl.server.db.migrateSchema
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.routes.staticFrontendModule
import proj.memorchess.axl.server.sync.SyncStore

/** Connection pool size. Postgres, not the JVM, is the scarce resource. */
private const val POOL_SIZE = 10

/** Starts the sync server. Configuration is validated before anything binds. */
fun main() {
  val config = serverConfigFromEnv()
  val dataSource = config.pool()
  migrateSchema(dataSource)

  val issuerKeys = IssuerKeys.load(config.signingKeyFile, config.previousSigningKeyFile)
  val repertoireStore = RepertoireStore(dataSource)
  val syncStore = SyncStore(dataSource)

  embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
      serverModules(
        config = config,
        jwkProvider = issuerKeys.jwkProvider(),
        syncStore = syncStore,
        repertoireStore = repertoireStore,
        readiness = { dataSource.isReachable() },
        clock = Clock.System::now,
        rateLimits = PRODUCTION_RATE_LIMITS,
      )
      staticFrontendModule(config.staticDir)
      schedulingModule(syncStore)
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
