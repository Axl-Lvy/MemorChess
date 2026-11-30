package proj.memorchess.axl.core.sync

import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * Registers one device, and reports a completed local wipe.
 *
 * @property platform [DevicePlatform.wireName], kept as a plain string so a platform added by a
 *   newer client never breaks an older peer's decoding.
 * @property afterReset `true` only on the register call that follows a `410`, once the caller has
 *   wiped its synced local state.
 */
@Serializable
data class SyncDeviceRegisterRequest(val platform: String, val afterReset: Boolean = false)

/** Whether one device has confirmed committing everything its user has. */
@Serializable data class SyncDeviceStatusResponse(val synced: Boolean)

/**
 * Asks the server to erase everything its user has synced, on behalf of one device.
 *
 * @property device Canonical UUID of the calling device, which must be registered under the caller.
 */
@Serializable data class SyncEraseRequest(val device: DeviceId, val deviceSeq: DeviceSeq)

/**
 * Outcome of an erase.
 *
 * @property revision Highest revision assigned by the erase, or [Revision.ZERO] when nothing was
 *   live.
 */
@Serializable data class SyncEraseResponse(val serverTime: Instant, val revision: Revision)

/** Platforms a device can report. */
enum class DevicePlatform(val wireName: String) {

  /** Android, phone or tablet. */
  ANDROID("android"),

  /** iOS. */
  IOS("ios"),

  /** Desktop, on the JVM. */
  JVM("jvm"),

  /** The browser build, compiled to WebAssembly. */
  WASM_JS("wasmjs");

  companion object {

    /**
     * The platform [wireName] names, or `null` when this build does not know it. Returning `null`
     * keeps a platform added by a newer client from breaking an older peer.
     */
    fun fromWire(wireName: String): DevicePlatform? = entries.firstOrNull {
      it.wireName == wireName
    }
  }
}
