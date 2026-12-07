package proj.memorchess.axl.core.auth

/**
 * Builds the platform's sync [AuthProvider]: popup sign in via [launcher], or a redirect on wasmJs.
 */
internal expect fun getPlatformSpecificSyncAuthProvider(
  oidcClient: OidcClient,
  tokenStore: OidcTokenStore,
  explorerTokenStore: OAuthTokenStore,
  linkClient: AccountLinkClient,
  launcher: OAuthLauncher,
  redirectUri: String,
  clientId: String,
): AuthProvider
