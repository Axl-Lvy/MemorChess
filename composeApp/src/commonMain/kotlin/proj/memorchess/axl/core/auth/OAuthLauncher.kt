package proj.memorchess.axl.core.auth

/**
 * Platform side of the OAuth flow: opens [authorizationUrl] in the browser and returns the code
 * from the redirect to [redirectUri], checking that its state equals [expectedState].
 */
expect class OAuthLauncher() {
  suspend fun launch(
    authorizationUrl: String,
    redirectUri: String,
    expectedState: String,
  ): OAuthLaunchResult
}

/** Outcome of [OAuthLauncher.launch]. */
sealed class OAuthLaunchResult {
  /** The user authorized the request; [code] is the authorization code. */
  data class Ok(val code: String) : OAuthLaunchResult()

  /** User cancelled or closed the browser before authorizing. */
  data object Cancelled : OAuthLaunchResult()

  /** Anything else: missing code, state mismatch, network, platform error. */
  data class Error(val error: OAuthLaunchError) : OAuthLaunchResult()
}

/** Reasons [OAuthLaunchResult.Error] can occur. */
enum class OAuthLaunchError {
  /** The redirect carried no `code` parameter. */
  MISSING_CODE,
  /** The redirect's `state` did not match the one we sent (possible CSRF). */
  STATE_MISMATCH,
  /** Could not open the system browser. */
  BROWSER_UNAVAILABLE,
  /** Implementation specific failure. */
  PLATFORM_ERROR,
}

/**
 * Lichess client id for the OAuth request. Lichess accepts any descriptive id for public clients.
 */
const val LICHESS_CLIENT_ID: String = "memorchess.app"

/** Platform specific redirect URI registered with Lichess. */
expect val LICHESS_REDIRECT_URI: String
