package proj.memorchess.axl.core.auth

import kotlinx.coroutines.awaitCancellation

/**
 * wasmJs [AuthProvider] that signs in with a full page redirect, because Google's sign in page sets
 * a cross origin opener policy that breaks popup polling. Everything else is delegated to
 * [delegate].
 *
 * @param navigate Performs the page navigation.
 * @param currentHash Returns the page hash to come back to after sign in.
 */
internal class OidcRedirectSignInController(
  private val delegate: AuthProvider,
  private val oidcClient: OidcClient,
  private val pendingStore: PendingOidcRedirectStore,
  private val linkClient: AccountLinkClient,
  private val redirectUri: String,
  private val clientId: String,
  private val navigate: (String) -> Unit,
  private val currentHash: () -> String,
) : AuthProvider by delegate {

  /** Saves the PKCE state and navigates away. The sign in completes on the next app start. */
  override suspend fun signIn(): SignInResult = redirect(OidcRedirectPurpose.SIGN_IN, null)

  /** Gets a link ticket, then redirects like [signIn]. The link completes on the next app start. */
  override suspend fun linkSignIn(): SignInResult {
    val token = (delegate.accessToken() as? TokenResult.Ok)?.accessToken ?: return LINK_UNAVAILABLE
    val ticket = linkClient.createTicket(token) ?: return LINK_UNAVAILABLE
    return redirect(OidcRedirectPurpose.LINK, ticket)
  }

  private suspend fun redirect(purpose: OidcRedirectPurpose, linkTicket: LinkTicket?): Nothing {
    val pkce = PkceGenerator.generate()
    val state = generateOidcState()
    pendingStore.save(PendingOidcRedirect(state, pkce.verifier, currentHash(), purpose))
    val authorizationUrl =
      oidcClient.buildAuthorizationUrl(
        clientId = clientId,
        redirectUri = redirectUri,
        codeChallenge = pkce.challenge,
        state = state,
        linkTicket = linkTicket,
      )
    navigate(authorizationUrl)
    awaitCancellation()
  }
}
