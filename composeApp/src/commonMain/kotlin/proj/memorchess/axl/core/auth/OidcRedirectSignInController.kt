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
  private val redirectUri: String,
  private val clientId: String,
  private val audience: String,
  private val navigate: (String) -> Unit,
  private val currentHash: () -> String,
) : AuthProvider by delegate {

  /** Saves the PKCE state and navigates away. The sign in completes on the next app start. */
  override suspend fun signIn(): SignInResult {
    val pkce = PkceGenerator.generate()
    val state = generateOidcState()
    pendingStore.save(PendingOidcRedirect(state, pkce.verifier, currentHash()))
    val authorizationUrl =
      oidcClient.buildAuthorizationUrl(
        clientId = clientId,
        redirectUri = redirectUri,
        codeChallenge = pkce.challenge,
        state = state,
        audience = audience,
      )
    navigate(authorizationUrl)
    awaitCancellation()
  }
}
