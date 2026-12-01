package proj.memorchess.axl.core.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import proj.memorchess.axl.core.data.explorer.ExplorerCacheDao
import proj.memorchess.axl.core.data.explorer.ExplorerCacheEntity

@Database(
  entities =
    [
      NodeEntity::class,
      MoveEntity::class,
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

internal fun getRoomDatabase(builder: RoomDatabase.Builder<CustomDatabase>): CustomDatabase {
  return builder
    .addMigrations(*ALL_MIGRATIONS.toTypedArray())
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
}
