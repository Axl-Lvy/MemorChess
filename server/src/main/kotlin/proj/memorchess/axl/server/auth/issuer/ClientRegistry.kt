package proj.memorchess.axl.server.auth.issuer

/** A first-party client and the exact redirect URIs it may receive a code at. */
internal data class RegisteredClient(val id: ClientId, val redirectUris: Set<RedirectUri>)

/**
 * Every client of the issuer. A new app redirect URI is added here, nowhere else. The web client
 * redirects under [issuer], since the server also serves the web app.
 */
internal class ClientRegistry(issuer: String) {

  private val clients =
    listOf(
        // Release and debug builds install side by side, each with its own scheme. The benchmark
        // build has no sign-in.
        client("memorchess-android", "app.memorchess://oauth", "app.memorchess.debug://oauth"),
        client("memorchess-ios", "app.memorchess://oauth"),
        client("memorchess-desktop", "http://127.0.0.1:9009/callback"),
        client("memorchess-web", "${issuer.trimEnd('/')}/sync-oauth-callback"),
      )
      .associateBy { it.id }

  /** The client registered as [id], or `null`. */
  fun find(id: ClientId): RegisteredClient? = clients[id]

  private fun client(id: String, vararg redirectUris: String) =
    RegisteredClient(ClientId(id), redirectUris.map(::RedirectUri).toSet())
}
