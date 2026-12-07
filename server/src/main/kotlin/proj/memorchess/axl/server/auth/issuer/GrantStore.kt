package proj.memorchess.axl.server.auth.issuer

import java.sql.Connection
import java.sql.ResultSet
import java.sql.Timestamp
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.upstream.SharedUpstreamToken
import proj.memorchess.axl.server.auth.users.Email
import proj.memorchess.axl.server.auth.users.UpstreamEmail
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.db.inTransaction

/** How long a client has to redeem an authorization code. */
internal val CODE_LIFETIME: Duration = 60.seconds

/** How long a sign-in may wait between the authorize request and the upstream callback. */
internal val PENDING_LOGIN_LIFETIME: Duration = 10.minutes

/** How long a link ticket and a pending link stay usable. */
internal val LINK_LIFETIME: Duration = 10.minutes

/** How long a refresh token family survives without a refresh. */
internal val REFRESH_IDLE_LIFETIME: Duration = 30.days

/** How long a refresh token family survives at most, however often it refreshes. */
internal val REFRESH_ABSOLUTE_LIFETIME: Duration = 180.days

/** How long a rotated refresh token still refreshes, for two tabs or a lost response. */
internal val REFRESH_GRACE_WINDOW: Duration = 30.seconds

/**
 * What a client asked for in its authorization request.
 *
 * @property linkTarget The account the sign-in links its login to, when the request carried a link
 *   ticket.
 */
internal data class PendingLogin(
  val clientId: ClientId,
  val redirectUri: RedirectUri,
  val codeChallenge: CodeChallenge,
  val clientState: ClientState,
  val linkTarget: UserId? = null,
)

/**
 * A link waiting for its code to be redeemed: [identity] goes to [target], and [source], the
 * account that owns it, is merged into [target] first.
 */
internal data class PendingLink(
  val login: PendingLogin,
  val target: UserId,
  val source: UserId?,
  val identity: UpstreamIdentity,
  val sharedToken: SharedUpstreamToken?,
)

/** A pending link read under a row lock, with what decides whether it may still complete. */
internal class LockedPendingLink(
  val link: PendingLink,
  val confirmed: Boolean,
  val createdAt: Instant,
)

/** A pending sign-in taken at the upstream callback, with the verifier of the upstream leg. */
internal data class ConsumedLogin(val login: PendingLogin, val upstreamVerifier: UpstreamVerifier)

/** Whom a redeemed authorization code was issued for, and through which upstream. */
internal data class RedeemedCode(
  val userId: UserId,
  val provider: UpstreamProvider,
  val sharedToken: SharedUpstreamToken? = null,
  val link: PendingLinkKey? = null,
)

/** Outcome of [GrantStore.rotate]. */
internal sealed interface RotateOutcome {
  /** The token was valid. [next] replaces it. */
  data class Rotated(
    val userId: UserId,
    val provider: UpstreamProvider,
    val next: IssuedRefreshToken,
  ) : RotateOutcome

  /** The token is unknown, expired, revoked, for another client, or was replayed too late. */
  data object Rejected : RotateOutcome
}

/**
 * The short-lived state of the sign-in flow: pending logins, authorization codes and refresh
 * tokens. Every secret is stored as its SHA-256.
 *
 * @param ioDispatcher Where the blocking JDBC work runs.
 */
