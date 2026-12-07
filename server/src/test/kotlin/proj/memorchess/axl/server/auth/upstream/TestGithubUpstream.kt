package proj.memorchess.axl.server.auth.upstream

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.server.auth.issuer.LoginId
import proj.memorchess.axl.server.auth.issuer.Pkce
import proj.memorchess.axl.server.auth.users.Email
import proj.memorchess.axl.server.auth.users.UpstreamEmail
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId

class TestGithubUpstream {

  private val callback = "https://issuer.test/oauth/callback/github"

  private val verifier = Pkce.newVerifier()

  private val tokenUrl = "https://github.com/login/oauth/access_token"

  private val userUrl = "https://api.github.com/user"

  private val emailsUrl = "https://api.github.com/user/emails"

  private val token =
    ok("""{"access_token":"gho_abc","token_type":"bearer","scope":"user:email"}""")

  private val user = ok("""{"id":583231,"login":"octocat","name":"The Octocat"}""")

  private fun upstream(http: FakeUpstreamHttp) =
    GithubUpstream(http.client, "github-client", ClientSecret("github-secret"))

  private fun withEmails(json: String) =
    FakeUpstreamHttp(mapOf(tokenUrl to token, userUrl to user, emailsUrl to ok(json)))

  @Test
  fun `authorization url carries client id, scopes, S256 challenge and state`() {
    val url =
      Url(
        upstream(FakeUpstreamHttp(emptyMap()))
          .authorizationUrl(LoginId("login-1"), verifier, callback),
      )

    url.toString() shouldContain "https://github.com/login/oauth/authorize?"
    url.parameters["client_id"] shouldBe "github-client"
    url.parameters["redirect_uri"] shouldBe callback
    url.parameters["scope"] shouldBe "read:user user:email"
    url.parameters["code_challenge_method"] shouldBe "S256"
    url.parameters["code_challenge"] shouldBe Pkce.challengeOf(verifier)
    url.parameters["state"] shouldBe "login-1"
  }

  @Test
  fun `primary verified email wins`() = runTest {
    val http =
      withEmails(
        """
        [{"email":"work@x.org","primary":false,"verified":true},
         {"email":"Octo@X.org","primary":true,"verified":true}]
        """,
      )

    val identity = upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity shouldBe
      UpstreamIdentity(
        UpstreamProvider.GITHUB,
        UpstreamUserId("583231"),
        UpstreamEmail.Verified(Email.parse("octo@x.org")!!),
        "octocat",
      )
  }

  @Test
  fun `verified non-primary email is used when no primary is verified`() = runTest {
    val http =
      withEmails(
        """
        [{"email":"primary@x.org","primary":true,"verified":false},
         {"email":"other@x.org","primary":false,"verified":true}]
        """,
      )

    val identity = upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity!!.email shouldBe UpstreamEmail.Verified(Email.parse("other@x.org")!!)
  }

  @Test
  fun `no verified email gives a null email`() = runTest {
    val http = withEmails("""[{"email":"primary@x.org","primary":true,"verified":false}]""")

    upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity!!.email shouldBe null
  }

  @Test
  fun `no email at all gives a null email`() = runTest {
    upstream(withEmails("[]"))
      .identify(UpstreamCode("c"), verifier, callback)
      ?.identity!!
      .email shouldBe null
  }

  @Test
  fun `numeric id becomes the upstream id string`() = runTest {
    val identity =
      upstream(withEmails("[]")).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity!!.upstreamId shouldBe UpstreamUserId("583231")
  }

  @Test
  fun `token request sends the client secret and the verifier and asks for json`() = runTest {
    val http = withEmails("[]")

    upstream(http).identify(UpstreamCode("the-code"), verifier, callback)?.identity

    val form = http.formSentTo(tokenUrl)
    form["code"] shouldBe "the-code"
    form["client_id"] shouldBe "github-client"
    form["client_secret"] shouldBe "github-secret"
    form["code_verifier"] shouldBe verifier.value
    form["redirect_uri"] shouldBe callback
    http.requests.first().headers[HttpHeaders.Accept] shouldBe "application/json"
  }

  @Test
  fun `api calls send a user agent`() = runTest {
    val http = withEmails("[]")

    upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity

    http.requests.drop(1).forEach { it.headers[HttpHeaders.UserAgent] shouldBe "MemorChess" }
  }

  @Test
  fun `an error answer with status 200 returns null`() = runTest {
    val http =
      FakeUpstreamHttp(
        mapOf(tokenUrl to ok("""{"error":"bad_verification_code","error_description":"x"}""")),
      )

    upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity shouldBe null
  }

  @Test
  fun `secrets never appear in toString`() {
    ClientSecret("github-secret").toString() shouldBe "ClientSecret(redacted)"
    UpstreamCode("c").toString() shouldBe "UpstreamCode(redacted)"
  }
}
