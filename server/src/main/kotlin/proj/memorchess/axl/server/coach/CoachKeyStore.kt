package proj.memorchess.axl.server.coach

import java.sql.Timestamp
import javax.sql.DataSource
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import proj.memorchess.axl.core.coach.CoachKey
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.issuer.newSecret
import proj.memorchess.axl.server.auth.issuer.sha256
import proj.memorchess.axl.server.db.inTransaction

/** A key just created, and when. */
internal class CreatedCoachKey(val key: CoachKey, val createdAt: Instant)

/**
 * The coach key of each account. Only its hash is stored, so a key can be shown once.
 *
 * @param ioDispatcher Where the blocking JDBC work runs.
 */
internal class CoachKeyStore(
  private val dataSource: DataSource,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val clock: () -> Instant,
) {

  /** Gives [userId] a new key. The previous one stops working. */
  suspend fun create(userId: UserId): CreatedCoachKey {
    val created = CreatedCoachKey(CoachKey(CoachKey.PREFIX + newSecret()), clock())
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          "INSERT INTO coach_key (user_id, key_hash, created_at) VALUES (?, ?, ?) " +
            "ON CONFLICT (user_id) DO UPDATE " +
            "SET key_hash = EXCLUDED.key_hash, created_at = EXCLUDED.created_at",
        )
        .use { statement ->
          statement.setString(1, userId.value)
          statement.setBytes(2, sha256(created.key.value))
          statement.setTimestamp(3, Timestamp.from(created.createdAt.toJavaInstant()))
          statement.executeUpdate()
        }
    }
    return created
  }

  /** Makes the key of [userId] stop working, if there is one. */
  suspend fun revoke(userId: UserId) {
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection.prepareStatement("DELETE FROM coach_key WHERE user_id = ?").use { statement ->
        statement.setString(1, userId.value)
        statement.executeUpdate()
      }
    }
  }

  /** When the key of [userId] was created, or `null` when there is none. */
  suspend fun createdAt(userId: UserId): Instant? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection.prepareStatement("SELECT created_at FROM coach_key WHERE user_id = ?").use {
        statement ->
        statement.setString(1, userId.value)
        statement.executeQuery().use { rows ->
          if (rows.next()) rows.getTimestamp(1).toInstant().toKotlinInstant() else null
        }
      }
    }

  /** The account [key] belongs to, or `null` when it is unknown or was replaced or revoked. */
  suspend fun ownerOf(key: CoachKey): UserId? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection.prepareStatement("SELECT user_id FROM coach_key WHERE key_hash = ?").use {
        statement ->
        statement.setBytes(1, sha256(key.value))
        statement.executeQuery().use { rows ->
          if (rows.next()) UserId(rows.getString(1)) else null
        }
      }
    }
}
