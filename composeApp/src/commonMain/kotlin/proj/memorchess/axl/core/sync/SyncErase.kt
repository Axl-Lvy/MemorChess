package proj.memorchess.axl.core.sync

import co.touchlab.kermit.Logger
import kotlin.coroutines.cancellation.CancellationException
import proj.memorchess.axl.core.auth.AuthProvider
import proj.memorchess.axl.core.auth.TokenResult

/** Outcome of [SyncEngine.eraseEverywhere]. */
sealed interface EraseOutcome {
  /**
   * Erased on the server and locally, or locally only when signed out. The device may lag until its
   * next pull if its local wipe failed.
   */
  data object Erased : EraseOutcome

  /** The session expired; nothing was deleted and the user must sign in again. */
  data object SignInRequired : EraseOutcome

  /**
   * The server could not be reached or refused the erase. Nothing was deleted locally; after a
   * timeout the server may still have erased.
   */
  data object Failed : EraseOutcome
}

/**
 * Erases synced data on the server, then locally. Signed out, it only erases locally and leaves a
 * reset pending in [jobStore] for the next sign in.
 */
internal suspend fun runErase(
  authProvider: AuthProvider,
  applier: SyncApplier,
  apiClient: SyncApiClient,
  deviceIdentity: DeviceIdentity,
  jobStore: SyncJobStore,
): EraseOutcome {
  val token =
    when (val result = authProvider.accessToken()) {
      is TokenResult.Ok -> result.accessToken
      TokenResult.SignedOut -> {
        applier.eraseAll()
        // Set after the wipe, so a reset is never reported while local rows remain.
        jobStore.resetPending = true
        return EraseOutcome.Erased
      }
      TokenResult.Failed.Terminal -> return EraseOutcome.SignInRequired
      TokenResult.Failed.Transient -> return EraseOutcome.Failed
    }

  val deviceId = deviceIdentity.originDevice
  // Registers without reporting a reset, so a device still holding rows is never believed wiped.
  val registered = apiClient.registerDevice(token, deviceId, currentPlatform(), afterReset = false)
  if (registered != SyncRegisterOutcome.Ok) {
    LOGGER.w { "Register before erase failed: $registered" }
    return EraseOutcome.Failed
  }

  val outcome = apiClient.erase(token, deviceId, deviceIdentity.nextDeviceSeq())
  if (outcome !is SyncEraseOutcome.Ok) {
    LOGGER.w { "Erase refused: $outcome" }
    return EraseOutcome.Failed
  }
  try {
    applier.eraseAll()
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    // The server erase is authoritative; this device converges when it pulls the tombstones.
    LOGGER.w(e) { "Local wipe after the server erase failed" }
  }
  return EraseOutcome.Erased
}

private val LOGGER = Logger.withTag("SyncErase")
