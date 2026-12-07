package proj.memorchess.axl.server.auth.issuer

import proj.memorchess.axl.server.auth.upstream.branding
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.sync.LiveCounts

/** Path the page fonts are served under. */
internal const val LOGIN_ASSETS_PATH = "/oauth/assets"

/**
 * The sign-in page in [locale]: one button per provider in [providers], each carrying [loginId].
 */
internal fun loginPage(
  loginId: LoginId,
  providers: Collection<UpstreamProvider>,
  locale: LoginLocale,
): String {
  val strings = locale.strings
  val buttons =
    providers
      .sortedBy { it.ordinal }
      .joinToString("\n") { provider ->
        val brand = provider.branding
        val note =
          if (brand.unlocksExplorer) "<small>${strings.explorerNote.html()}</small>" else ""
        """<a class="provider" href="/oauth/upstream/${provider.wireName}?login=${loginId.value.html()}">""" +
          """<span class="glyph" style="background:${brand.badgeColor}">${brand.logoSvg}</span>""" +
          """<span class="label">${"${strings.continueWith} ${brand.name}".html()}$note</span>""" +
          """<span class="arrow" aria-hidden="true">›</span></a>"""
      }
  return page(
    locale,
    strings.title,
    """<p class="lead">${strings.lead.html()}</p><nav class="providers">$buttons</nav>""",
  )
}

/**
 * What the confirm page shows: the [login] of [provider] that already has its own account holding
 * [counts], and the [target] account it would merge into. [fits] is whether the merge stays within
 * every cap.
 */
internal data class MergeView(
  val target: String,
  val provider: UpstreamProvider,
  val login: String,
  val counts: LiveCounts,
  val fits: Boolean,
)

/**
 * The page in [locale] that asks before merging the account of [view]'s login. It posts
 * [confirmation] back with the decision, and offers only cancel when the merge does not fit.
 */
internal fun confirmPage(
  confirmation: LinkConfirmation,
  view: MergeView,
  locale: LoginLocale,
): String {
  val strings = locale.strings
  val question =
    strings.mergeBody.fill(
      "provider" to view.provider.branding.name,
      "login" to view.login,
      "positions" to view.counts.positions.toString(),
      "moves" to view.counts.moves.toString(),
      "repertoires" to view.counts.repertoires.toString(),
      "target" to view.target,
    )
  val overCap = if (view.fits) "" else """<p class="lead warn">${strings.mergeOverCap.html()}</p>"""
  val merge =
    if (!view.fits) ""
    else
      """<button class="provider primary" type="submit" name="decision" value="merge">""" +
        """<span class="label">${strings.mergeConfirm.html()}</span></button>"""
  val cancel =
    """<button class="provider" type="submit" name="decision" value="cancel">""" +
      """<span class="label">${strings.mergeCancel.html()}</span></button>"""
  return page(
    locale,
    strings.mergeTitle,
    """<p class="lead">$question</p>$overCap""" +
      """<form class="providers" method="post" action="/oauth/link/confirm">""" +
      """<input type="hidden" name="confirmation" value="${confirmation.value.html()}">""" +
      """$merge$cancel</form>""",
  )
}

/** The page shown in [locale] when a sign-in cannot go on, with nothing to send back to the app. */
internal fun errorPage(locale: LoginLocale): String =
  page(
    locale,
    locale.strings.errorTitle,
    """<p class="lead">${locale.strings.errorLead.html()}</p>""",
    error = true,
  )

private fun page(locale: LoginLocale, title: String, body: String, error: Boolean = false): String =
  """
  <!DOCTYPE html>
  <html lang="${locale.htmlLang}">
  <head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="color-scheme" content="dark light">
  <meta name="referrer" content="no-referrer">
  <title>${title.html()} · MemorChess</title>
  <style>$STYLE</style>
  </head>
  <body${if (error) " class=\"error\"" else ""}>
  <main>
  <div class="brand"><div class="mark">M</div><div class="wordmark">Memor<span>Chess</span></div></div>
  <h1>${title.html()}</h1>
  $body
  </main>
  </body>
  </html>
  """
    .trimIndent()

