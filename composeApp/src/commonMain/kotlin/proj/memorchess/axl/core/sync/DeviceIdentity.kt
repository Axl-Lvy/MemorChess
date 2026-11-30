package proj.memorchess.axl.core.sync

import com.russhwolf.settings.Settings
import kotlinx.coroutines.sync.Mutex
import proj.memorchess.axl.core.data.WriteStamp

/**
 * The install's stable [originDevice] id and its monotonic write counter, which together break same
 * author conflicts between synced rows. [originDevice] survives a logout and is regenerated only
 * when local data is erased, because it identifies the install, not the account.
 */
class DeviceIdentity private constructor(private val settings: Settings?) {

  /** Opaque id of this install. Never displayed, never an identity. */
  val originDevice: DeviceId =
    settings?.let { s ->
      s.getStringOrNull(KEY_ORIGIN_DEVICE)?.let(DeviceId::parseOrNull)
        ?: DeviceId.random().also { s.putString(KEY_ORIGIN_DEVICE, it.value) }
    } ?: DeviceId.random()

  // A spinlock, since nextDeviceSeq is called from non-suspend code. The critical section is short.
  private val lock = Mutex()
  private var seq: Long = settings?.getLong(KEY_DEVICE_SEQ, 0L) ?: 0L
  private var reservedUpTo: Long = seq

  /**
   * Allocates the next strictly increasing sequence number. The counter is persisted in blocks of
   * [RESERVATION_BLOCK_SIZE], so a crash may skip numbers but never reuses one.
   */
  fun nextDeviceSeq(): DeviceSeq {
    while (!lock.tryLock()) {
      /* spin: the critical section below is a few var operations plus at most one Settings write */
    }
    try {
      if (seq >= reservedUpTo) {
        reservedUpTo += RESERVATION_BLOCK_SIZE
        settings?.putLong(KEY_DEVICE_SEQ, reservedUpTo)
      }
      seq += 1
      return DeviceSeq(seq)
    } finally {
      lock.unlock()
    }
  }

  /** A stamp for a new write by this install: its [originDevice] and the next seq. */
  fun nextStamp(): WriteStamp = WriteStamp(originDevice, nextDeviceSeq())

  companion object {
    private const val KEY_ORIGIN_DEVICE = "sync.originDevice"
    private const val KEY_DEVICE_SEQ = "sync.deviceSeq"

    /** Size of one durable reservation block. See [nextDeviceSeq]. */
    private const val RESERVATION_BLOCK_SIZE = 1000L

    /** An identity persisted in [settings], surviving restarts. */
    fun persisted(settings: Settings): DeviceIdentity = DeviceIdentity(settings)

    /** A non persisted identity, for throwaway stores and tests. */
    fun ephemeral(): DeviceIdentity = DeviceIdentity(null)
  }
}
