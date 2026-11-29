package proj.memorchess.axl.core.sync

import kotlinx.browser.window

/** The web build syncs against the origin that serves it, so the origin is the base URL. */
actual val SYNC_BASE_URL: String
  get() = window.location.origin