internal class GrantStore(
  private val dataSource: DataSource,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val clock: () -> Instant,
) {

  /** Records what a client asked for and returns the id of the sign-in. */
  suspend fun createPendingLogin(login: PendingLogin): LoginId {
    val loginId = LoginId(newSecret())
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          INSERT INTO oauth_pending_login
            (login_hash, client_id, redirect_uri, code_challenge, client_state, created_at,
             link_user_id)
          VALUES (?, ?, ?, ?, ?, ?, ?)
          """,
        )
        .use { statement ->
          statement.setBytes(1, sha256(loginId.value))
          statement.setString(2, login.clientId.value)
          statement.setString(3, login.redirectUri.value)
          statement.setString(4, login.codeChallenge.value)
          statement.setString(5, login.clientState.value)
          statement.setTimestamp(6, now())
          statement.setObject(7, login.linkTarget?.let { UUID.fromString(it.value) })
          statement.executeUpdate()
        }
    }
    return loginId
  }

  /**
   * Starts the upstream leg of [loginId] with [provider], replacing any earlier choice. Returns the
   * verifier of that leg, or `null` when the sign-in is unknown or expired.
   */
  suspend fun startUpstream(loginId: LoginId, provider: UpstreamProvider): UpstreamVerifier? {
    val verifier = Pkce.newVerifier()
    val updated =
      dataSource.inTransaction(ioDispatcher) { connection ->
        connection
          .prepareStatement(
            """
            UPDATE oauth_pending_login SET provider = ?, upstream_verifier = ?
            WHERE login_hash = ? AND created_at >= ?
            """,
          )
          .use { statement ->
            statement.setString(1, provider.wireName)
            statement.setString(2, verifier.value)
            statement.setBytes(3, sha256(loginId.value))
            statement.setTimestamp(4, ago(PENDING_LOGIN_LIFETIME))
            statement.executeUpdate()
          }
      }
    return verifier.takeIf { updated == 1 }
  }

  /**
   * Takes the sign-in [loginId] once. Returns `null` when it is unknown, expired, not started, or
   * started with another provider than [provider]. The sign-in is gone either way.
   */
  suspend fun consumePendingLogin(loginId: LoginId, provider: UpstreamProvider): ConsumedLogin? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          DELETE FROM oauth_pending_login WHERE login_hash = ?
          RETURNING client_id, redirect_uri, code_challenge, client_state, provider,
            upstream_verifier, created_at, link_user_id
          """,
        )
        .use { statement ->
          statement.setBytes(1, sha256(loginId.value))
          statement.executeQuery().use { rows ->
            if (!rows.next()) return@use null
            val fresh = rows.instant(7) >= clock() - PENDING_LOGIN_LIFETIME
            val verifier = rows.getString(6)
            if (!fresh || rows.getString(5) != provider.wireName || verifier == null) {
              return@use null
            }
            val login = rows.pendingLogin().copy(linkTarget = rows.optionalUserId(8))
            ConsumedLogin(login, UpstreamVerifier(verifier))
          }
        }
    }

  /**
   * A single-use code for [userId], bound to what [login] asked for.
   *
   * @param link The pending link that redeeming the code completes.
   */
  suspend fun issueCode(
    login: PendingLogin,
    userId: UserId,
    provider: UpstreamProvider,
    sharedToken: SharedUpstreamToken? = null,
    link: PendingLinkKey? = null,
  ): AuthorizationCode {
    val code = AuthorizationCode(newSecret())
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          INSERT INTO oauth_authorization_code
            (code_hash, client_id, redirect_uri, code_challenge, user_id, provider,
             shared_upstream_token, created_at, pending_link_id)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
        )
        .use { statement ->
          statement.setBytes(1, sha256(code.value))
          statement.setString(2, login.clientId.value)
          statement.setString(3, login.redirectUri.value)
          statement.setString(4, login.codeChallenge.value)
          statement.setObject(5, UUID.fromString(userId.value))
          statement.setString(6, provider.wireName)
          statement.setString(7, sharedToken?.value)
          statement.setTimestamp(8, now())
          statement.setObject(9, link?.value)
          statement.executeUpdate()
        }
    }
    return code
  }

  /**
   * Redeems [code] once. Returns `null` when it is unknown, expired, or does not match [clientId],
   * [redirectUri] and [verifier]. Any attempt burns the code.
   */
  suspend fun redeemCode(
    code: AuthorizationCode,
    clientId: ClientId,
    redirectUri: RedirectUri,
    verifier: CodeVerifier,
  ): RedeemedCode? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          DELETE FROM oauth_authorization_code WHERE code_hash = ?
          RETURNING client_id, redirect_uri, code_challenge, user_id, provider, created_at,
            shared_upstream_token, pending_link_id
          """,
        )
        .use { statement ->
          statement.setBytes(1, sha256(code.value))
          statement.executeQuery().use { rows ->
            if (!rows.next()) return@use null
            val valid =
              rows.getString(1) == clientId.value &&
                rows.getString(2) == redirectUri.value &&
                Pkce.matches(verifier, CodeChallenge(rows.getString(3))) &&
                rows.instant(6) >= clock() - CODE_LIFETIME
            val provider = UpstreamProvider.fromWireName(rows.getString(5))
            if (!valid || provider == null) return@use null
            RedeemedCode(
              rows.userId(4),
              provider,
              rows.getString(7)?.let(::SharedUpstreamToken),
              rows.getObject(8, UUID::class.java)?.let(::PendingLinkKey),
            )
          }
        }
    }

  /** A single-use ticket that links the login of a later sign-in to [userId]. */
  suspend fun createLinkTicket(userId: UserId): LinkTicket {
    val ticket = LinkTicket(newSecret())
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          "INSERT INTO oauth_link_ticket (ticket_hash, user_id, created_at) VALUES (?, ?, ?)",
        )
        .use { statement ->
          statement.setBytes(1, sha256(ticket.value))
          statement.setObject(2, UUID.fromString(userId.value))
          statement.setTimestamp(3, now())
          statement.executeUpdate()
        }
    }
    return ticket
  }

  /**
   * Takes [ticket] once and returns the account it links to, or `null` when it is unknown, used or
   * older than [LINK_LIFETIME].
   */
  suspend fun redeemLinkTicket(ticket: LinkTicket): UserId? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          "DELETE FROM oauth_link_ticket WHERE ticket_hash = ? RETURNING user_id, created_at",
        )
        .use { statement ->
          statement.setBytes(1, sha256(ticket.value))
          statement.executeQuery().use { rows ->
            if (!rows.next() || rows.instant(2) < clock() - LINK_LIFETIME) return@use null
            rows.userId(1)
          }
        }
    }

  /**
   * Records [link] and returns its key and the secret the confirm page posts back. A link with a
   * source completes only once [confirmed].
   */
  suspend fun createPendingLink(
    link: PendingLink,
    confirmed: Boolean,
  ): Pair<PendingLinkKey, LinkConfirmation> {
    val key = PendingLinkKey(UUID.randomUUID())
    val confirmation = LinkConfirmation(newSecret())
    val identity = link.identity
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          INSERT INTO oauth_pending_link
            (id, confirm_hash, client_id, redirect_uri, code_challenge, client_state,
             target_user_id, source_user_id, provider, upstream_id, email, email_verified,
             display_name, shared_upstream_token, confirmed, created_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
        )
        .use { statement ->
          statement.setObject(1, key.value)
          statement.setBytes(2, sha256(confirmation.value))
          statement.setString(3, link.login.clientId.value)
          statement.setString(4, link.login.redirectUri.value)
          statement.setString(5, link.login.codeChallenge.value)
          statement.setString(6, link.login.clientState.value)
          statement.setObject(7, UUID.fromString(link.target.value))
          statement.setObject(8, link.source?.let { UUID.fromString(it.value) })
          statement.setString(9, identity.provider.wireName)
          statement.setString(10, identity.upstreamId.value)
          statement.setString(11, identity.email?.email?.value)
          statement.setBoolean(12, identity.email is UpstreamEmail.Verified)
          statement.setString(13, identity.displayName)
          statement.setString(14, link.sharedToken?.value)
          statement.setBoolean(15, confirmed)
          statement.setTimestamp(16, now())
          statement.executeUpdate()
        }
    }
    return key to confirmation
  }

  /** The unconfirmed pending link [confirmation] names, or `null` when it is unknown or expired. */
  suspend fun pendingLinkFor(confirmation: LinkConfirmation): Pair<PendingLinkKey, PendingLink>? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          SELECT $PENDING_LINK_COLUMNS FROM oauth_pending_link
          WHERE confirm_hash = ? AND NOT confirmed AND created_at >= ?
          """,
        )
        .use { statement ->
          statement.setBytes(1, sha256(confirmation.value))
          statement.setTimestamp(2, ago(LINK_LIFETIME))
          statement.executeQuery().use { rows -> rows.keyedPendingLink() }
        }
    }

  /**
   * Confirms the pending link [confirmation] names, once. Returns `null` when it is unknown,
   * expired or already confirmed.
   */
  suspend fun confirmPendingLink(
    confirmation: LinkConfirmation,
  ): Pair<PendingLinkKey, PendingLink>? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          """
          UPDATE oauth_pending_link SET confirmed = true
          WHERE confirm_hash = ? AND NOT confirmed AND created_at >= ?
          RETURNING $PENDING_LINK_COLUMNS
          """,
        )
        .use { statement ->
          statement.setBytes(1, sha256(confirmation.value))
          statement.setTimestamp(2, ago(LINK_LIFETIME))
          statement.executeQuery().use { rows -> rows.keyedPendingLink() }
        }
    }

  /** Deletes the pending link [confirmation] names and returns it, or `null` when it is unknown. */
  suspend fun cancelPendingLink(confirmation: LinkConfirmation): PendingLink? =
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection
        .prepareStatement(
          "DELETE FROM oauth_pending_link WHERE confirm_hash = ? RETURNING $PENDING_LINK_COLUMNS",
        )
        .use { statement ->
          statement.setBytes(1, sha256(confirmation.value))
          statement.executeQuery().use { rows -> rows.keyedPendingLink()?.second }
        }
    }

  /**
   * Reads the pending link [key] and locks it until the transaction on [connection] ends. `null`
   * when it is unknown.
   */
  fun lockPendingLink(connection: Connection, key: PendingLinkKey): LockedPendingLink? =
    connection
      .prepareStatement(
        "SELECT $PENDING_LINK_COLUMNS FROM oauth_pending_link WHERE id = ? FOR UPDATE",
      )
      .use { statement ->
        statement.setObject(1, key.value)
        statement.executeQuery().use { rows ->
          val link = rows.keyedPendingLink()?.second ?: return@use null
          LockedPendingLink(link, confirmed = rows.getBoolean(14), createdAt = rows.instant(15))
        }
      }

  /** Deletes the pending link [key] in the caller's transaction on [connection]. */
  fun deletePendingLink(connection: Connection, key: PendingLinkKey) {
    connection.prepareStatement("DELETE FROM oauth_pending_link WHERE id = ?").use {
      it.setObject(1, key.value)
      it.executeUpdate()
    }
  }

  /** A refresh token starting a new family for [userId] and [clientId]. */
  suspend fun issueRefreshToken(
    userId: UserId,
    clientId: ClientId,
    provider: UpstreamProvider,
  ): IssuedRefreshToken =
    dataSource.inTransaction(ioDispatcher) { connection ->
      val now = now()
      connection.insertRefreshToken(UUID.randomUUID(), userId, clientId, provider, now, now)
    }

  /**
   * Exchanges [token] for a new one in its family. A rotated token that comes back within
   * [REFRESH_GRACE_WINDOW] still rotates. One that comes back later revokes its whole family.
   */
  suspend fun rotate(token: IssuedRefreshToken, clientId: ClientId): RotateOutcome =
    dataSource.inTransaction(ioDispatcher) { connection ->
      val row = connection.lockedRefreshToken(token) ?: return@inTransaction RotateOutcome.Rejected
      val now = clock()
      val provider = UpstreamProvider.fromWireName(row.provider)
      val usable =
        row.clientId == clientId.value &&
          row.revokedAt == null &&
          provider != null &&
          now - row.lastUsedAt <= REFRESH_IDLE_LIFETIME &&
          now - row.familyCreatedAt <= REFRESH_ABSOLUTE_LIFETIME
      if (!usable) return@inTransaction RotateOutcome.Rejected
      if (row.rotatedAt != null && now - row.rotatedAt > REFRESH_GRACE_WINDOW) {
        connection.revokeFamily(row.familyId)
        return@inTransaction RotateOutcome.Rejected
      }
      if (row.rotatedAt == null) connection.markRotated(token)
      val next =
        connection.insertRefreshToken(
          row.familyId,
          row.userId,
          clientId,
          provider,
          familyCreatedAt = row.familyCreatedAt.toTimestamp(),
          now = now.toTimestamp(),
        )
      RotateOutcome.Rotated(row.userId, provider, next)
    }

  /**
   * Deletes expired codes, pending logins, link tickets and pending links, and refresh tokens that
   * can never refresh again.
   */
  suspend fun purgeExpired() {
    dataSource.inTransaction(ioDispatcher) { connection ->
      connection.deleteOlderThan("oauth_authorization_code", "created_at", ago(CODE_LIFETIME))
      connection.deleteOlderThan("oauth_pending_login", "created_at", ago(PENDING_LOGIN_LIFETIME))
      connection.deleteOlderThan("oauth_link_ticket", "created_at", ago(LINK_LIFETIME))
      connection.deleteOlderThan("oauth_pending_link", "created_at", ago(LINK_LIFETIME))
      connection
        .prepareStatement(
          """
          DELETE FROM oauth_refresh_token
          WHERE revoked_at IS NOT NULL OR last_used_at < ? OR family_created_at < ?
          """,
        )
        .use { statement ->
          statement.setTimestamp(1, ago(REFRESH_IDLE_LIFETIME))
          statement.setTimestamp(2, ago(REFRESH_ABSOLUTE_LIFETIME))
          statement.executeUpdate()
        }
    }
  }

  /**
   * Ends every grant of [userId]: revokes its refresh tokens and deletes its unredeemed codes, link
   * tickets, pending links and linking sign-ins. Runs in the caller's transaction on [connection].
   */
  fun revokeUser(connection: Connection, userId: UserId) {
    val id = UUID.fromString(userId.value)
    connection
      .prepareStatement(
        "UPDATE oauth_refresh_token SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
      )
      .use { statement ->
        statement.setTimestamp(1, now())
        statement.setObject(2, id)
        statement.executeUpdate()
      }
    for (sql in REVOKE_USER_DELETES) {
      connection.prepareStatement(sql).use { statement ->
        for (index in 1..sql.count { it == '?' }) statement.setObject(index, id)
        statement.executeUpdate()
      }
    }
  }

  private class RefreshRow(
    val familyId: UUID,
    val userId: UserId,
    val clientId: String,
    val provider: String,
    val familyCreatedAt: Instant,
    val lastUsedAt: Instant,
    val rotatedAt: Instant?,
    val revokedAt: Instant?,
  )

  private fun Connection.lockedRefreshToken(token: IssuedRefreshToken): RefreshRow? {
    val (familyId, userId) =
      prepareStatement("SELECT family_id, user_id FROM oauth_refresh_token WHERE token_hash = ?")
        .use {
          it.setBytes(1, sha256(token.value))
          it.executeQuery().use { rows ->
            if (rows.next())
              rows.getObject(1, UUID::class.java) to rows.getObject(2, UUID::class.java)
            else null
          }
        } ?: return null
    // The account before the family, as a link takes them, so the two cannot deadlock. A merged
    // account's family is refused even before its revocation commits.
    if (!accountActiveShared(userId)) return null
    // Locks the whole family, so two refreshes of one family run one after the other.
    prepareStatement("SELECT 1 FROM oauth_refresh_token WHERE family_id = ? FOR UPDATE").use {
      it.setObject(1, familyId)
      it.executeQuery().close()
    }
    return prepareStatement(
        """
        SELECT family_id, user_id, client_id, provider, family_created_at, last_used_at,
          rotated_at, revoked_at
        FROM oauth_refresh_token WHERE token_hash = ?
        """,
      )
      .use { statement ->
        statement.setBytes(1, sha256(token.value))
        statement.executeQuery().use { rows ->
          if (!rows.next()) return@use null
          RefreshRow(
            familyId = rows.getObject(1, UUID::class.java),
            userId = rows.userId(2),
            clientId = rows.getString(3),
            provider = rows.getString(4),
            familyCreatedAt = rows.instant(5),
            lastUsedAt = rows.instant(6),
            rotatedAt = rows.getTimestamp(7)?.toInstant()?.toKotlinInstant(),
            revokedAt = rows.getTimestamp(8)?.toInstant()?.toKotlinInstant(),
          )
        }
      }
  }

  /** Whether [userId] is an account that was not merged, read under a share lock on its row. */
  private fun Connection.accountActiveShared(userId: UUID): Boolean =
    prepareStatement("SELECT merged_into IS NULL FROM app_user WHERE id = ? FOR SHARE").use {
      it.setObject(1, userId)
      it.executeQuery().use { rows -> rows.next() && rows.getBoolean(1) }
    }

  private fun Connection.markRotated(token: IssuedRefreshToken) {
    prepareStatement(
        "UPDATE oauth_refresh_token SET rotated_at = ?, last_used_at = ? WHERE token_hash = ?",
      )
      .use { statement ->
        val now = now()
        statement.setTimestamp(1, now)
        statement.setTimestamp(2, now)
        statement.setBytes(3, sha256(token.value))
        statement.executeUpdate()
      }
  }

  private fun Connection.revokeFamily(familyId: UUID) {
    prepareStatement(
        "UPDATE oauth_refresh_token SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL",
      )
      .use { statement ->
        statement.setTimestamp(1, now())
        statement.setObject(2, familyId)
        statement.executeUpdate()
      }
  }

  private fun Connection.insertRefreshToken(
    familyId: UUID,
    userId: UserId,
    clientId: ClientId,
    provider: UpstreamProvider,
    familyCreatedAt: Timestamp,
    now: Timestamp,
  ): IssuedRefreshToken {
    val token = IssuedRefreshToken(newSecret())
    prepareStatement(
        """
        INSERT INTO oauth_refresh_token
          (token_hash, family_id, user_id, client_id, provider, family_created_at, last_used_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
      )
      .use { statement ->
        statement.setBytes(1, sha256(token.value))
        statement.setObject(2, familyId)
        statement.setObject(3, UUID.fromString(userId.value))
        statement.setString(4, clientId.value)
        statement.setString(5, provider.wireName)
        statement.setTimestamp(6, familyCreatedAt)
        statement.setTimestamp(7, now)
        statement.executeUpdate()
      }
    return token
  }

  // The table and column names are constants of this class, never caller input.
  private fun Connection.deleteOlderThan(table: String, column: String, cutoff: Timestamp) {
    prepareStatement("DELETE FROM $table WHERE $column < ?").use {
      it.setTimestamp(1, cutoff)
      it.executeUpdate()
    }
  }

  private fun now(): Timestamp = clock().toTimestamp()

  private fun ago(duration: Duration): Timestamp = (clock() - duration).toTimestamp()
}

/** What [GrantStore.revokeUser] deletes, each statement bound to the user id at every `?`. */
private val REVOKE_USER_DELETES =
  listOf(
    "DELETE FROM oauth_authorization_code WHERE user_id = ?",
    "DELETE FROM oauth_link_ticket WHERE user_id = ?",
    "DELETE FROM oauth_pending_link WHERE target_user_id = ? OR source_user_id = ?",
    "DELETE FROM oauth_pending_login WHERE link_user_id = ?",
  )

/** The columns [keyedPendingLink] reads, in its order. */
private const val PENDING_LINK_COLUMNS =
  "id, client_id, redirect_uri, code_challenge, client_state, target_user_id, source_user_id, " +
    "provider, upstream_id, email, email_verified, display_name, shared_upstream_token, " +
    "confirmed, created_at"

/**
 * The pending link on the next row of a [PENDING_LINK_COLUMNS] query, or `null` when there is no
 * row or it names an unknown provider.
 */
private fun ResultSet.keyedPendingLink(): Pair<PendingLinkKey, PendingLink>? {
  if (!next()) return null
  val provider = UpstreamProvider.fromWireName(getString(8)) ?: return null
  val target = userId(6)
  val email =
    getString(10)?.let(Email::parse)?.let {
      if (getBoolean(11)) UpstreamEmail.Verified(it) else UpstreamEmail.Unverified(it)
    }
  val login =
    PendingLogin(
      clientId = ClientId(getString(2)),
      redirectUri = RedirectUri(getString(3)),
      codeChallenge = CodeChallenge(getString(4)),
      clientState = ClientState(getString(5)),
      linkTarget = target,
    )
  val link =
    PendingLink(
      login = login,
      target = target,
      source = optionalUserId(7),
      identity = UpstreamIdentity(provider, UpstreamUserId(getString(9)), email, getString(12)),
      sharedToken = getString(13)?.let(::SharedUpstreamToken),
    )
  return PendingLinkKey(getObject(1, UUID::class.java)) to link
}

private fun Instant.toTimestamp(): Timestamp = Timestamp.from(toJavaInstant())

private fun ResultSet.instant(column: Int): Instant =
  getTimestamp(column).toInstant().toKotlinInstant()

private fun ResultSet.userId(column: Int): UserId =
  UserId(getObject(column, UUID::class.java).toString())

private fun ResultSet.optionalUserId(column: Int): UserId? =
  getObject(column, UUID::class.java)?.let { UserId(it.toString()) }

private fun ResultSet.pendingLogin(): PendingLogin =
  PendingLogin(
    clientId = ClientId(getString(1)),
    redirectUri = RedirectUri(getString(2)),
    codeChallenge = CodeChallenge(getString(3)),
    clientState = ClientState(getString(4)),
  )
