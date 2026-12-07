package proj.memorchess.axl.core.auth

internal actual fun getPlatformSpecificSyncAuthProvider(
  oidcClient: OidcClient,
  tokenStore: OidcTokenStore,
  explorerTokenStore: OAuthTokenStore,
  linkClient: AccountLinkClient,
  launcher: OAuthLauncher,
  redirectUri: String,
  clientId: String,
): AuthProvider =
  OidcSignInController(
    launcher = launcher,
    oidcClient = oidcClient,
    tokenStore = tokenStore,
    explorerTokenStore = explorerTokenStore,
    linkClient = linkClient,
    redirectUri = redirectUri,
    clientId = clientId,
  )
