package proj.memorchess.axl.server.db

import com.zaxxer.hikari.HikariDataSource
import io.kotest.matchers.shouldBe
import kotlin.test.AfterTest
import kotlin.test.Test
import org.flywaydb.core.Flyway

class TestSelfHostedAuthMigration {

  private val dataSource: HikariDataSource = PostgresTestDb.emptyDatabase()

  @AfterTest
  fun close() {
    dataSource.close()
  }

  private val resetTables =
    listOf(
      "user_node",
      "user_edge",
      "user_setting",
      "user_repertoire",
      "user_edge_repertoire_tag",
      "sync_device",
      "sync_gc_floor",
      "sync_erase_cutoff",
      "repertoire_install_count",
      "repertoire_edge",
      "repertoire_version",
    )

  @Test
  fun `V3 empties every per-user table and the published repertoires`() {
    migrateToV2WithOneRowEverywhere()

    migrateSchema(dataSource)

    for (table in resetTables) {
      count(table) shouldBe 0
    }
  }

  @Test
  fun `V3 keeps shared positions and move edges`() {
    migrateToV2WithOneRowEverywhere()

    migrateSchema(dataSource)

    count("position") shouldBe 2
    count("move_edge") shouldBe 1
  }

  @Test
  fun `V3 creates the auth tables`() {
    migrateSchema(dataSource)

    execute(
      """
      INSERT INTO app_user (id, created_at)
        VALUES ('6f1c2a52-8b0e-4c51-9a77-0b9d1e3f4a10', now());
      INSERT INTO user_identity
        (provider, upstream_id, user_id, email, email_verified, display_name, created_at)
        VALUES ('google', '42', '6f1c2a52-8b0e-4c51-9a77-0b9d1e3f4a10', 'ann@x.org', true, 'Ann', now());
      """,
    )

    count("user_identity") shouldBe 1
    count("oauth_pending_login") shouldBe 0
    count("oauth_authorization_code") shouldBe 0
    count("oauth_refresh_token") shouldBe 0
  }

  private fun migrateToV2WithOneRowEverywhere() {
    Flyway.configure()
      .dataSource(dataSource)
      .locations("classpath:db/migration")
      .target("2")
      .load()
      .migrate()
    execute(
      """
      INSERT INTO position (position_key) VALUES ('\x01'), ('\x02');
      INSERT INTO move_edge (origin_id, destination_id, move) VALUES (1, 2, 'e4');
      INSERT INTO user_node VALUES
        ('u', 1, now(), null, null, 1.0, 1.0, 0, 0, 'NEW', 0, false, null, now(), 'd', 1, 1);
      INSERT INTO user_edge VALUES ('u', 1, 'to_remember', false, null, now(), 'd', 1, 1);
      INSERT INTO user_setting VALUES ('u', 'k', 'v', false, null, now(), 'd', 1, 1);
      INSERT INTO user_repertoire
        (user_id, repertoire_id, name, is_deleted, updated_at, origin_device, device_seq, revision)
        VALUES ('u', 'r', 'n', false, now(), 'd', 1, 1);
      INSERT INTO user_edge_repertoire_tag
        (user_id, edge_id, repertoire_id, is_deleted, updated_at, origin_device, device_seq, revision)
        VALUES ('u', 1, 'r', false, now(), 'd', 1, 1);
      INSERT INTO sync_device (user_id, device_id, platform, last_seen_at)
        VALUES ('u', 'd', 'jvm', now());
      INSERT INTO sync_gc_floor VALUES ('u', 0);
      INSERT INTO sync_erase_cutoff VALUES ('u', now(), 0, 'd', 0);
      INSERT INTO repertoire_version VALUES ('r', 1, 'u', 't', 'd', 'white', 1, 'live', now());
      INSERT INTO repertoire_edge VALUES ('r', 1, 1, 'e4', 'to_remember');
      INSERT INTO repertoire_install_count VALUES ('r', 1);
      """,
    )
    for (table in resetTables) {
      count(table) shouldBe 1
    }
  }

  private fun execute(sql: String) {
    dataSource.connection.use { connection -> connection.createStatement().use { it.execute(sql) } }
  }

  private fun count(table: String): Int =
    dataSource.connection.use { connection ->
      connection.createStatement().use { statement ->
        statement.executeQuery("SELECT count(*) FROM $table").use {
          it.next()
          it.getInt(1)
        }
      }
    }
}
