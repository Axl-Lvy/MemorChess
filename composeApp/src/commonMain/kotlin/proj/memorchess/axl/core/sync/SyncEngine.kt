package proj.memorchess.axl.core.sync

import co.touchlab.kermit.Logger
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import proj.memorchess.axl.core.auth.AccessToken
import proj.memorchess.axl.core.auth.AuthProvider
import proj.memorchess.axl.core.auth.TokenResult
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.DirtyKey
import proj.memorchess.axl.core.data.OutboxEntry

/**
 * Drives the sync push+pull cycle: debounces local writes, retries transient failures with backoff,
 * and pauses when the session has no valid auth.
 */
interface SyncEngine {
  /** Current job status, for the UI. */
  val status: StateFlow<SyncJobStatus>

  /** Starts the driving loop. Call once at app startup. */
  fun start()

  /** A local write happened. Non-suspending and safe to call from any thread/scope. */
  fun notifyDirty()

  /** The app came to the foreground; runs a cycle immediately. */
  fun onAppForeground()

  /** User requested an immediate sync; runs a cycle immediately. */
  fun syncNow()

  /**
   * Erases synced data on the server then locally, or locally only when signed out, then runs a
   * cycle on success. Nothing is deleted locally when the server erase fails. Waits for a running
   * cycle.
   */
  suspend fun eraseEverywhere(): EraseOutcome
}

/** Outcome of one push+pull cycle. */
internal sealed class CycleOutcome {
  data object Success : CycleOutcome()

  data object Transient : CycleOutcome()

  data object PausedNoAuth : CycleOutcome()

  /** The push would exceed the storage quota, so the engine pauses instead of retrying. */
  data object QuotaExceeded : CycleOutcome()

  /** The server requires a local wipe. Handled inside the cycle, which reports [Transient]. */
  data object ResyncRequired : CycleOutcome()
}

