package proj.memorchess.axl.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import javax.sql.DataSource
import org.testcontainers.containers.PostgreSQLContainer
import proj.memorchess.axl.server.auth.UserId

/**
 * One Postgres container shared by the whole test run, since starting one per test class costs
 * seconds. Tests isolate themselves with a distinct user id, as the store is multi tenant.
 */
internal object PostgresTestDb {

  private val container =
    PostgreSQLContainer("postgres:17-alpine").apply {
      withReuse(false)
      start()
    }

  private val pool: DataSource by lazy {
    HikariDataSource(
        HikariConfig().apply {
          jdbcUrl = container.jdbcUrl
          username = container.username
          password = container.password
          maximumPoolSize = 8
        },
      )
      .also { migrateSchema(it) }
  }

  private var counter = 0
  private var databaseCounter = 0

  /** A pool on a new empty database in the shared container, to be closed by the caller. */
  internal fun emptyDatabase(): HikariDataSource {
    val name = "empty_${databaseCounter++}"
    pool.connection.use { connection ->
      connection.createStatement().use { it.execute("CREATE DATABASE $name") }
    }
    return HikariDataSource(
      HikariConfig().apply {
        jdbcUrl = container.jdbcUrl.replace("/${container.databaseName}", "/$name")
        username = container.username
        password = container.password
        maximumPoolSize = 2
      },
    )
  }

  /** A pooled data source against a container with the schema already applied. */
  internal fun dataSource(): DataSource = pool

  /** A fresh user id, so tests never see each other's rows. */
  internal fun newUserId(): UserId = UserId("user-${counter++}")
}
