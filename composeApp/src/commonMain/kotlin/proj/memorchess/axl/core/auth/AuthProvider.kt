package proj.memorchess.axl.core.auth

import kotlinx.coroutines.flow.StateFlow

/**
 * Signs in and out against the OIDC issuer and hands out access tokens, refreshing them as needed.
 */
interface AuthProvider {

  /** Currently signed in account, or `null` when signed out. */
  val currentAccount: StateFlow<Account?>

  /** Runs the sign in flow. Safe to call repeatedly. Never returns on wasmJs: the page unloads. */
  suspend fun signIn(): SignInResult

  /**
   * Runs a sign in that adds its login to the signed in account, merging the account that login
   * already had. Keeps the current session. Never returns on wasmJs: the page unloads.
   */
  suspend fun linkSignIn(): SignInResult

  /** Clears the stored session locally. The issuer is not called; there is nothing to revoke. */
  fun signOut()

  /**
   * A valid access token, refreshed first if near expiry. A terminal failure clears the session.
   */
  suspend fun accessToken(): TokenResult

  /** Records that the server refused the current access token: the next [accessToken] refreshes. */
  fun markAccessTokenRejected()
}

/** A signed in account. [sub] is the stable identifier; [name] is for display only. */
data class Account(val sub: String, val name: String?)

/** Outcome of [AuthProvider.accessToken]. */
sealed class TokenResult {
  /** A valid access token. */
  data class Ok(val accessToken: AccessToken) : TokenResult()

  /** No session is stored at all; the caller was never signed in or has been signed out. */
  data object SignedOut : TokenResult()

  /** Refreshing the token failed. */
  sealed class Failed : TokenResult() {
    /** Network or server error. The session is still valid; retry later. */
    data object Transient : Failed()

    /** The refresh token was rejected by the issuer. The session has been cleared. */
    data object Terminal : Failed()
  }
}