/** @param runErase The erase behind [eraseEverywhere]; never runs concurrently with [runCycle]. */
internal class DefaultSyncEngine(
  private val jobStore: SyncJobStore,
  private val scope: CoroutineScope,
  private val now: () -> Instant = { Clock.System.now() },
  private val runErase: suspend () -> EraseOutcome = { EraseOutcome.Failed },
  private val runCycle: suspend () -> CycleOutcome,
) : SyncEngine {

  private val _status = MutableStateFlow(SyncJobStatus.IDLE)
  override val status: StateFlow<SyncJobStatus> = _status.asStateFlow()

  private var burstStartedAt: Instant? = null
  private var timerJob: Job? = null
  private var pendingRetriggerDuringRun = false

  // Held by a running cycle and by an erase, so an erase never interleaves with a pull or a push.
  private val cycleMutex = Mutex()

  override fun start() {
    // A cycle already in flight must not be mistaken for a crashed one.
    if (_status.value == SyncJobStatus.RUNNING) return
    val stored = jobStore.read()
    val recovered =
      if (stored.status == SyncJobStatus.RUNNING) {
        // A stored RUNNING is left by a crashed process, so it restarts as scheduled.
        SyncJobState(SyncJobStatus.SCHEDULED, now(), attempt = stored.attempt)
      } else {
        stored
      }
    jobStore.write(recovered)
    _status.value = recovered.status
    when (recovered.status) {
      // BACKING_OFF too: its timer died with the old process, and notifyDirty ignores dirt then.
      SyncJobStatus.SCHEDULED,
      SyncJobStatus.BACKING_OFF -> scheduleTimer(recovered.nextAttemptAt ?: now())
      // Arms a heartbeat so an idle device still pulls and advances its garbage collection
      // watermark.
      SyncJobStatus.IDLE -> armHeartbeat()
      else -> Unit
    }
  }

  override fun notifyDirty() {
    when (_status.value) {
      SyncJobStatus.IDLE -> {
        burstStartedAt = now()
        schedule(DEBOUNCE)
      }
      SyncJobStatus.SCHEDULED -> {
        val cap = (burstStartedAt ?: now()) + BURST_CAP
        val proposed = now() + DEBOUNCE
        schedule(if (proposed < cap) DEBOUNCE else cap - now())
      }
      SyncJobStatus.RUNNING -> {
        // Picked up when the in-flight cycle finishes.
        pendingRetriggerDuringRun = true
      }
      SyncJobStatus.BACKING_OFF,
      SyncJobStatus.PAUSED_NO_AUTH,
      SyncJobStatus.PAUSED_QUOTA_EXCEEDED -> Unit // own timer/pause governs
    }
  }

  override fun onAppForeground() = runNow()

  override fun syncNow() = runNow()

  override suspend fun eraseEverywhere(): EraseOutcome {
    val outcome = cycleMutex.withLock { runErase() }
    // Pulls the erase's tombstones so this device acknowledges them.
    if (outcome == EraseOutcome.Erased) syncNow()
    return outcome
  }

  private fun runNow() {
    timerJob?.cancel()
    launchCycle()
  }

  private fun schedule(delayFromNow: Duration) {
    val at = now() + delayFromNow
    setState(SyncJobState(SyncJobStatus.SCHEDULED, at, attempt = jobStore.read().attempt))
    scheduleTimer(at)
  }

  private fun scheduleTimer(at: Instant) {
    timerJob?.cancel()
    timerJob = scope.launch {
      val wait = at - now()
      if (wait > Duration.ZERO) delay(wait)
      launchCycle()
    }
  }

  private fun launchCycle() {
    // The guard lives here because a timer can fire after its job was cancelled.
    if (_status.value == SyncJobStatus.RUNNING) {
      pendingRetriggerDuringRun = true
      return
    }
    setState(SyncJobState(SyncJobStatus.RUNNING, null, attempt = jobStore.read().attempt))
    // Cleared before the launch so a signal arriving before the body runs is not dropped.
    pendingRetriggerDuringRun = false
    scope.launch {
      val outcome =
        try {
          cycleMutex.withLock { runCycle() }
        } catch (e: Exception) {
          LOGGER.w(e) { "Sync cycle threw" }
          CycleOutcome.Transient
        }
      onCycleFinished(outcome)
    }
  }

  private fun onCycleFinished(outcome: CycleOutcome) {
    when (outcome) {
      CycleOutcome.Success -> {
        if (pendingRetriggerDuringRun) {
          burstStartedAt = now()
          schedule(DEBOUNCE)
        } else {
          burstStartedAt = null
          setState(SyncJobState.IDLE)
          armHeartbeat()
        }
      }
      CycleOutcome.Transient -> {
        val attempt = jobStore.read().attempt + 1
        val backoff = minOf(2.0.pow(attempt).seconds, MAX_BACKOFF)
        val at = now() + backoff
        setState(SyncJobState(SyncJobStatus.BACKING_OFF, at, attempt))
        scheduleTimer(at)
      }
      CycleOutcome.PausedNoAuth -> setState(SyncJobState(SyncJobStatus.PAUSED_NO_AUTH, null, 0))
      CycleOutcome.QuotaExceeded ->
        setState(SyncJobState(SyncJobStatus.PAUSED_QUOTA_EXCEEDED, null, 0))
      // Unreachable today, since runSyncCycle wipes and reports Transient. Kept as its own arm so
      // the compiler flags a future path that escapes.
      CycleOutcome.ResyncRequired -> onCycleFinished(CycleOutcome.Transient)
    }
  }

  /** Schedules the next heartbeat cycle, which only fires while idle. */
  private fun armHeartbeat() {
    timerJob?.cancel()
    timerJob = scope.launch {
      delay(HEARTBEAT)
      if (_status.value == SyncJobStatus.IDLE) launchCycle()
    }
  }

  private fun setState(state: SyncJobState) {
    jobStore.write(state)
    _status.value = state.status
  }

  private companion object {
    val DEBOUNCE = 2.seconds
    val BURST_CAP = 10.seconds
    val MAX_BACKOFF = 5.minutes
  }
}

private fun Double.pow(exp: Int): Double {
  var result = 1.0
  repeat(exp) { result *= this }
  return result
}

/**
 * Creates the sync engine wired to the real push+pull cycle. Settings are not synced yet: their
 * outbox entries are not pushed and pulled setting rows are not applied.
 */
fun SyncEngine(
  authProvider: AuthProvider,
  database: DatabaseQueryManager,
  applier: SyncApplier,
  apiClient: SyncApiClient,
  jobStore: SyncJobStore,
  deviceIdentity: DeviceIdentity,
  scope: CoroutineScope,
): SyncEngine =
  DefaultSyncEngine(
    jobStore,
    scope,
    runErase = { runErase(authProvider, applier, apiClient, deviceIdentity, jobStore) },
  ) {
    runSyncCycle(authProvider, database, applier, apiClient, deviceIdentity, jobStore)
  }

/**
 * How often an otherwise idle app runs a cycle.
 *
 * Its only constraint is staying comfortably shorter than the interval between the server's
 * collection runs, since it sets the floor on how stale a watermark can be when collection reads
 * it.
 */
internal val HEARTBEAT = 30.minutes

/** Largest batch pushed in one request, matching `:server`'s own `MAX_PUSH_ROWS` cap. */
internal const val MAX_PUSH_ROWS: Int = 2_000

/** Largest page requested per pull. */
internal const val PULL_LIMIT: Int = 500

