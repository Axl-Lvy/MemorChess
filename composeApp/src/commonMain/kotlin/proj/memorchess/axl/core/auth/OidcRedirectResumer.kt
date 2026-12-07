package proj.memorchess.axl.core.auth

import co.touchlab.kermit.Logger
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.sync_link_failed
import memorchess.composeapp.generated.resources.sync_sign_in_failed

/** What the startup cleanup step should do with the current URL. */
internal sealed class OidcRedirectDecision {
  /** The current path is not the sync redirect callback. */
  data object NotACallback : OidcRedirectDecision()

  /**
   * The callback. [cleanedUrl] replaces the address bar in every case; [exchange] is non-null only
   * when a token exchange should follow.
   */
  data class Callback(val cleanedUrl: String, val exchange: PendingExchange?) :
    OidcRedirectDecision()
}

/** A `code`/`codeVerifier` pair ready to exchange for tokens, and what the redirect was for. */
internal data class PendingExchange(
  val code: String,
  val codeVerifier: String,
  val purpose: OidcRedirectPurpose = OidcRedirectPurpose.SIGN_IN,
)

/** Decides the redirect handling from the URL and the pending record. [queryParams] is decoded. */
internal fun decideOidcRedirectExchange(
  currentPath: String,
  redirectPath: String,
  queryParams: Map<String, String>,
  pending: PendingOidcRedirect?,
): OidcRedirectDecision {
  if (currentPath != redirectPath) return OidcRedirectDecision.NotACallback
  val returnHash = pending?.returnHash.orEmpty()
  val cleanedUrl = "/$returnHash"
  val code = queryParams["code"]
  val state = queryParams["state"]
  val error = queryParams["error"]
  val exchange =
    if (error == null && pending != null && code != null && state == pending.state) {
      PendingExchange(code, pending.codeVerifier, pending.purpose)
    } else {
      null
    }
  return OidcRedirectDecision.Callback(cleanedUrl, exchange)
}

/**
 * Exchanges the code for tokens and returns how it went. A sign-in saves the tokens; a link keeps
 * the stored session. A Lichess login also signs the opening explorer in. The caller has already
 * cleared the pending record either way.
 */
internal suspend fun exchangeOidcRedirectCode(
  oidcClient: OidcClient,
  tokenStore: OidcTokenStore,
  explorerTokenStore: OAuthTokenStore,
  clientId: String,
  redirectUri: String,
  exchange: PendingExchange,
): SignInResult {
  val failure =
    when (exchange.purpose) {
      OidcRedirectPurpose.SIGN_IN -> Res.string.sync_sign_in_failed
      OidcRedirectPurpose.LINK -> Res.string.sync_link_failed
    }
  return when (
    val result =
      oidcClient.exchangeCode(clientId, redirectUri, exchange.code, exchange.codeVerifier)
  ) {
    is OidcTokenExchangeResult.Ok -> {
      if (exchange.purpose == OidcRedirectPurpose.SIGN_IN) {
        tokenStore.save(
          accessToken = result.accessToken,
          refreshToken = result.refreshToken,
          expiresAt = Clock.System.now() + result.expiresInSeconds.seconds,
          account = result.account,
        )
      }
      result.shareLichessSignIn(explorerTokenStore)
      SignInResult.Success
    }
    OidcTokenExchangeResult.Rejected -> {
      LOGGER.w { "Redirect code exchange rejected" }
      SignInResult.Failed(failure, "rejected")
    }
    is OidcTokenExchangeResult.Error -> {
      LOGGER.w { "Redirect code exchange failed: ${result.message}" }
      SignInResult.Failed(failure, result.message)
    }
  }
}

private val LOGGER = Logger.withTag("OidcRedirectResumer")
