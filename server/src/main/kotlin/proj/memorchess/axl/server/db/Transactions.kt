package proj.memorchess.axl.server.db

import java.sql.Connection
import javax.sql.DataSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Runs [block] in one transaction on a pooled connection on [ioDispatcher], committing on success
 * and rolling back on any failure.
 */
internal suspend fun <T> DataSource.inTransaction(
  ioDispatcher: CoroutineDispatcher,
  block: (Connection) -> T,
): T =
  withContext(ioDispatcher) {
    connection.use { connection ->
      connection.autoCommit = false
      try {
        block(connection).also { connection.commit() }
      } catch (e: Exception) {
        connection.rollback()
        throw e
      }
    }
  }
