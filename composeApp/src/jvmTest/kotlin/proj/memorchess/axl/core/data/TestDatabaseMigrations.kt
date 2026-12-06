package proj.memorchess.axl.core.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.kotest.matchers.shouldBe
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test

/** Room migrations from the baseline schema to [DATABASE_VERSION], checked against `schemas/`. */
class TestDatabaseMigrations {

  private val directory = createTempDirectory("room_migrations")

  private val helper =
    MigrationTestHelper(
      schemaDirectoryPath = Path("schemas"),
      databasePath = directory.resolve("migration.db"),
      driver = BundledSQLiteDriver(),
      databaseClass = CustomDatabase::class,
    )

  @OptIn(ExperimentalPathApi::class)
  @AfterTest
  fun tearDown() {
    directory.deleteRecursively()
  }

  @Test
  fun migratingFromTheBaselineReachesTheCurrentSchema() {
    helper.createDatabase(1).close()

    helper.runMigrationsAndValidate(DATABASE_VERSION, ALL_MIGRATIONS).close()
  }

  @Test
  fun theBaselineSchemaKeepsAnInsertedNode() {
    val connection = helper.createDatabase(1)
    connection.execSQL(
      "INSERT INTO NodeEntity (positionKey, dueDate, lastReview, firstReview, stability, " +
        "difficulty, reps, lapses, phase, step, depth, hasGoodOutgoing, createdAt, isDeleted, " +
        "updatedAt, originDevice, deviceSeq) " +
        "VALUES (x'01', 0, NULL, NULL, 0.0, 0.0, 0, 0, 'NEW', 0, 0, 0, 0, 0, 0, 'device', 1)",
    )
    connection.close()

    val migrated = helper.runMigrationsAndValidate(DATABASE_VERSION, ALL_MIGRATIONS)

    migrated.prepare("SELECT COUNT(*) FROM NodeEntity").use {
      it.step()
      it.getLong(0) shouldBe 1
    }
    migrated.close()
  }

  @Test
  fun migrationTurnsEveryStampedMoveIntoAHold() {
    val connection = helper.createDatabase(1)
    insertV1Nodes(connection, "01", "02", "03", "04", "05")
    insertV1Move(connection, "02", ownIsGood = "1", isDeleted = 0, device = "d", seq = 3)
    insertV1Move(connection, "03", ownIsGood = "NULL", isDeleted = 0, device = "d", seq = 4)
    insertV1Move(connection, "04", ownIsGood = "1", isDeleted = 1, device = "d", seq = 5)
    insertV1Move(connection, "05", ownIsGood = "NULL", isDeleted = 0, device = "", seq = 0)
    connection.close()

    val migrated = helper.runMigrationsAndValidate(DATABASE_VERSION, ALL_MIGRATIONS)

    val holds = mutableListOf<List<Long>>()
    migrated
      .prepare(
        "SELECT hex(destination), toRemember, isDeleted, deviceSeq FROM ManualHoldEntity " +
          "ORDER BY destination",
      )
      .use {
        while (it.step()) {
          holds += listOf(it.getText(0).toLong(16), it.getLong(1), it.getLong(2), it.getLong(3))
        }
      }
    holds shouldBe listOf(listOf(2L, 1L, 0L, 3L), listOf(3L, 0L, 1L, 4L), listOf(4L, 1L, 1L, 5L))
    val moveColumns = mutableSetOf<String>()
    migrated.prepare("PRAGMA table_info(MoveEntity)").use {
      while (it.step()) moveColumns += it.getText(1)
    }
    moveColumns.intersect(setOf("ownIsGood", "updatedAt", "originDevice", "deviceSeq")) shouldBe
      emptySet()
    migrated.close()
  }

  @Test
  fun migrationDropsDeletedMovesAndKeepsLiveOnes() {
    val connection = helper.createDatabase(1)
    insertV1Nodes(connection, "01", "02", "03", "04")
    insertV1Move(connection, "02", ownIsGood = "1", isDeleted = 0, device = "d", seq = 3)
    insertV1Move(connection, "03", ownIsGood = "1", isDeleted = 1, device = "d", seq = 4)
    insertV1Move(connection, "04", ownIsGood = "NULL", isDeleted = 1, device = "", seq = 0)
    connection.close()

    val migrated = helper.runMigrationsAndValidate(DATABASE_VERSION, ALL_MIGRATIONS)

    migrated.count("MoveEntity") shouldBe 1L
    migrated.count("ManualHoldEntity") shouldBe 2L
    val moveColumns = mutableSetOf<String>()
    migrated.prepare("PRAGMA table_info(MoveEntity)").use {
      while (it.step()) moveColumns += it.getText(1)
    }
    moveColumns.contains("isDeleted") shouldBe false
    migrated.close()
  }

