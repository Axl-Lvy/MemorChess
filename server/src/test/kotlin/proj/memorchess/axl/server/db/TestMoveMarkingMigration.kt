package proj.memorchess.axl.server.db

import io.kotest.matchers.shouldBe
import javax.sql.DataSource
import kotlin.test.Test
import org.flywaydb.core.Flyway

internal class TestMoveMarkingMigration {

  @Test
  fun v2KeepsEveryMarking() {
    PostgresTestDb.emptyDatabase().use { db ->
      Flyway.configure()
        .dataSource(db)
        .locations("classpath:db/migration")
        .target("1")
        .load()
        .migrate()
      db.execute(V1_ROWS)

      // Stops at V2: V3 empties these tables.
      Flyway.configure()
        .dataSource(db)
        .locations("classpath:db/migration")
        .target("2")
        .load()
        .migrate()

      db.markings("SELECT marking::text FROM user_edge ORDER BY edge_id") shouldBe
        listOf("to_remember", "to_counter")
      db.markings("SELECT marking::text FROM repertoire_edge ORDER BY edge_id") shouldBe
        listOf("to_remember", "to_counter")
      db.markings(
        "SELECT marking::text FROM user_edge_repertoire_tag ORDER BY repertoire_id",
      ) shouldBe listOf("to_remember", "to_counter", null)
    }
  }

  private fun DataSource.execute(sql: String) {
    connection.use { connection -> connection.createStatement().use { it.execute(sql) } }
  }

  private fun DataSource.markings(sql: String): List<String?> = connection.use { connection ->
    connection.prepareStatement(sql).use { statement ->
      statement.executeQuery().use { rows ->
        buildList { while (rows.next()) add(rows.getString(1)) }
      }
    }
  }

  private companion object {
    const val EDGE_E4 = "(SELECT id FROM move_edge WHERE move = 'e4')"
    const val EDGE_D4 = "(SELECT id FROM move_edge WHERE move = 'd4')"
    const val STAMP = "false, NULL, now(), 'device', 1, 1"

    val V1_ROWS =
      """
      INSERT INTO position (position_key) VALUES ('\x01'), ('\x02'), ('\x03');
      INSERT INTO move_edge (origin_id, destination_id, move) VALUES
        ((SELECT id FROM position WHERE position_key = '\x01'),
         (SELECT id FROM position WHERE position_key = '\x02'), 'e4'),
        ((SELECT id FROM position WHERE position_key = '\x01'),
         (SELECT id FROM position WHERE position_key = '\x03'), 'd4');
      INSERT INTO user_edge (user_id, edge_id, is_good, is_deleted, deleted_at, updated_at,
        origin_device, device_seq, revision) VALUES
        ('user', $EDGE_E4, true, $STAMP),
        ('user', $EDGE_D4, false, $STAMP);
      INSERT INTO repertoire_version (id, version, author_id, title, description, side,
        move_count, status, published_at) VALUES
        ('london', 1, 'author', 'London', '', 'WHITE', 2, 'PUBLISHED', now());
      INSERT INTO repertoire_edge (repertoire_id, version, edge_id, move, is_good) VALUES
        ('london', 1, $EDGE_E4, 'e4', true),
        ('london', 1, $EDGE_D4, 'd4', false);
      INSERT INTO user_edge_repertoire_tag (user_id, edge_id, repertoire_id, is_deleted,
        deleted_at, updated_at, origin_device, device_seq, revision, is_good) VALUES
        ('user', $EDGE_E4, 'a', $STAMP, true),
        ('user', $EDGE_E4, 'b', $STAMP, false),
        ('user', $EDGE_E4, 'c', $STAMP, NULL);
      """
        .trimIndent()
  }
}
