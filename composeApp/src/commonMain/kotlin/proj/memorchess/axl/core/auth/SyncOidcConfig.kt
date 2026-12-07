package proj.memorchess.axl.core.auth

import proj.memorchess.axl.core.sync.SYNC_BASE_URL

/** The OpenID Connect issuer the sync client authenticates against: the sync server itself. */
val SYNC_ISSUER: String
  get() = SYNC_BASE_URL

/** Client id presented to the issuer, one per platform. */
expect val SYNC_CLIENT_ID: String

/** Platform specific redirect URI passed to the issuer. Same shape as [LICHESS_REDIRECT_URI]. */
expect val SYNC_REDIRECT_URI: String

/** Path of the sync redirect. Kept separate so the startup check can use it before Koin exists. */
const val SYNC_REDIRECT_PATH: String = "/sync-oauth-callback"