  @Test
  fun migrationTwoToThreeKeepsMarkingsAndTheTrainableFlag() {
    val connection = helper.createDatabase(2)
    insertV2Node(connection, "01", hasGoodOutgoing = 1)
    insertV2Node(connection, "02", hasGoodOutgoing = 0)
    connection.execSQL(
      "INSERT INTO MoveEntity (origin, destination, move, isGood, createdAt) " +
        "VALUES (x'01', x'02', 'e4', 0, 0)",
    )
    connection.execSQL(
      "INSERT INTO ManualHoldEntity (origin, destination, move, isGood, isDeleted, updatedAt, " +
        "originDevice, deviceSeq) VALUES (x'01', x'02', 'e4', 0, 0, 0, 'd', 1)",
    )
    insertV2Tag(connection, "r1", isGood = "1")
    insertV2Tag(connection, "r2", isGood = "NULL")
    connection.close()

    val migrated = helper.runMigrationsAndValidate(DATABASE_VERSION, ALL_MIGRATIONS)

    migrated.longs("SELECT hasMoveToRemember FROM NodeEntity ORDER BY positionKey") shouldBe
      listOf(1L, 0L)
    migrated.longs("SELECT toRemember FROM MoveEntity") shouldBe listOf(0L)
    migrated.longs("SELECT toRemember FROM ManualHoldEntity") shouldBe listOf(0L)
    migrated.longs("SELECT toRemember FROM EdgeRepertoireTagEntity ORDER BY repertoireId") shouldBe
      listOf(1L, null)
    migrated.close()
  }

  private fun SQLiteConnection.longs(sql: String): List<Long?> =
    prepare(sql).use {
      buildList { while (it.step()) add(if (it.isNull(0)) null else it.getLong(0)) }
    }

  private fun insertV2Node(connection: SQLiteConnection, key: String, hasGoodOutgoing: Int) {
    connection.execSQL(
      "INSERT INTO NodeEntity (positionKey, dueDate, lastReview, firstReview, stability, " +
        "difficulty, reps, lapses, phase, step, depth, hasGoodOutgoing, createdAt, isDeleted, " +
        "updatedAt, originDevice, deviceSeq) VALUES (x'$key', 0, NULL, NULL, 0.0, 0.0, 0, 0, " +
        "'NEW', 0, 0, $hasGoodOutgoing, 0, 0, 0, 'device', 1)",
    )
  }

  private fun insertV2Tag(connection: SQLiteConnection, repertoireId: String, isGood: String) {
    connection.execSQL(
      "INSERT INTO EdgeRepertoireTagEntity (origin, destination, repertoireId, move, isGood, " +
        "isDeleted, updatedAt, originDevice, deviceSeq) " +
        "VALUES (x'01', x'02', '$repertoireId', 'e4', $isGood, 0, 0, 'd', 1)",
    )
  }

  private fun SQLiteConnection.count(table: String): Long =
    prepare("SELECT COUNT(*) FROM $table").use {
      it.step()
      it.getLong(0)
    }

  private fun insertV1Nodes(connection: SQLiteConnection, vararg keys: String) {
    for (key in keys) {
      connection.execSQL(
        "INSERT INTO NodeEntity (positionKey, dueDate, lastReview, firstReview, stability, " +
          "difficulty, reps, lapses, phase, step, depth, hasGoodOutgoing, createdAt, isDeleted, " +
          "updatedAt, originDevice, deviceSeq) " +
          "VALUES (x'$key', 0, NULL, NULL, 0.0, 0.0, 0, 0, 'NEW', 0, 0, 0, 0, 0, 0, 'device', 1)",
      )
    }
  }

  private fun insertV1Move(
    connection: SQLiteConnection,
    destination: String,
    ownIsGood: String,
    isDeleted: Int,
    device: String,
    seq: Long,
  ) {
    connection.execSQL(
      "INSERT INTO MoveEntity (origin, destination, move, isGood, ownIsGood, isDeleted, " +
        "createdAt, updatedAt, originDevice, deviceSeq) " +
        "VALUES (x'01', x'$destination', 'm$destination', 1, $ownIsGood, $isDeleted, 0, 0, " +
        "'$device', $seq)",
    )
  }
}
