package proj.memorchess.axl.server.auth.upstream

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.http.HttpStatusCode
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

class TestGoogleUpstream {

  private val callback = "https://issuer.test/oauth/callback/google"

  private val verifier = Pkce.newVerifier()

  private val tokenUrl = "https://oauth2.googleapis.com/token"

  private fun upstream(http: FakeUpstreamHttp) =
    GoogleUpstream(http.client, "google-client", ClientSecret("google-secret"))

  private fun idToken(emailVerified: Boolean?, email: String? = "Ann@Gmail.com"): String =
    JWT.create()
      .withSubject("1098765")
      .withClaim("name", "Ann Example")
      .apply { if (email != null) withClaim("email", email) }
      .apply { if (emailVerified != null) withClaim("email_verified", emailVerified) }
      .sign(Algorithm.none())

  private fun tokenAnswer(idToken: String) =
    ok("""{"access_token":"ya29","expires_in":3599,"token_type":"Bearer","id_token":"$idToken"}""")

  @Test
  fun `authorization url carries client id, scopes, S256 challenge and state`() {
    val url =
      Url(
        upstream(FakeUpstreamHttp(emptyMap()))
          .authorizationUrl(LoginId("login-1"), verifier, callback),
      )

    url.toString() shouldContain "https://accounts.google.com/o/oauth2/v2/auth?"
    url.parameters["response_type"] shouldBe "code"
    url.parameters["client_id"] shouldBe "google-client"
    url.parameters["redirect_uri"] shouldBe callback
    url.parameters["scope"] shouldBe "openid email profile"
    url.parameters["code_challenge_method"] shouldBe "S256"
    url.parameters["code_challenge"] shouldBe Pkce.challengeOf(verifier)
    url.parameters["state"] shouldBe "login-1"
  }

  @Test
  fun `identify maps sub, name and email_verified true to Verified`() = runTest {
    val http = FakeUpstreamHttp(mapOf(tokenUrl to tokenAnswer(idToken(emailVerified = true))))

    val identity = upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity shouldBe
      UpstreamIdentity(
        UpstreamProvider.GOOGLE,
        UpstreamUserId("1098765"),
        UpstreamEmail.Verified(Email.parse("ann@gmail.com")!!),
        "Ann Example",
      )
  }

  @Test
  fun `email_verified false maps to Unverified`() = runTest {
    val http = FakeUpstreamHttp(mapOf(tokenUrl to tokenAnswer(idToken(emailVerified = false))))

    val identity = upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity!!.email shouldBe UpstreamEmail.Unverified(Email.parse("ann@gmail.com")!!)
  }

  @Test
  fun `missing email_verified maps to Unverified`() = runTest {
    val http = FakeUpstreamHttp(mapOf(tokenUrl to tokenAnswer(idToken(emailVerified = null))))

    val identity = upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity!!.email shouldBe UpstreamEmail.Unverified(Email.parse("ann@gmail.com")!!)
  }

  @Test
  fun `missing email gives a null email`() = runTest {
    val http =
      FakeUpstreamHttp(mapOf(tokenUrl to tokenAnswer(idToken(emailVerified = true, email = null))))

    upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity!!.email shouldBe null
  }

  @Test
  fun `token request sends the client secret and the verifier`() = runTest {
    val http = FakeUpstreamHttp(mapOf(tokenUrl to tokenAnswer(idToken(emailVerified = true))))

    upstream(http).identify(UpstreamCode("the-code"), verifier, callback)?.identity

    val form = http.formSentTo(tokenUrl)
    form["grant_type"] shouldBe "authorization_code"
    form["code"] shouldBe "the-code"
    form["client_id"] shouldBe "google-client"
    form["client_secret"] shouldBe "google-secret"
    form["code_verifier"] shouldBe verifier.value
    form["redirect_uri"] shouldBe callback
  }

  @Test
  fun `identify returns null when the token call fails`() = runTest {
    val http = FakeUpstreamHttp(mapOf(tokenUrl to FakeResponse(HttpStatusCode.BadRequest, "{}")))

    upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity shouldBe null
  }

  @Test
  fun `identify returns null when the answer has no id token`() = runTest {
    val http = FakeUpstreamHttp(mapOf(tokenUrl to ok("""{"access_token":"ya29"}""")))

    upstream(http).identify(UpstreamCode("c"), verifier, callback)?.identity shouldBe null
  }
}
