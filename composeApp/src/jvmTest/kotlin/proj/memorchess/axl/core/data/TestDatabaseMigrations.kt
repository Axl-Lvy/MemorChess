package proj.memorchess.axl.core.data

import androidx.room.testing.MigrationTestHelper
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
}
