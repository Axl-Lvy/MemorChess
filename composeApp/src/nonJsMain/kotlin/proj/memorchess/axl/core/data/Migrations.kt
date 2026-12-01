package proj.memorchess.axl.core.data

import androidx.room.migration.Migration

/** Current Room schema version; a schema change bumps it and adds a migration. */
internal const val DATABASE_VERSION: Int = 1

/** File name of the Room database on every platform. */
internal const val DATABASE_FILE_NAME = "memorchess.db"

/** Manual migrations for the schema changes Room cannot derive as an `AutoMigration`. */
internal val ALL_MIGRATIONS: List<Migration> = emptyList()
