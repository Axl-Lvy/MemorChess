package proj.memorchess.axl.core.auth

/** The OpenID Connect issuer the sync client authenticates against. */
const val SYNC_ISSUER: String = "https://a2qj1s.logto.app/oidc"

/** API resource requested as the access token audience, so the issuer returns a JWT. */
const val SYNC_AUDIENCE: String = "https://api.memorchess.app"

/**
 * Client id presented to the issuer. wasmJs uses its own registration, since only that type gets
 * CORS.
 */
expect val SYNC_CLIENT_ID: String

/** Platform specific redirect URI passed to the issuer. Same shape as [LICHESS_REDIRECT_URI]. */
expect val SYNC_REDIRECT_URI: String

/** Path of the sync redirect. Kept separate so the startup check can use it before Koin exists. */
const val SYNC_REDIRECT_PATH: String = "/sync-oauth-callback"
