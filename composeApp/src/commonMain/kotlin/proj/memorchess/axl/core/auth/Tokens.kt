package proj.memorchess.axl.core.auth

import kotlin.jvm.JvmInline

/** Bearer token for the sync and publish API. [toString] is redacted. */
@JvmInline
value class AccessToken(val value: String) {
  override fun toString(): String = "AccessToken(redacted)"
}

/** Token exchanged with the issuer for a fresh [AccessToken]. [toString] is redacted. */
@JvmInline
value class RefreshToken(val value: String) {
  override fun toString(): String = "RefreshToken(redacted)"
}

/** Bearer token for the Lichess API. [toString] is redacted. */
@JvmInline
value class LichessToken(val value: String) {
  override fun toString(): String = "LichessToken(redacted)"
}
