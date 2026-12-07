package proj.memorchess.axl.server.auth.issuer

import proj.memorchess.axl.server.auth.users.UpstreamProvider

/** The sign-in page: one link per provider in [providers], each carrying [loginId]. */
internal fun loginPage(loginId: LoginId, providers: Collection<UpstreamProvider>): String =
  page(
    "Sign in to MemorChess",
    providers.joinToString("\n") {
      """<a href="/oauth/upstream/${it.wireName}?login=${loginId.value}">${it.wireName}</a>"""
    },
  )

/** The page shown when a sign-in cannot go on, with nothing to send back to the app. */
internal fun errorPage(): String =
  page(
    "Sign-in failed",
    "<p>This sign-in link is invalid or expired. Start again from the app.</p>",
  )

private fun page(title: String, body: String): String =
  """
  <!DOCTYPE html>
  <html lang="en">
  <head><meta charset="utf-8"><title>$title</title></head>
  <body><h1>$title</h1>
  $body
  </body>
  </html>
  """
    .trimIndent()
