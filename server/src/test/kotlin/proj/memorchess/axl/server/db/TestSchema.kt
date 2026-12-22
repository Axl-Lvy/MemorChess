package proj.memorchess.axl.server.db

import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import java.sql.ResultSet
import javax.sql.DataSource
import kotlin.test.Test
import org.flywaydb.core.Flyway
import proj.memorchess.axl.testpositions.TestPositions.unused

internal class TestSchema {

  @Test
  fun everyTableExists() {
    PostgresTestDb.dataSource().tables() shouldContainAll
      listOf(
        "position",
        "move_edge",
        "user_node",
        "user_edge",
        "user_setting",
        "repertoire_version",
        "repertoire_edge",
        "sync_erase_cutoff",
        "app_user",
        "user_identity",
        "oauth_pending_login",
        "oauth_authorization_code",
        "oauth_refresh_token",
        "coach_key",
      )
  }

  @Test
  fun theRevisionSequenceExists() {
    PostgresTestDb.dataSource().connection.use { connection ->
      connection.prepareStatement("SELECT nextval('sync_revision')").use { statement ->
        statement.executeQuery().use { rows ->
          rows.next() shouldBe true
          (rows.getLong(1) > 0) shouldBe true
        }
      }
    }
  }

  @Test
  fun migratingTwiceIsANoOp() {
    migrateSchema(PostgresTestDb.dataSource())

    migrateSchema(PostgresTestDb.dataSource())

    PostgresTestDb.dataSource().history() shouldBe
      listOf("1" to "SQL", "2" to "SQL", "3" to "SQL", "4" to "SQL", "5" to "SQL")
  }

  @Test
  fun aPreFlywayDatabaseIsBaselined() {
    PostgresTestDb.emptyDatabase().use { legacy ->
      legacy.execute(baselineScript())

      migrateSchema(legacy)

      legacy.history() shouldBe
        listOf("1" to "BASELINE", "2" to "SQL", "3" to "SQL", "4" to "SQL", "5" to "SQL")
      legacy.tables() shouldContainAll listOf("position", "user_node", "sync_erase_cutoff")
    }
  }

  @Test
  fun aLaterMigrationRunsAfterTheBaseline() {
    PostgresTestDb.emptyDatabase().use { legacy ->
      legacy.execute(baselineScript())
      migrateSchema(legacy)

      Flyway.configure()
        .dataSource(legacy)
        .locations("classpath:db/migration", "classpath:db/test-migration")
        .load()
        .migrate()

      legacy.history() shouldBe
        listOf(
          "1" to "BASELINE",
          "2" to "SQL",
          "3" to "SQL",
          "4" to "SQL",
          "5" to "SQL",
          "999" to "SQL",
        )
    }
  }

  @Test
  fun aDuplicatePositionKeyIsRejected() {
    val key = unused(1).single().toBytes()
    PostgresTestDb.dataSource().connection.use { connection ->
      connection.prepareStatement("INSERT INTO position (position_key) VALUES (?)").use {
        it.setBytes(1, key)
        it.executeUpdate() shouldBe 1
      }
      connection
        .prepareStatement("INSERT INTO position (position_key) VALUES (?) ON CONFLICT DO NOTHING")
        .use {
          it.setBytes(1, key)
          it.executeUpdate() shouldBe 0
        }
    }
  }

  private fun baselineScript(): String =
    checkNotNull(javaClass.getResourceAsStream("/db/migration/V1__baseline.sql"))
      .bufferedReader()
      .use { it.readText() }

  private fun DataSource.execute(sql: String) {
    connection.use { connection -> connection.createStatement().use { it.execute(sql) } }
  }

  private fun DataSource.tables(): List<String> =
    query("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'") {
      getString(1)
    }

  /** Version and type of each applied migration, in the order Flyway applied them. */
  private fun DataSource.history(): List<Pair<String, String>> =
    query("SELECT version, type FROM flyway_schema_history ORDER BY installed_rank") {
      getString(1) to getString(2)
    }

  private fun <T> DataSource.query(sql: String, row: ResultSet.() -> T): List<T> =
    connection.use { connection ->
      connection.prepareStatement(sql).use { statement ->
        statement.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.row()) } }
      }
    }
}