internal suspend fun runSyncCycle(
  authProvider: AuthProvider,
  database: DatabaseQueryManager,
  applier: SyncApplier,
  apiClient: SyncApiClient,
  deviceIdentity: DeviceIdentity,
  jobStore: SyncJobStore,
): CycleOutcome {
  val token =
    when (val result = authProvider.accessToken()) {
      is TokenResult.Ok -> result.accessToken
      TokenResult.SignedOut -> return CycleOutcome.PausedNoAuth
      TokenResult.Failed.Terminal -> return CycleOutcome.PausedNoAuth
      TokenResult.Failed.Transient -> return CycleOutcome.Transient
    }

  queueEverythingOnAccountChange(authProvider, database, deviceIdentity, jobStore)

  val deviceId = deviceIdentity.originDevice
  var resyncRequired =
    registerDevice(token, deviceId, apiClient, jobStore, authProvider)?.let {
      if (it != CycleOutcome.ResyncRequired) return it
      true
    } ?: false

  var quotaExceeded = false
  if (!resyncRequired) {
    pushOutbox(token, deviceId, database, apiClient, authProvider)?.let {
      when (it) {
        CycleOutcome.ResyncRequired -> resyncRequired = true
        // Still pulls: a pull never raises quota use and acknowledges tombstones.
        CycleOutcome.QuotaExceeded -> quotaExceeded = true
        else -> return it
      }
    }
  }

  if (!resyncRequired) {
    pullAll(token, applier, apiClient, deviceId, authProvider)?.let {
      if (it != CycleOutcome.ResyncRequired) return it
      resyncRequired = true
    }
  }

  if (resyncRequired) {
    return resync(token, deviceId, database, applier, apiClient)
  }
  return if (quotaExceeded) CycleOutcome.QuotaExceeded else CycleOutcome.Success
}

/**
 * Queues every live row and reports a reset when the signed in account is not the one this device
 * last synced as. The server of the new account can hold none of this device's rows, and the outbox
 * alone pushes only the rows changed since the last sync.
 */
private suspend fun queueEverythingOnAccountChange(
  authProvider: AuthProvider,
  database: DatabaseQueryManager,
  deviceIdentity: DeviceIdentity,
  jobStore: SyncJobStore,
) {
  val sub = authProvider.currentAccount.value?.sub ?: return
  if (sub == jobStore.lastSyncedSub) return
  LOGGER.i { "Signed in account changed: queuing every live row" }
  database.markAllLiveDirty(deviceIdentity.nextDeviceSeq())
  jobStore.resetPending = true
  jobStore.lastSyncedSub = sub
}

/**
 * Marks the access token rejected, so the next cycle refreshes it, and stops this cycle. A refresh
 * the issuer refuses then signs the device out.
 */
private fun AuthProvider.tokenRejected(): CycleOutcome {
  markAccessTokenRejected()
  return CycleOutcome.Transient
}

/**
 * Registers this device, gating push and pull. Returns `null` on success, otherwise the
 * [CycleOutcome] that stops the cycle.
 */
private suspend fun registerDevice(
  token: AccessToken,
  deviceId: DeviceId,
  apiClient: SyncApiClient,
  jobStore: SyncJobStore,
  authProvider: AuthProvider,
): CycleOutcome? {
  val afterReset = jobStore.resetPending
  return when (
    val outcome = apiClient.registerDevice(token, deviceId, currentPlatform(), afterReset)
  ) {
    SyncRegisterOutcome.Ok -> {
      if (afterReset) jobStore.resetPending = false
      null
    }
    SyncRegisterOutcome.Unauthorized -> authProvider.tokenRejected()
    SyncRegisterOutcome.RateLimited -> CycleOutcome.Transient
    SyncRegisterOutcome.ResyncRequired -> CycleOutcome.ResyncRequired
    is SyncRegisterOutcome.Error -> {
      LOGGER.w { "Register failed: ${outcome.message}" }
      CycleOutcome.Transient
    }
  }
}

/**
 * Discards this device's sync state and reports the wipe to the server. Otherwise a device that
 * died before wiping would pull everything on top of stale rows and could push back a deleted row.
 */
private suspend fun resync(
  token: AccessToken,
  deviceId: DeviceId,
  database: DatabaseQueryManager,
  applier: SyncApplier,
  apiClient: SyncApiClient,
): CycleOutcome {
  LOGGER.w { "Server asked this device to resync from scratch" }
  applier.eraseAll()
  database.clearDirty(database.getOutbox())
  val reported = apiClient.registerDevice(token, deviceId, currentPlatform(), afterReset = true)
  if (reported != SyncRegisterOutcome.Ok) {
    LOGGER.w { "Reporting the wipe failed with $reported" }
  }
  // Transient either way: an unreported wipe is refused and reported again on the next cycle.
  return CycleOutcome.Transient
}

