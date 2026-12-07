package proj.memorchess.axl.server.auth.users

import java.sql.Connection
import java.sql.Timestamp
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.db.inTransaction

/**
 * The MemorChess accounts and the upstream logins attached to them. Logins with the same verified
 * email share one account.
 *
 * @param ioDispatcher Where the blocking JDBC work runs.
 */
internal class UserStore(
  private val dataSource: DataSource,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val clock: () -> Instant,
) {

  /**
   * The account of [identity]: its own when the login is known, else the oldest account holding the
   * same verified email, else a new account. A known login gets its email and name updated.
   */
  suspend fun resolve(identity: UpstreamIdentity): UserId =
    dataSource.inTransaction(ioDispatcher) { connection ->
      // Identity first, then email: every transaction takes the locks in the same order.
      connection.advisoryLock("identity:${identity.provider.wireName}:${identity.upstreamId.value}")
      val verified = (identity.email as? UpstreamEmail.Verified)?.email
      verified?.let { connection.advisoryLock("email:${it.value}") }
      val now = Timestamp.from(clock().toJavaInstant())
      connection.knownUser(identity)?.also { connection.updateIdentity(identity) }
        ?: (verified?.let { connection.oldestUserWithVerifiedEmail(it) } ?: connection.newUser(now))
          .also { connection.insertIdentity(identity, it, now) }
    }

  /** The display name of the [provider] login of [userId], or `null` when it has none. */
  suspend fun displayName(userId: UserId, provider: UpstreamProvider): String? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          SELECT display_name FROM user_identity
          WHERE user_id = ? AND provider = ?
          ORDER BY created_at DESC
          LIMIT 1
          """,
        )
        .use { statement ->
          statement.setObject(1, UUID.fromString(userId.value))
          statement.setString(2, provider.wireName)
          statement.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
        }
    }

  private fun Connection.advisoryLock(key: String) {
    prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))").use {
      it.setString(1, key)
      it.execute()
    }
  }

  private fun Connection.knownUser(identity: UpstreamIdentity): UserId? =
    prepareStatement("SELECT user_id FROM user_identity WHERE provider = ? AND upstream_id = ?")
      .use { statement ->
        statement.setString(1, identity.provider.wireName)
        statement.setString(2, identity.upstreamId.value)
        statement.executeQuery().use { rows ->
          if (rows.next()) UserId(rows.getObject(1, UUID::class.java).toString()) else null
        }
      }

  private fun Connection.updateIdentity(identity: UpstreamIdentity) {
    prepareStatement(
        """
        UPDATE user_identity SET email = ?, email_verified = ?, display_name = ?
        WHERE provider = ? AND upstream_id = ?
        """,
      )
      .use { statement ->
        statement.setString(1, identity.email?.email?.value)
        statement.setBoolean(2, identity.email is UpstreamEmail.Verified)
        statement.setString(3, identity.displayName)
        statement.setString(4, identity.provider.wireName)
        statement.setString(5, identity.upstreamId.value)
        statement.executeUpdate()
      }
  }

  private fun Connection.oldestUserWithVerifiedEmail(email: Email): UserId? =
    prepareStatement(
        """
        SELECT u.id FROM user_identity i JOIN app_user u ON u.id = i.user_id
        WHERE i.email_verified AND i.email = ?
        ORDER BY u.created_at, u.id
        LIMIT 1
        """,
      )
      .use { statement ->
        statement.setString(1, email.value)
        statement.executeQuery().use { rows ->
          if (rows.next()) UserId(rows.getObject(1, UUID::class.java).toString()) else null
        }
      }

  private fun Connection.newUser(now: Timestamp): UserId {
    val id = UUID.randomUUID()
    prepareStatement("INSERT INTO app_user (id, created_at) VALUES (?, ?)").use { statement ->
      statement.setObject(1, id)
      statement.setTimestamp(2, now)
      statement.executeUpdate()
    }
    return UserId(id.toString())
  }

  private fun Connection.insertIdentity(
    identity: UpstreamIdentity,
    userId: UserId,
    now: Timestamp,
  ) {
    prepareStatement(
        """
        INSERT INTO user_identity
          (provider, upstream_id, user_id, email, email_verified, display_name, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
      )
      .use { statement ->
        statement.setString(1, identity.provider.wireName)
        statement.setString(2, identity.upstreamId.value)
        statement.setObject(3, UUID.fromString(userId.value))
        statement.setString(4, identity.email?.email?.value)
        statement.setBoolean(5, identity.email is UpstreamEmail.Verified)
        statement.setString(6, identity.displayName)
        statement.setTimestamp(7, now)
        statement.executeUpdate()
      }
  }
}
