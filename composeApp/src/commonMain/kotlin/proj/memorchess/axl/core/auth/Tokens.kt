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

/**
 * Single-use ticket that links the next sign-in to the signed in account. [toString] is redacted.
 */
@JvmInline
value class LinkTicket(val value: String) {
  override fun toString(): String = "LinkTicket(redacted)"
}

/** Bearer token for the Lichess API. [toString] is redacted. */
@JvmInline
value class LichessToken(val value: String) {
  override fun toString(): String = "LichessToken(redacted)"
}
