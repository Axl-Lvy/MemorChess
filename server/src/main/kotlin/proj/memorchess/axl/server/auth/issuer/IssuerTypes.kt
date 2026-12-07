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

/** Id of a pending sign-in, also sent to the upstream as its `state`. */
@JvmInline
internal value class LoginId(val value: String) {
  override fun toString(): String = "LoginId(redacted)"
}

/** A single-use authorization code the token endpoint exchanges for tokens. */
@JvmInline
internal value class AuthorizationCode(val value: String) {
  override fun toString(): String = "AuthorizationCode(redacted)"
}

/** An opaque refresh token issued to a client. */
@JvmInline
internal value class IssuedRefreshToken(val value: String) {
  override fun toString(): String = "IssuedRefreshToken(redacted)"
}

/** The PKCE verifier a client proves its authorization request with. */
@JvmInline
internal value class CodeVerifier(val value: String) {
  override fun toString(): String = "CodeVerifier(redacted)"
}

/** The PKCE verifier the issuer uses on its own leg to an upstream. */
@JvmInline
internal value class UpstreamVerifier(val value: String) {
  override fun toString(): String = "UpstreamVerifier(redacted)"
}

/** A redirect URI as a client sent it, compared exactly. */
@JvmInline internal value class RedirectUri(val value: String)

/** The S256 PKCE challenge of a client's authorization request. */
@JvmInline internal value class CodeChallenge(val value: String)

/** The `state` a client sent, returned to it unchanged. */
@JvmInline internal value class ClientState(val value: String)
