package proj.memorchess.axl.core.config

import com.russhwolf.settings.Settings
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceIdentity
import proj.memorchess.axl.core.sync.DeviceSeq

/** The sync fields of one setting key. */
internal data class SettingSyncMetadata(
  val isDeleted: Boolean,
  val updatedAt: Instant,
  val originDevice: DeviceId,
  val deviceSeq: DeviceSeq,
)

/** Sync metadata for setting keys, stored beside each setting's value. */
class SettingSyncMetadataStore(
  private val settings: Settings,
  private val deviceIdentity: DeviceIdentity,
) {

  // Spinlock over the whole stamp, so concurrent stamps of one key cannot leave stale fields. Not
  // suspending, so stamp can be called from the synchronous ConfigItem.setValue and reset.
  private val lock = Mutex()

  /**
   * Stamps [key] as written now by this device. Returns the allocated `deviceSeq`, so the caller
   * can queue an outbox entry with the same sequence.
   */
  fun stamp(key: String, isDeleted: Boolean = false): DeviceSeq {
    while (!lock.tryLock()) {
      /* spin: the critical section is one deviceSeq allocation plus four Settings writes */
    }
    try {
      val seq = deviceIdentity.nextDeviceSeq()
      settings.putBoolean(isDeletedKey(key), isDeleted)
      settings.putString(originDeviceKey(key), deviceIdentity.originDevice.value)
      settings.putLong(deviceSeqKey(key), seq.value)
      // Written last: read() gates on updatedAt, so a crash mid-stamp leaves the old value visible.
      settings.putInstant(updatedAtKey(key), DateUtil.now())
      return seq
    } finally {
      lock.unlock()
    }
  }

  /** Reads [key]'s sync metadata, or `null` when it has never been [stamp]ed. */
  internal fun read(key: String): SettingSyncMetadata? {
    val updatedAt = settings.getInstantOrNull(updatedAtKey(key)) ?: return null
    val originDevice = settings.getStringOrNull(originDeviceKey(key)) ?: return null
    val deviceSeq = settings.getLongOrNull(deviceSeqKey(key)) ?: return null
    return SettingSyncMetadata(
      isDeleted = settings.getBoolean(isDeletedKey(key), false),
      updatedAt = updatedAt,
      originDevice = DeviceId(originDevice),
      deviceSeq = DeviceSeq(deviceSeq),
    )
  }

  private fun isDeletedKey(key: String) = "$key.sync.isDeleted"

  private fun updatedAtKey(key: String) = "$key.sync.updatedAt"

  private fun originDeviceKey(key: String) = "$key.sync.originDevice"

  private fun deviceSeqKey(key: String) = "$key.sync.deviceSeq"
}
