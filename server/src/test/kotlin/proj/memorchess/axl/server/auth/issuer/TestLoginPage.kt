package proj.memorchess.axl.server.auth.issuer

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlin.test.Test
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.sync.LiveCounts

class TestLoginPage {

  private val loginId = LoginId("login-123")

  private val confirmation = LinkConfirmation("confirm-123")

  private val mergeView =
    MergeView(
      target = "ann@example.org",
      provider = UpstreamProvider.LICHESS,
      login = "magnus",
      counts = LiveCounts(positions = 120, moves = 340, repertoires = 3),
      fits = true,
    )

  private val allProviders =
    listOf(UpstreamProvider.LICHESS, UpstreamProvider.GOOGLE, UpstreamProvider.GITHUB)

  @Test
  fun `fr-FR then fr gives French`() {
    LoginLocale.fromAcceptLanguage("fr-FR,fr;q=0.9") shouldBe LoginLocale.FR
  }

  @Test
  fun `en-US, missing header, de, and garbage give English`() {
    LoginLocale.fromAcceptLanguage("en-US,en;q=0.9") shouldBe LoginLocale.EN
    LoginLocale.fromAcceptLanguage(null) shouldBe LoginLocale.EN
    LoginLocale.fromAcceptLanguage("") shouldBe LoginLocale.EN
    LoginLocale.fromAcceptLanguage("de-DE,de;q=0.9") shouldBe LoginLocale.EN
    LoginLocale.fromAcceptLanguage(";;q=,,==fr;q=abc") shouldBe LoginLocale.EN
  }

  @Test
  fun `fr after a higher-weighted en gives English`() {
    LoginLocale.fromAcceptLanguage("en;q=0.9, fr;q=0.8") shouldBe LoginLocale.EN
  }

  @Test
  fun `fr with a higher weight than an earlier en gives French`() {
    LoginLocale.fromAcceptLanguage("en;q=0.5, fr") shouldBe LoginLocale.FR
  }

  @Test
  fun `an unsupported first choice falls through to the next supported one`() {
    LoginLocale.fromAcceptLanguage("de, FR-ca;q=0.7, en;q=0.6") shouldBe LoginLocale.FR
  }

  @Test
  fun `a zero weight is never chosen`() {
    LoginLocale.fromAcceptLanguage("fr;q=0") shouldBe LoginLocale.EN
  }

  @Test
  fun `page links each provider with the login id`() {
    val page = loginPage(loginId, allProviders, LoginLocale.EN)

    page shouldContain """href="/oauth/upstream/lichess?login=login-123""""
    page shouldContain """href="/oauth/upstream/google?login=login-123""""
    page shouldContain """href="/oauth/upstream/github?login=login-123""""
  }

  @Test
  fun `page links only the configured providers`() {
    val page = loginPage(loginId, listOf(UpstreamProvider.GOOGLE), LoginLocale.EN)

    page shouldContain "/oauth/upstream/google"
    page shouldNotContain "/oauth/upstream/lichess"
    page shouldNotContain "/oauth/upstream/github"
  }

  @Test
  fun `english page uses the english copy`() {
    val page = loginPage(loginId, allProviders, LoginLocale.EN)

    page shouldContain """<html lang="en">"""
    page shouldContain "Sign in"
    page shouldContain "Sync your openings."
    page shouldContain "Continue with Lichess"
    page shouldContain "Also unlocks the explorer"
  }

  @Test
  fun `french page uses the french copy`() {
    val page = loginPage(loginId, allProviders, LoginLocale.FR)

    page shouldContain """<html lang="fr">"""
    page shouldContain "Connexion"
    page shouldContain "Synchronisez vos ouvertures."
    page shouldContain "Continuer avec GitHub"
    page shouldContain "Débloque aussi l&#39;explorateur"
  }

  @Test
  fun `error page uses the locale copy`() {
    errorPage(LoginLocale.EN) shouldContain "Link expired"
    errorPage(LoginLocale.FR) shouldContain """<html lang="fr">"""
  }

  @Test
  fun `page has no script and loads nothing from another origin`() {
    val pages =
      LoginLocale.entries.flatMap {
        listOf(
          loginPage(loginId, allProviders, it),
          errorPage(it),
          confirmPage(confirmation, mergeView, it),
        )
      }

    pages.forEach { page ->
      page shouldNotContain "<script"
      page shouldNotContain "://"
      page shouldContain "/oauth/assets/"
    }
  }

  @Test
  fun `the confirm page names the receiving account and the counts in English and French`() {
    confirmPage(confirmation, mergeView, LoginLocale.EN) shouldContain
      "This Lichess login, magnus, already has its own account: 120 positions, 340 moves, " +
        "3 repertoires. Merge it into ann@example.org?"
    confirmPage(confirmation, mergeView, LoginLocale.FR) shouldContain
      "Cette connexion Lichess, magnus, a déjà son propre compte : 120 positions, 340 coups, " +
        "3 répertoires. La fusionner dans ann@example.org ?"
  }

  @Test
  fun `the confirm page posts the confirmation with a merge and a cancel button`() {
    val page = confirmPage(confirmation, mergeView, LoginLocale.EN)

    page shouldContain """action="/oauth/link/confirm""""
    page shouldContain """name="confirmation" value="confirm-123""""
    page shouldContain "Merge into my account"
    page shouldContain "Cancel"
  }

  @Test
  fun `the confirm page over a cap explains it and offers only cancel`() {
    val page = confirmPage(confirmation, mergeView.copy(fits = false), LoginLocale.FR)

    page shouldContain "Ensemble, les deux comptes dépassent la limite. Rien n&#39;a été fusionné."
    page shouldNotContain "Fusionner dans mon compte"
    page shouldContain "Annuler"
  }

  @Test
  fun `the confirm page escapes the login and the account names`() {
    val page =
      confirmPage(
        confirmation,
        mergeView.copy(target = "<b>{login}</b>", login = "<script>x</script>"),
        LoginLocale.EN,
      )

    page shouldNotContain "<script>x"
    page shouldContain "&lt;script&gt;x&lt;/script&gt;"
    page shouldContain "&lt;b&gt;{login}&lt;/b&gt;"
  }
}
