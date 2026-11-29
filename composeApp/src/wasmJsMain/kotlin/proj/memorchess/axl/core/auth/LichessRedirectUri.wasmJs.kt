package proj.memorchess.axl.core.auth

import kotlinx.browser.window

/** Redirect URI built from the page origin, so the popup can return to the same origin. */
actual val LICHESS_REDIRECT_URI: String
  get() = "${window.location.origin}/oauth-callback"
