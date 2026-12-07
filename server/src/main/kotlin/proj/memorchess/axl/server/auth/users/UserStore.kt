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
      connection.advisoryLock(identityLockKey(identity))
      val verified = (identity.email as? UpstreamEmail.Verified)?.email
      verified?.let { connection.advisoryLock("email:${it.value}") }
      val now = Timestamp.from(clock().toJavaInstant())
      connection.knownUser(identity)?.also { connection.updateIdentity(identity) }
        ?: (verified?.let { connection.oldestUserWithVerifiedEmail(it) } ?: connection.newUser(now))
          .also { connection.insertIdentity(identity, it, now) }
    }

  /** The account that owns [identity], or `null` when no account has that login. */
  suspend fun ownerOf(identity: UpstreamIdentity): UserId? =
    dataSource.inTransaction(ioDispatcher) { it.knownUser(identity) }

  /**
   * Whether the tokens of [userId] are still good: `false` only once the account was merged into
   * another. A subject that is not an account id counts as active.
   */
  suspend fun isActive(userId: UserId): Boolean {
    val id = runCatching { UUID.fromString(userId.value) }.getOrNull() ?: return true
    return dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement("SELECT 1 FROM app_user WHERE id = ? AND merged_into IS NOT NULL")
        .use { statement ->
          statement.setObject(1, id)
          statement.executeQuery().use { rows -> !rows.next() }
        }
    }
  }

  /** The logins of [userId], oldest first, each named by its display name or else its email. */
  suspend fun signIns(userId: UserId): List<LinkedSignIn> =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          SELECT provider, COALESCE(display_name, email) FROM user_identity
          WHERE user_id = ?
          ORDER BY created_at, provider, upstream_id
          """,
        )
        .use { statement ->
          statement.setObject(1, UUID.fromString(userId.value))
          statement.executeQuery().use { rows ->
            buildList {
              while (rows.next()) {
                UpstreamProvider.fromWireName(rows.getString(1))?.let {
                  add(LinkedSignIn(it, rows.getString(2)))
                }
              }
            }
          }
        }
    }

  /**
   * The account that owns [identity], locked against another link of that login until the
   * transaction on [connection] ends. `null` when no account has it.
   */
  fun lockedOwnerOf(connection: Connection, identity: UpstreamIdentity): UserId? {
    connection.advisoryLock(identityLockKey(identity))
    return connection.knownUser(identity)
  }

  /**
   * Locks the account row of [userId] until the transaction on [connection] ends. Returns `false`
   * when the account does not exist or was merged into another.
   */
  fun lockActive(connection: Connection, userId: UserId): Boolean =
    connection
      // NO KEY UPDATE: a grant row inserted for this account checks its foreign key with KEY SHARE,
      // which this mode does not block, so a token grant never deadlocks against a link.
      .prepareStatement("SELECT merged_into IS NULL FROM app_user WHERE id = ? FOR NO KEY UPDATE")
      .use { statement ->
        statement.setObject(1, UUID.fromString(userId.value))
        statement.executeQuery().use { rows -> rows.next() && rows.getBoolean(1) }
      }

  /**
   * Gives [identity] to [target]: adds the login, or moves it there when another account has it.
   * Runs in the caller's transaction on [connection].
   */
  fun attachIdentity(connection: Connection, identity: UpstreamIdentity, target: UserId) {
    connection.advisoryLock(identityLockKey(identity))
    if (connection.knownUser(identity) == null) {
      connection.insertIdentity(identity, target, Timestamp.from(clock().toJavaInstant()))
      return
    }
    connection.updateIdentity(identity)
    connection
      .prepareStatement(
        "UPDATE user_identity SET user_id = ? WHERE provider = ? AND upstream_id = ?",
      )
      .use { statement ->
        statement.setObject(1, UUID.fromString(target.value))
        statement.setString(2, identity.provider.wireName)
        statement.setString(3, identity.upstreamId.value)
        statement.executeUpdate()
      }
  }

  /**
   * Moves every login of [source] to [target] and marks [source] as merged into it. Runs in the
   * caller's transaction on [connection].
   */
  fun retireInto(connection: Connection, source: UserId, target: UserId) {
    val sourceId = UUID.fromString(source.value)
    val targetId = UUID.fromString(target.value)
    connection.prepareStatement("UPDATE user_identity SET user_id = ? WHERE user_id = ?").use {
      it.setObject(1, targetId)
      it.setObject(2, sourceId)
      it.executeUpdate()
    }
    connection.prepareStatement("UPDATE app_user SET merged_into = ? WHERE id = ?").use {
      it.setObject(1, targetId)
      it.setObject(2, sourceId)
      it.executeUpdate()
    }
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

  private fun identityLockKey(identity: UpstreamIdentity): String =
    "identity:${identity.provider.wireName}:${identity.upstreamId.value}"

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