/**
 * This template HTML-escaped, with each `{name}` replaced in one pass by its escaped value, so a
 * value that holds a placeholder stays as it is.
 */
private fun String.fill(vararg values: Pair<String, String>): String {
  val byName = values.toMap()
  return Regex("""\{(\w+)}""").replace(html()) { match ->
    byName[match.groupValues[1]]?.html() ?: match.value
  }
}

private fun String.html(): String =
  buildString(length) {
    for (c in this@html) {
      when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&#39;")
        else -> append(c)
      }
    }
  }

private val STYLE =
  """
  @font-face{font-family:"Baloo 2";font-weight:800;src:url("$LOGIN_ASSETS_PATH/Baloo2-ExtraBold.ttf")}
  @font-face{font-family:Nunito;font-weight:400;src:url("$LOGIN_ASSETS_PATH/Nunito-Regular.ttf")}
  @font-face{font-family:Nunito;font-weight:700;src:url("$LOGIN_ASSETS_PATH/Nunito-Bold.ttf")}
  @font-face{font-family:Nunito;font-weight:800;src:url("$LOGIN_ASSETS_PATH/Nunito-ExtraBold.ttf")}
  :root{--bg:#120A22;--bg2:#1A1030;--panel:#1E1338;--panel2:#271A45;--line:#2E1D52;--ink:#F8F4FF;--ink2:#C9BCE8;--ink3:#8B7BB0;--action:#B99BFF;--on-action:#180A2E;--progress:#B4F542;--streak:#FF4FA3}
  @media (prefers-color-scheme: light){:root{--bg:#F4F0FF;--bg2:#FFFFFF;--panel:#FFFFFF;--panel2:#F4F0FF;--line:#E4DAFB;--ink:#1A1030;--ink2:#4A3A6B;--ink3:#6F6191;--action:#6D28D9;--on-action:#FFFFFF;--progress:#6D28D9}}
  *{box-sizing:border-box}
  html,body{margin:0;min-height:100%}
  body{min-height:100vh;background:radial-gradient(120% 60% at 50% 0%,var(--bg2),var(--bg) 70%) fixed;color:var(--ink);font-family:Nunito,system-ui,sans-serif}
  main{max-width:420px;margin:0 auto;padding:40px 24px 28px;display:flex;flex-direction:column}
  .brand{display:flex;align-items:center;gap:10px}
  .mark{width:40px;height:40px;border-radius:12px;background:var(--action);color:var(--on-action);display:grid;place-items:center;font-family:"Baloo 2",sans-serif;font-weight:800;font-size:22px}
  .wordmark{font-family:"Baloo 2",sans-serif;font-weight:800;font-size:22px}
  .wordmark span{color:var(--progress)}
  h1{font-family:"Baloo 2",sans-serif;font-weight:800;font-size:30px;line-height:1.1;margin:44px 0 10px}
  .error h1{color:var(--streak)}
  .lead{color:var(--ink2);font-size:16px;line-height:1.45;margin:0 0 32px}
  .providers{display:flex;flex-direction:column;gap:12px}
  .provider{display:flex;align-items:center;gap:14px;padding:10px 18px;min-height:56px;border-radius:16px;background:var(--panel);border:1px solid var(--line);color:var(--ink);text-decoration:none;font-weight:800;font-size:16px}
  .provider:hover,.provider:focus-visible{border-color:var(--action);outline:none;background:var(--panel2)}
  .glyph{flex:none;width:30px;height:30px;border-radius:10px;display:grid;place-items:center;border:1px solid var(--line)}
  .glyph svg{width:20px;height:20px}
  .label{display:flex;flex-direction:column;gap:2px}
  .label small{color:var(--ink3);font-weight:700;font-size:12px;line-height:1.3}
  .arrow{margin-left:auto;color:var(--ink3);font-size:20px}
  button.provider{width:100%;font:inherit;font-weight:800;text-align:left;cursor:pointer}
  .primary{background:var(--action);border-color:var(--action);color:var(--on-action)}
  .primary:hover,.primary:focus-visible{background:var(--action);color:var(--on-action)}
  .warn{color:var(--streak)}
  """
    .trimIndent()
