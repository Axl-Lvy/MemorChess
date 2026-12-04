package proj.memorchess.axl.core.data

import androidx.room.Room
import androidx.room.RoomDatabase
import proj.memorchess.axl.AndroidContextProvider

actual fun databaseBuilder(): RoomDatabase.Builder<CustomDatabase> {
  val appContext = AndroidContextProvider.context
  val dbFile = appContext.getDatabasePath(DATABASE_FILE_NAME)
  return Room.databaseBuilder<CustomDatabase>(context = appContext, name = dbFile.absolutePath)
}
