package proj.memorchess.axl.core.data

import androidx.room.Room
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import proj.memorchess.axl.core.sync.SyncJobStore
import proj.memorchess.axl.test_util.TestSettings

/** Runs [MoveHoldStampContract] against a real isolated SQLite database. */
class TestRoomMoveHoldStamp : MoveHoldStampContract() {

  private val database: CustomDatabase =
    getRoomDatabase(
      Room.databaseBuilder<CustomDatabase>(
        name =
          File(System.getProperty("java.io.tmpdir"), "room_hold_stamp_${UUID.randomUUID()}.db")
            .absolutePath,
      ),
      SyncJobStore(TestSettings()),
    )

  override suspend fun freshManager(): DatabaseQueryManager =
    NonJsLocalDatabaseQueryManager(database)

  @AfterTest
  fun tearDown() {
    database.close()
  }
}
