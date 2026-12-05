package proj.memorchess.axl.core.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import proj.memorchess.axl.core.data.explorer.ExplorerCacheDao
import proj.memorchess.axl.core.data.explorer.ExplorerCacheEntity
import proj.memorchess.axl.core.sync.SyncJobStore

@Database(
  entities =
    [
      NodeEntity::class,
      MoveEntity::class,
      ManualHoldEntity::class,
      ExplorerCacheEntity::class,
      PendingNodeEntity::class,
      PendingMoveEntity::class,
      PendingRepertoireEntity::class,
      PendingTagEntity::class,
      PendingSettingEntity::class,
      DailyActivityEntity::class,
      RepertoireEntity::class,
      EdgeRepertoireTagEntity::class,
      NodeRepertoireTrainableEntity::class,
    ],
  version = DATABASE_VERSION,
  exportSchema = true,
  autoMigrations = [],
)
@TypeConverters(DateConverters::class)
@ConstructedBy(DatabaseConstructor::class)
abstract class CustomDatabase : RoomDatabase() {
  abstract fun getNodeEntityDao(): NodeEntityDao

  abstract fun getExplorerCacheDao(): ExplorerCacheDao

  abstract fun getPendingDao(): PendingDao

  abstract fun getDailyActivityDao(): DailyActivityDao

  abstract fun getRepertoireDao(): RepertoireDao
}

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object DatabaseConstructor : RoomDatabaseConstructor<CustomDatabase> {
  override fun initialize(): CustomDatabase
}

internal expect fun databaseBuilder(): RoomDatabase.Builder<CustomDatabase>

/**
 * Builds the database from [builder]. A newly created file marks a reset pending in [jobStore], so
 * the next sync downloads everything again. Blocks while it opens the file.
 */
internal fun getRoomDatabase(
  builder: RoomDatabase.Builder<CustomDatabase>,
  jobStore: SyncJobStore,
): CustomDatabase {
  val database =
    builder
      .addMigrations(*ALL_MIGRATIONS.toTypedArray())
      .addCallback(MarkResetOnCreate(jobStore))
      .setDriver(BundledSQLiteDriver())
      .setQueryCoroutineContext(Dispatchers.IO)
      .build()
  // Room opens the file lazily; opening it here marks the reset before a sync cycle reads the flag.
  runBlocking { database.useWriterConnection {} }
  return database
}

private class MarkResetOnCreate(private val jobStore: SyncJobStore) : RoomDatabase.Callback() {
  override fun onCreate(connection: SQLiteConnection) {
    jobStore.resetPending = true
  }
}
