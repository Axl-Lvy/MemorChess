package proj.memorchess.axl.core.auth

import proj.memorchess.axl.AndroidContextProvider

actual val SYNC_CLIENT_ID: String = "memorchess-android"

actual val SYNC_REDIRECT_URI: String
  get() = redirectUriFor(AndroidContextProvider.context.packageName)
