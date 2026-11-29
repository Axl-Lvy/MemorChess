package proj.memorchess.axl.core.sync

import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid
import kotlinx.serialization.Serializable

/**
 * Id of one install taking part in sync, encoded as its bare string. Untrusted input goes through
 * [parseOrNull].
 */
@JvmInline
@Serializable
value class DeviceId(val value: String) : Comparable<DeviceId> {

  override fun compareTo(other: DeviceId): Int = value.compareTo(other.value)

  companion object {

    /** Origin the server stamps on erase tombstones. No device may claim it. */
    val ERASE_ORIGIN: DeviceId = DeviceId(Uuid.NIL.toString())

    /** A fresh random device id. */
    fun random(): DeviceId = DeviceId(Uuid.random().toString())

    /** The device [raw] names, or `null` when it is not a canonical UUID or is [ERASE_ORIGIN]. */
    fun parseOrNull(raw: String): DeviceId? {
      val uuid = Uuid.parseOrNull(raw) ?: return null
      if (uuid == Uuid.NIL || uuid.toString() != raw) return null
      return DeviceId(raw)
    }
  }
}
