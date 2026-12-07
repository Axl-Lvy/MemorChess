package proj.memorchess.axl.server.auth.upstream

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

class TestLichessUpstream {

  private val callback = "https://issuer.test/oauth/callback/lichess"

  private val verifier = Pkce.newVerifier()

  private val token = ok("""{"token_type":"Bearer","access_token":"lio_abc","expires_in":3600}""")

  private val account = ok("""{"id":"magnusfan","username":"MagnusFan","perfs":{}}""")

  @Test
  fun `authorization url carries client id, S256 challenge, email read scope and state`() {
    val url =
      Url(
        LichessUpstream(FakeUpstreamHttp(emptyMap()).client)
          .authorizationUrl(LoginId("login-1"), verifier, callback),
      )

    url.toString() shouldContain "https://lichess.org/oauth?"
    url.parameters["response_type"] shouldBe "code"
    url.parameters["client_id"] shouldBe "memorchess"
    url.parameters["redirect_uri"] shouldBe callback
    url.parameters["code_challenge_method"] shouldBe "S256"
    url.parameters["code_challenge"] shouldBe Pkce.challengeOf(verifier)
    url.parameters["scope"] shouldBe "email:read"
    url.parameters["state"] shouldBe "login-1"
  }

  @Test
  fun `identify shares the access token with the app`() = runTest {
    val http =
      FakeUpstreamHttp(
        mapOf(
          "https://lichess.org/api/token" to token,
          "https://lichess.org/api/account" to account,
          "https://lichess.org/api/account/email" to ok("""{"email":"magnus@example.org"}"""),
        ),
      )

    val login = LichessUpstream(http.client).identify(UpstreamCode("c"), verifier, callback)

    login?.sharedToken shouldBe SharedUpstreamToken("lio_abc")
  }

  @Test
  fun `identify maps id, username and a verified email`() = runTest {
    val http =
      FakeUpstreamHttp(
        mapOf(
          "https://lichess.org/api/token" to token,
          "https://lichess.org/api/account" to account,
          "https://lichess.org/api/account/email" to ok("""{"email":"Magnus@Example.org"}"""),
        ),
      )

    val identity =
      LichessUpstream(http.client).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity shouldBe
      UpstreamIdentity(
        UpstreamProvider.LICHESS,
        UpstreamUserId("magnusfan"),
        UpstreamEmail.Verified(Email.parse("magnus@example.org")!!),
        "MagnusFan",
      )
  }

  @Test
  fun `token request sends the code, the verifier and the callback`() = runTest {
    val http =
      FakeUpstreamHttp(
        mapOf(
          "https://lichess.org/api/token" to token,
          "https://lichess.org/api/account" to account,
        ),
      )

    LichessUpstream(http.client).identify(UpstreamCode("the-code"), verifier, callback)?.identity

    val form = http.formSentTo("https://lichess.org/api/token")
    form["grant_type"] shouldBe "authorization_code"
    form["code"] shouldBe "the-code"
    form["code_verifier"] shouldBe verifier.value
    form["redirect_uri"] shouldBe callback
    form["client_id"] shouldBe "memorchess"
  }

  @Test
  fun `identify without an email gives a null email`() = runTest {
    val http =
      FakeUpstreamHttp(
        mapOf(
          "https://lichess.org/api/token" to token,
          "https://lichess.org/api/account" to account,
          "https://lichess.org/api/account/email" to
            FakeResponse(HttpStatusCode.Forbidden, """{"error":"Missing scope"}"""),
        ),
      )

    val identity =
      LichessUpstream(http.client).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity!!.email shouldBe null
  }

  @Test
  fun `identify with a blank email gives a null email`() = runTest {
    val http =
      FakeUpstreamHttp(
        mapOf(
          "https://lichess.org/api/token" to token,
          "https://lichess.org/api/account" to account,
          "https://lichess.org/api/account/email" to ok("""{"email":""}"""),
        ),
      )

    val identity =
      LichessUpstream(http.client).identify(UpstreamCode("c"), verifier, callback)?.identity

    identity!!.email shouldBe null
  }

  @Test
  fun `identify returns null when the token call fails`() = runTest {
    val http =
      FakeUpstreamHttp(
        mapOf(
          "https://lichess.org/api/token" to
            FakeResponse(HttpStatusCode.BadRequest, """{"error":"invalid_grant"}"""),
        ),
      )

    LichessUpstream(http.client).identify(UpstreamCode("c"), verifier, callback)?.identity shouldBe
      null
  }

  @Test
  fun `identify returns null when the account call fails`() = runTest {
    val http = FakeUpstreamHttp(mapOf("https://lichess.org/api/token" to token))

    LichessUpstream(http.client).identify(UpstreamCode("c"), verifier, callback)?.identity shouldBe
      null
  }
}
