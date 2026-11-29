package proj.memorchess.axl.core.sync

/** Which side of a comparison produced the winning row. */
enum class ResolutionSource {
  /** The caller's own copy won. The pushing side sends it; the applying side writes nothing. */
  LOCAL,

  /** The peer's copy won. The applying side writes it; the pushing side sends nothing. */
  REMOTE,
}

/** The outcome of reconciling one row. Only [resolve] constructs these. */
@ConsistentCopyVisibility
data class Resolution<T : SyncRow> internal constructor(val row: T, val source: ResolutionSource)

/**
 * Reconciles one row by last write wins. Both the client apply path and the server write path call
 * this, so the two cannot drift apart.
 *
 * A row present on one side only wins. For two versions by the same [SyncRow.originDevice], the
 * greater [SyncRow.deviceSeq] wins and [SyncRow.updatedAt] is ignored, since a device's clock can
 * move backwards. For different devices, the later [SyncRow.updatedAt] wins, ties going to the
 * greater [SyncRow.originDevice].
 *
 * The result must not depend on argument order, because each side must pick the same winner for
 * convergence. Deletion needs no branch: a tombstone is a row with [SyncRow.isDeleted] set and is
 * ordered like any other write.
 *
 * @param local The caller's own copy, or `null` when it holds none.
 * @param remote The peer's copy, or `null` when the peer holds none.
 * @throws IllegalArgumentException when both are `null`.
 */
fun <T : SyncRow> resolve(local: T?, remote: T?): Resolution<T> {
  require(local != null || remote != null) {
    "resolve called for a row that exists on neither side"
  }
  if (local == null) return Resolution(remote!!, ResolutionSource.REMOTE)
  if (remote == null) return Resolution(local, ResolutionSource.LOCAL)

  if (local.originDevice == remote.originDevice) {
    val bySeq = local.deviceSeq.compareTo(remote.deviceSeq)
    return if (bySeq >= 0) Resolution(local, ResolutionSource.LOCAL)
    else Resolution(remote, ResolutionSource.REMOTE)
  }

  val byTime = local.updatedAt.compareTo(remote.updatedAt)
  if (byTime != 0) {
    return if (byTime > 0) Resolution(local, ResolutionSource.LOCAL)
    else Resolution(remote, ResolutionSource.REMOTE)
  }

  val byDevice = local.originDevice.compareTo(remote.originDevice)
  return if (byDevice > 0) Resolution(local, ResolutionSource.LOCAL)
  else Resolution(remote, ResolutionSource.REMOTE)
}
