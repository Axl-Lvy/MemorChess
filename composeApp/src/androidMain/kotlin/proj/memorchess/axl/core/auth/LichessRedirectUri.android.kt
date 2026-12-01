package proj.memorchess.axl.core.auth

import proj.memorchess.axl.AndroidContextProvider

actual val LICHESS_REDIRECT_URI: String
  get() = redirectUriFor(AndroidContextProvider.context.packageName)
