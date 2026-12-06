package proj.memorchess.axl.core.data

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Current Room schema version; a schema change bumps it and adds a migration. */
internal const val DATABASE_VERSION: Int = 3

/** File name of the Room database on every platform. */
internal const val DATABASE_FILE_NAME = "memorchess.db"

/**
 * Moves every manual hold out of `MoveEntity` into its own `ManualHoldEntity` table, then rebuilds
 * `MoveEntity` as a derived table that keeps no deleted row.
 */
internal val MIGRATION_1_2: Migration =
  object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
      connection.execSQL(
        "CREATE TABLE IF NOT EXISTS `ManualHoldEntity` (`origin` BLOB NOT NULL, " +
          "`destination` BLOB NOT NULL, `move` TEXT NOT NULL, `isGood` INTEGER NOT NULL, " +
          "`isDeleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
          "`originDevice` TEXT NOT NULL, `deviceSeq` INTEGER NOT NULL, " +
          "PRIMARY KEY(`origin`, `destination`))",
      )
      connection.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_ManualHoldEntity_destination` " +
          "ON `ManualHoldEntity` (`destination`)",
      )
      // A move nobody held stores the empty device id; a stamped move without an own marking is a
      // removed hold, so it becomes a tombstone.
      connection.execSQL(
        "INSERT INTO ManualHoldEntity (origin, destination, move, isGood, isDeleted, updatedAt, " +
          "originDevice, deviceSeq) " +
          "SELECT origin, destination, move, COALESCE(ownIsGood, 0), " +
          "CASE WHEN isDeleted = 1 OR ownIsGood IS NULL THEN 1 ELSE 0 END, " +
          "updatedAt, originDevice, deviceSeq FROM MoveEntity WHERE originDevice <> ''",
      )
      rebuildMovesAsDerived(connection)
    }
  }

/**
 * Rebuilds `MoveEntity` with only its live rows and without its hold and `isDeleted` columns, since
 * SQLite cannot drop an indexed column.
 */
private fun rebuildMovesAsDerived(connection: SQLiteConnection) {
  connection.execSQL(
    "CREATE TABLE `MoveEntity_new` (`origin` BLOB NOT NULL, `destination` BLOB NOT NULL, " +
      "`move` TEXT NOT NULL, `isGood` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
      "PRIMARY KEY(`origin`, `destination`))",
  )
  connection.execSQL(
    "INSERT INTO MoveEntity_new (origin, destination, move, isGood, createdAt) " +
      "SELECT origin, destination, move, isGood, createdAt FROM MoveEntity WHERE isDeleted = 0",
  )
  connection.execSQL("DROP TABLE MoveEntity")
  connection.execSQL("ALTER TABLE MoveEntity_new RENAME TO MoveEntity")
  connection.execSQL(
    "CREATE INDEX IF NOT EXISTS `index_MoveEntity_isGood` ON `MoveEntity` (`isGood`)",
  )
  connection.execSQL(
    "CREATE INDEX IF NOT EXISTS `index_MoveEntity_destination` ON `MoveEntity` (`destination`)",
  )
}

/**
 * Renames the move marking columns to `toRemember` and the trainable flag to `hasMoveToRemember`,
 * then recreates the indices on them under the names Room derives from the new columns.
 */
internal val MIGRATION_2_3: Migration =
  object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
      for (table in listOf("MoveEntity", "ManualHoldEntity", "EdgeRepertoireTagEntity")) {
        connection.execSQL("ALTER TABLE `$table` RENAME COLUMN `isGood` TO `toRemember`")
      }
      connection.execSQL(
        "ALTER TABLE `NodeEntity` RENAME COLUMN `hasGoodOutgoing` TO `hasMoveToRemember`",
      )
      connection.execSQL("DROP INDEX IF EXISTS `index_MoveEntity_isGood`")
      connection.execSQL("DROP INDEX IF EXISTS `index_NodeEntity_hasGoodOutgoing_phase_dueDate`")
      connection.execSQL(
        "DROP INDEX IF EXISTS `index_NodeEntity_hasGoodOutgoing_phase_dueDate_depth_createdAt`",
      )
      connection.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_MoveEntity_toRemember` ON `MoveEntity` (`toRemember`)",
      )
      connection.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_NodeEntity_hasMoveToRemember_phase_dueDate` " +
          "ON `NodeEntity` (`hasMoveToRemember`, `phase`, `dueDate`)",
      )
      connection.execSQL(
        "CREATE INDEX IF NOT EXISTS " +
          "`index_NodeEntity_hasMoveToRemember_phase_dueDate_depth_createdAt` " +
          "ON `NodeEntity` (`hasMoveToRemember`, `phase`, `dueDate`, `depth`, `createdAt`)",
      )
    }
  }

/** Manual migrations for the schema changes Room cannot derive as an `AutoMigration`. */
internal val ALL_MIGRATIONS: List<Migration> = listOf(MIGRATION_1_2, MIGRATION_2_3)
