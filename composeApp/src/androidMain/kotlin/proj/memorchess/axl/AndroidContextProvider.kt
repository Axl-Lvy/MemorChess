package proj.memorchess.axl

import android.content.Context

/**
 * Holds the application [Context] for the Android actuals. The host app must call [initialize]
 * before composing [proj.memorchess.axl.ui.KoinStarterApp].
 */
object AndroidContextProvider {
  private var applicationContext: Context? = null

  /** Registers the application context of [context]. Safe to call multiple times. */
  fun initialize(context: Context) {
    applicationContext = context.applicationContext
  }

  /** The registered application context. */
  internal val context: Context
    get() =
      checkNotNull(applicationContext) {
        "AndroidContextProvider.initialize(context) was not called before using the library."
      }
}
