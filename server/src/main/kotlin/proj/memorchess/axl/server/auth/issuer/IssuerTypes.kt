package proj.memorchess.axl.server.auth.issuer

/** Id of a client registered with the issuer, as sent in `client_id`. */
@JvmInline internal value class ClientId(val value: String)

/** A signed JWT access token issued to a client. */
@JvmInline
internal value class SignedAccessToken(val value: String) {
  override fun toString(): String = "SignedAccessToken(redacted)"
}

/** A signed JWT ID token issued to a client, carrying the user's display name. */
@JvmInline
internal value class SignedIdToken(val value: String) {
  override fun toString(): String = "SignedIdToken(redacted)"
}
