package proj.memorchess.axl.server.auth.issuer

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlin.test.Test
import proj.memorchess.axl.server.auth.users.UpstreamProvider

class TestLoginPage {

  private val loginId = LoginId("login-123")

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
        listOf(loginPage(loginId, allProviders, it), errorPage(it))
      }

    pages.forEach { page ->
      page shouldNotContain "<script"
      page shouldNotContain "://"
      page shouldContain "/oauth/assets/"
    }
  }
}