/** `null` on success; a [CycleOutcome] to stop the whole cycle on failure. */
private suspend fun pushOutbox(
  token: AccessToken,
  deviceId: DeviceId,
  database: DatabaseQueryManager,
  apiClient: SyncApiClient,
  authProvider: AuthProvider,
): CycleOutcome? {
  val outbox = database.getOutbox()
  if (outbox.isEmpty()) return null
  for (batch in outbox.chunked(MAX_PUSH_ROWS)) {
    val request = buildPushRequest(deviceId, database, batch)
    when (val outcome = apiClient.push(token, request)) {
      is SyncPushOutcome.Ok -> {
        // Rejected rows are cleared too: the server refuses them permanently, so retrying never
        // ends.
        database.clearDirty(batch)
      }
      SyncPushOutcome.Unauthorized -> return authProvider.tokenRejected()
      SyncPushOutcome.TooLarge -> return CycleOutcome.Transient
      SyncPushOutcome.RateLimited -> return CycleOutcome.Transient
      SyncPushOutcome.ResyncRequired -> return CycleOutcome.ResyncRequired
      SyncPushOutcome.QuotaExceeded -> {
        LOGGER.w { "Push refused: per user quota exceeded" }
        return CycleOutcome.QuotaExceeded
      }
      is SyncPushOutcome.Error -> {
        LOGGER.w { "Push batch failed: ${outcome.message}" }
        return CycleOutcome.Transient
      }
    }
  }
  return null
}

/**
 * Builds one push batch from the current local state of its outbox entries. Settings are skipped.
 */
private suspend fun buildPushRequest(
  deviceId: DeviceId,
  database: DatabaseQueryManager,
  batch: List<OutboxEntry>,
): SyncPushRequest {
  val nodes = mutableListOf<NodeSyncRow>()
  val edges = mutableListOf<EdgeSyncRow>()
  val repertoires = mutableListOf<RepertoireSyncRow>()
  val tags = mutableListOf<EdgeRepertoireTagSyncRow>()
  for (entry in batch) {
    when (val key = entry.key) {
      is DirtyKey.NodeKey -> {
        database.getPositionIncludingDeleted(key.positionKey)?.let { nodes += it.toNodeSyncRow() }
      }
      is DirtyKey.EdgeKey -> {
        database.getHoldIncludingDeleted(key.origin, key.destination)?.let {
          edges += it.toEdgeSyncRow()
        }
      }
      is DirtyKey.SettingKey -> Unit
      is DirtyKey.RepertoireKey -> {
        database.getRepertoireIncludingDeleted(key.repertoireId)?.let {
          repertoires += it.toRepertoireSyncRow()
        }
      }
      is DirtyKey.TagKey -> {
        database.getTagIncludingDeleted(key.origin, key.destination, key.repertoireId)?.let {
          tags += it.toEdgeRepertoireTagSyncRow()
        }
      }
    }
  }
  return SyncPushRequest(
    nodes = nodes,
    edges = edges,
    settings = emptyList(),
    repertoires = repertoires,
    tags = tags,
    device = deviceId,
  )
}

/** Applies every row of one pulled [page] through [applier]. */
private suspend fun applyPulledPage(page: SyncPullResponse, applier: SyncApplier) {
  for (node in page.nodes) applier.applyNode(node)
  for (edge in page.edges) applier.applyHold(edge)
  for (repertoire in page.repertoires) applier.applyRepertoire(repertoire)
  for (tag in page.tags) applier.applyTag(tag)
}

/** `null` on success; a [CycleOutcome] to stop the whole cycle on failure. */
private suspend fun pullAll(
  token: AccessToken,
  applier: SyncApplier,
  apiClient: SyncApiClient,
  deviceId: DeviceId,
  authProvider: AuthProvider,
): CycleOutcome? {
  // Token of the last applied page, sent back to acknowledge it. Null on the first request.
  var ack: String? = null
  while (true) {
    when (val outcome = apiClient.pull(token, deviceId, ack, PULL_LIMIT)) {
      is SyncPullOutcome.Ok -> {
        val page = outcome.response
        // Only an empty page ends the loop: it confirms the last page that carried rows.
        if (page.isEmpty()) return null
        applyPulledPage(page, applier)
        ack = page.pageToken
      }
      SyncPullOutcome.Unauthorized -> return authProvider.tokenRejected()
      SyncPullOutcome.RateLimited -> return CycleOutcome.Transient
      SyncPullOutcome.ResyncRequired -> return CycleOutcome.ResyncRequired
      is SyncPullOutcome.Error -> {
        LOGGER.w { "Pull failed: ${outcome.message}" }
        return CycleOutcome.Transient
      }
    }
  }
}

/** Whether this page carried no rows at all, which is what terminates the pull loop. */
private fun SyncPullResponse.isEmpty(): Boolean =
  nodes.isEmpty() &&
    edges.isEmpty() &&
    settings.isEmpty() &&
    repertoires.isEmpty() &&
    tags.isEmpty()

private val LOGGER = Logger.withTag("SyncEngine")
