package proj.memorchess.axl.core.sync

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/**
 * One install's write counter, encoded as its bare number. Only comparable between writes of the
 * same [DeviceId].
 */
@JvmInline
@Serializable
value class DeviceSeq(val value: Long) : Comparable<DeviceSeq> {

  override fun compareTo(other: DeviceSeq): Int = value.compareTo(other.value)

  companion object {

    /** The seq the server stamps on erase tombstones, always with [DeviceId.ERASE_ORIGIN]. */
    val ERASE: DeviceSeq = DeviceSeq(0L)
  }
}
