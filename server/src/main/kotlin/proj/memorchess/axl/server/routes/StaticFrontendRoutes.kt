package proj.memorchess.axl.server.routes

import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.http.content.staticFiles
import io.ktor.server.response.header
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.io.File

/** How long a content-hashed static asset may be cached, in seconds: one year. */
private const val HASHED_ASSET_MAX_AGE_SECONDS = 31_536_000

/** Matches the content-hashed `composeApp` and `styles` bundle files, safe to cache forever. */
private val HASHED_ASSET_PATTERN = Regex("""(composeApp|styles)\.[0-9a-f]{20}\.(js|css)""")

/**
 * Path of the sync OIDC redirect URI, kept in sync by hand with the client's `SYNC_REDIRECT_PATH`.
 */
internal const val SYNC_OAUTH_CALLBACK_PATH = "/sync-oauth-callback"

/**
 * Path of the Lichess OAuth redirect URI, kept in sync by hand with `LICHESS_REDIRECT_URI` in
 * `LichessRedirectUri.wasmJs.kt`.
 */
internal const val LICHESS_OAUTH_CALLBACK_PATH = "/oauth-callback"

/**
 * Name of the `BroadcastChannel` the OAuth callback page and the client share, kept in sync by hand
 * with `OAUTH_BROADCAST_CHANNEL_NAME` in `OAuthLauncher.wasmJs.kt`.
 */
private const val BROADCAST_CHANNEL_NAME = "memorchess-oauth"

/**
 * Body served at [LICHESS_OAUTH_CALLBACK_PATH]. It broadcasts its URL on a [BROADCAST_CHANNEL_NAME]
 * `BroadcastChannel` and closes itself.
 *
 * A `BroadcastChannel` is used because Chrome detaches the popup from `window.opener` once it
 * visits `lichess.org`, so nothing keyed on the window relationship can reach the opener
 * afterwards.
 */
private const val LICHESS_OAUTH_CALLBACK_BODY =
  "<!doctype html><title>MemorChess</title><script>" +
    "var c=new BroadcastChannel('$BROADCAST_CHANNEL_NAME');" +
    "c.postMessage({href:location.href});" +
    "c.close();" +
    "window.close();" +
    "</script>"

/**
 * Serves the compiled wasmJs frontend bundle from [staticDir]. A `null` [staticDir] disables it.
 */
internal fun Application.staticFrontendModule(staticDir: File?) {
  if (staticDir == null) return
  routing { staticFrontendRoutes(staticDir) }
}

/**
 * Mounts the frontend bundle at `/`. Hashed bundle files are cached for a year; everything else,
 * `index.html` included, is revalidated on every request.
 *
 * [SYNC_OAUTH_CALLBACK_PATH] serves the shell so the sign-in redirect can cold-boot there.
 * [LICHESS_OAUTH_CALLBACK_PATH] must answer with a real body: a 404 would leave the popup open, and
 * Firefox replaces an empty 4xx or 5xx body with its own error page, which never runs the script.
 */
internal fun Route.staticFrontendRoutes(staticDir: File) {
  get(SYNC_OAUTH_CALLBACK_PATH) {
    call.response.header(HttpHeaders.CacheControl, "no-cache")
    call.respondFile(File(staticDir, "index.html"))
  }
  get(LICHESS_OAUTH_CALLBACK_PATH) {
    call.response.header(HttpHeaders.CacheControl, "no-cache")
    call.respondText(LICHESS_OAUTH_CALLBACK_BODY, ContentType.Text.Html)
  }
  staticFiles("/", staticDir) {
    cacheControl { file ->
      if (file.extension == "wasm" || HASHED_ASSET_PATTERN.matches(file.name)) {
        listOf(CacheControl.MaxAge(maxAgeSeconds = HASHED_ASSET_MAX_AGE_SECONDS))
      } else {
        listOf(CacheControl.NoCache(visibility = null))
      }
    }
  }
}
