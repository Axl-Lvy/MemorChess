package proj.memorchess.axl.core.sync

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * How far ahead of server time a row's [SyncRow.updatedAt] may be and still be accepted. Ordinary
 * clock drift is seconds, so this only catches clocks that are wrong by hours or years.
 */
val SYNC_SKEW_TOLERANCE: Duration = 5.minutes

/**
 * Whether this row is further in the future than [SYNC_SKEW_TOLERANCE] allows, so must be refused.
 *
 * The row is refused rather than have its [SyncRow.updatedAt] clamped: a clamped row would diverge
 * from the author's copy permanently.
 */
fun SyncRow.isTooFarAhead(serverNow: Instant): Boolean = updatedAt > serverNow + SYNC_SKEW_TOLERANCE
