package proj.memorchess.axl.server.auth.link

import java.sql.Connection
import javax.sql.DataSource
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.issuer.GrantStore
import proj.memorchess.axl.server.auth.issuer.LINK_LIFETIME
import proj.memorchess.axl.server.auth.issuer.PendingLinkKey
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.db.inTransaction
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.sync.LiveCounts
import proj.memorchess.axl.server.sync.QuotaExceededException
import proj.memorchess.axl.server.sync.SyncStore

/** What [AccountLinker.complete] did. */
internal sealed interface LinkOutcome {
  /** The login now belongs to the target, with its former account merged in when it had one. */
  data object Linked : LinkOutcome

  /**
   * The link is unknown, expired, unconfirmed, for another account, or overtaken. Nothing changed.
   */
  data object Refused : LinkOutcome

  /** The merged account would exceed a per user cap. Nothing changed. */
  data object OverQuota : LinkOutcome
}

/**
 * Completes account links: gives a login to an account, and first merges the account that owned the
 * login into it.
 *
 * @param ioDispatcher Where the blocking JDBC work runs.
 */
internal class AccountLinker(
  private val dataSource: DataSource,
  private val syncStore: SyncStore,
  private val users: UserStore,
  private val grants: GrantStore,
  private val repertoires: RepertoireStore,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val clock: () -> Instant,
) {

  /** Completes the pending link [key] for [target], all at once or not at all. */
  suspend fun complete(key: PendingLinkKey, target: UserId): LinkOutcome =
    try {
      dataSource.inTransaction(ioDispatcher) { it.complete(key, target) }
    } catch (_: QuotaExceededException) {
      LinkOutcome.OverQuota
    }

  /** How much [source] holds, for the confirm page. */
  suspend fun counts(source: UserId): LiveCounts = syncStore.liveCounts(source)

  /** Whether merging [source] into [target] stays within every per user cap. */
  suspend fun fits(source: UserId, target: UserId): Boolean = syncStore.mergeFits(source, target)

  private fun Connection.complete(key: PendingLinkKey, target: UserId): LinkOutcome {
    val locked = grants.lockPendingLink(this, key) ?: return LinkOutcome.Refused
    val link = locked.link
    val source = link.source?.takeIf { it != target }
    val usable =
      link.target == target &&
        locked.createdAt >= clock() - LINK_LIFETIME &&
        (source == null || locked.confirmed)
    if (!usable) return LinkOutcome.Refused
    // Ascending order, so two links over the same pair of accounts cannot deadlock.
    val accounts = listOfNotNull(target, source).sortedBy { it.value }
    if (!accounts.all { users.lockActive(this, it) }) return LinkOutcome.Refused
    // The login may have changed hands since the callback; the user confirmed the owner seen then.
    val owner = users.lockedOwnerOf(this, link.identity)
    if (owner != null && owner != target && owner != source) return LinkOutcome.Refused
    if (source != null) {
      syncStore.mergeInto(this, source, target)
      repertoires.reassignAuthor(this, source, target)
      users.retireInto(this, source, target)
      grants.revokeUser(this, source)
    }
    users.attachIdentity(this, link.identity, target)
    grants.deletePendingLink(this, key)
    return LinkOutcome.Linked
  }
}
