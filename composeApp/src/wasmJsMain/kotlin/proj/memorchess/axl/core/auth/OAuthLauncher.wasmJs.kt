@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package proj.memorchess.axl.core.auth

import kotlin.time.Duration.Companion.minutes
import kotlinx.browser.window
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Web OAuth launcher. Opens [authorizationUrl] in a popup and waits for the callback page to
 * broadcast its URL on a `BroadcastChannel`.
 *
 * Popup state (`popup.closed`, `window.opener`) is not trusted: Chrome detaches the popup from its
 * opener once it navigates to lichess.org, and polling `popup.closed` reported every sign in as
 * cancelled within ~150ms. A popup closed by hand is only noticed at [SIGN_IN_TIMEOUT].
 *
 * A popup rather than a redirect keeps the flow in one suspend call. Browsers may block the popup
 * unless the call originates from a click handler.
 */
actual class OAuthLauncher {

  actual suspend fun launch(
    authorizationUrl: String,
    redirectUri: String,
    expectedState: String,
  ): OAuthLaunchResult {
    installMessageListener(redirectUri, expectedState)
    try {
      val popup =
        window.open(authorizationUrl, "memorchess_oauth", "popup=yes,width=600,height=700")
          ?: return OAuthLaunchResult.Error(OAuthLaunchError.BROWSER_UNAVAILABLE)
      val result =
        withTimeoutOrNull(SIGN_IN_TIMEOUT) {
          while (true) {
            val href = takeMatchedHref()
            if (href != null) {
              return@withTimeoutOrNull parseRedirect(href, expectedState)
            }
            delay(POLL_INTERVAL_MS)
          }
          @Suppress("UNREACHABLE_CODE") OAuthLaunchResult.Error(OAuthLaunchError.PLATFORM_ERROR)
        } ?: OAuthLaunchResult.Error(OAuthLaunchError.PLATFORM_ERROR)
      if (!popup.closed) popup.close()
      return result
    } finally {
      uninstallMessageListener()
    }
  }

  private fun parseRedirect(href: String, expectedState: String): OAuthLaunchResult {
    val queryStart = href.indexOf('?')
    if (queryStart < 0) return OAuthLaunchResult.Error(OAuthLaunchError.MISSING_CODE)
    val params =
      href
        .substring(queryStart + 1)
        .split('&')
        .mapNotNull {
          val idx = it.indexOf('=')
          if (idx <= 0) null else it.substring(0, idx) to decodeUriComponent(it.substring(idx + 1))
        }
        .toMap()
    val code = params["code"]
    val state = params["state"]
    return when {
      code == null -> OAuthLaunchResult.Error(OAuthLaunchError.MISSING_CODE)
      state != expectedState -> OAuthLaunchResult.Error(OAuthLaunchError.STATE_MISMATCH)
      else -> OAuthLaunchResult.Ok(code)
    }
  }

  private companion object {
    val SIGN_IN_TIMEOUT = 5.minutes
    const val POLL_INTERVAL_MS = 200L
  }
}

/**
 * Opens the `BroadcastChannel` for the callback URL, keeping only messages whose href starts with
 * [redirectUri] and carries [expectedState]. The state check matters because the channel is shared
 * by every attempt on the page, so a stale popup from an earlier attempt must be ignored. The
 * channel name is kept in sync by hand with `BROADCAST_CHANNEL_NAME` in the server's
 * `StaticFrontendRoutes.kt`. [takeMatchedHref] drains the capture; [uninstallMessageListener] tears
 * it down.
 */
private fun installMessageListener(redirectUri: String, expectedState: String): Unit =
  js(
    """{
      globalThis.__memorchessOAuthHref = null;
      globalThis.__memorchessOAuthChannel = new BroadcastChannel('memorchess-oauth');
      globalThis.__memorchessOAuthChannel.onmessage = function(event) {
        var href = event.data && event.data.href;
        if (
          typeof href === 'string' &&
          href.indexOf(redirectUri) === 0 &&
          href.indexOf('state=' + expectedState) > 0
        ) {
          globalThis.__memorchessOAuthHref = href;
        }
      };
    }""",
  )

/** Returns and clears the href captured by [installMessageListener], or `null` if none arrived. */
private fun takeMatchedHref(): String? =
  js(
    """{
      var href = globalThis.__memorchessOAuthHref;
      globalThis.__memorchessOAuthHref = null;
      return href || null;
    }""",
  )

private fun uninstallMessageListener(): Unit =
  js(
    """{
      if (globalThis.__memorchessOAuthChannel) {
        globalThis.__memorchessOAuthChannel.close();
        globalThis.__memorchessOAuthChannel = null;
      }
      globalThis.__memorchessOAuthHref = null;
    }""",
  )

private fun decodeUriComponent(value: String): String = decodeUriComponentJs(value)

private fun decodeUriComponentJs(value: String): String = js("globalThis.decodeURIComponent(value)")
