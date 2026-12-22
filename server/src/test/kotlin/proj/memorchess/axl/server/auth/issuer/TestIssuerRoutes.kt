package proj.memorchess.axl.server.auth.issuer

import com.auth0.jwt.JWT
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import proj.memorchess.axl.server.RateLimitTier
import proj.memorchess.axl.server.RateLimitTiers
import proj.memorchess.axl.server.ServerStores
import proj.memorchess.axl.server.auth.TEST_ISSUER
import proj.memorchess.axl.server.auth.testIssuerDependencies
import proj.memorchess.axl.server.auth.testServerConfig
import proj.memorchess.axl.server.auth.upstream.SharedUpstreamToken
import proj.memorchess.axl.server.auth.upstream.Upstream
import proj.memorchess.axl.server.auth.upstream.UpstreamCode
import proj.memorchess.axl.server.auth.upstream.UpstreamLogin
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.serverModules
import proj.memorchess.axl.server.sync.SyncStore

/** An upstream that signs in [identity] without any network, or fails when it is `null`. */
private class FakeUpstream(
  override val provider: UpstreamProvider,
  private val identity: UpstreamIdentity?,
  private val sharedToken: SharedUpstreamToken? = null,
) : Upstream {
  override fun authorizationUrl(state: LoginId, verifier: UpstreamVerifier, callback: String) =
    "https://upstream.test/auth?state=${state.value}"

  override suspend fun identify(code: UpstreamCode, verifier: UpstreamVerifier, callback: String) =
    identity?.let {
      UpstreamLogin(it, sharedToken)
    }
}

class TestIssuerRoutes {

  private val roomy = RateLimitTier(limit = 1_000, refillPeriod = 1.minutes)

  private val desktop = "memorchess-desktop"

  private val redirect = "http://127.0.0.1:9009/callback"

  private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"

  private val challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

  private val identity =
    UpstreamIdentity(
      UpstreamProvider.GOOGLE,
      UpstreamUserId(UUID.randomUUID().toString()),
      email = null,
      displayName = "Ann Example",
    )

  private val keys = IssuerKeys.generate()

  private fun withIssuer(
    upstreamIdentity: UpstreamIdentity? = identity,
    sharedToken: SharedUpstreamToken? = null,
    oauthTier: RateLimitTier = roomy,
    block: suspend (HttpClient) -> Unit,
  ) = testApplication {
    val clock = { Instant.fromEpochSeconds(System.currentTimeMillis() / 1000) }
    val config = testServerConfig()
    application {
      serverModules(
        config = config,
        jwkProvider = keys.jwkProvider(),
        stores =
          ServerStores(
            SyncStore(PostgresTestDb.dataSource()),
            RepertoireStore(PostgresTestDb.dataSource()),
            CoachKeyStore(PostgresTestDb.dataSource(), clock = clock),
          ),
        readiness = { true },
        clock = clock,
        rateLimits = RateLimitTiers(roomy, roomy, roomy, roomy, oauthTier),
        issuer =
          testIssuerDependencies(
            PostgresTestDb.dataSource(),
            config,
            clock,
            upstreams =
              mapOf(
                UpstreamProvider.GOOGLE to
                  FakeUpstream(UpstreamProvider.GOOGLE, upstreamIdentity, sharedToken),
              ),
            keys = keys,
          ),
      )
    }
    block(createClient { followRedirects = false })
  }

  private suspend fun HttpClient.authorize(
    clientId: String = desktop,
    redirectUri: String = redirect,
    state: String? = "client-state",
    codeChallenge: String? = challenge,
    method: String? = "S256",
    responseType: String = "code",
  ): HttpResponse =
    get("/oauth/authorize") {
      url.parameters.append("response_type", responseType)
      url.parameters.append("client_id", clientId)
      url.parameters.append("redirect_uri", redirectUri)
      url.parameters.append("scope", "openid offline_access profile")
      state?.let { url.parameters.append("state", it) }
      codeChallenge?.let { url.parameters.append("code_challenge", it) }
      method?.let { url.parameters.append("code_challenge_method", it) }
    }

  /** Runs authorize and the upstream leg, returning the login id. */
  private suspend fun HttpClient.startLogin(): String {
    val page = authorize().bodyAsText()
    val loginId =
      Regex("/oauth/upstream/google\\?login=([A-Za-z0-9_-]+)").find(page)!!.groupValues[1]
    val upstream = get("/oauth/upstream/google?login=$loginId")
    upstream.status shouldBe HttpStatusCode.Found
    Url(upstream.headers[HttpHeaders.Location]!!).parameters["state"] shouldBe loginId
    return loginId
  }

  /** Runs the whole browser part of a sign-in and returns the client redirect. */
  private suspend fun HttpClient.signInRedirect(): Url {
    val loginId = startLogin()
    val callback = get("/oauth/callback/google?state=$loginId&code=upstream-code")
    callback.status shouldBe HttpStatusCode.Found
    return Url(callback.headers[HttpHeaders.Location]!!)
  }

  private suspend fun HttpClient.exchange(code: String, codeVerifier: String = verifier) =
    submitForm(
      "/oauth/token",
      Parameters.build {
        append("grant_type", "authorization_code")
        append("code", code)
        append("redirect_uri", redirect)
        append("client_id", desktop)
        append("code_verifier", codeVerifier)
      },
    )

  private suspend fun HttpClient.refresh(refreshToken: String) =
    submitForm(
      "/oauth/token",
      Parameters.build {
        append("grant_type", "refresh_token")
        append("refresh_token", refreshToken)
        append("client_id", desktop)
      },
    )

  private suspend fun HttpResponse.json(): JsonObject =
    Json.parseToJsonElement(bodyAsText()).jsonObject

  private fun JsonObject.string(name: String) = this[name]!!.jsonPrimitive.content

  @Test
  fun `full flow - authorize, upstream, callback, token, then a sync route accepts the access token`() =
    withIssuer { client ->
      val redirectBack = client.signInRedirect()

      redirectBack.toString() shouldStartWith "$redirect?"
      redirectBack.parameters["state"] shouldBe "client-state"
      val tokens = client.exchange(redirectBack.parameters["code"]!!)
      tokens.status shouldBe HttpStatusCode.OK
      tokens.headers[HttpHeaders.CacheControl] shouldBe "no-store"
      val body = tokens.json()
      body.string("token_type") shouldBe "Bearer"
      body.string("expires_in") shouldBe "3600"
      val sub = JWT.decode(body.string("access_token")).subject
      UUID.fromString(sub).toString() shouldBe sub
      val status =
        client.get("/v1/me/devices/${UUID.randomUUID()}/status") {
          header(HttpHeaders.Authorization, "Bearer ${body.string("access_token")}")
        }
      status.status shouldBe HttpStatusCode.NotFound
    }

  @Test
  fun `token answer carries an id token with the display name`() = withIssuer { client ->
    val code = client.signInRedirect().parameters["code"]!!

    val idToken = JWT.decode(client.exchange(code).json().string("id_token"))

    idToken.getClaim("name").asString() shouldBe "Ann Example"
    idToken.audience shouldBe listOf(desktop)
  }

  @Test
  fun `refresh grant returns a new refresh token and an id token with the display name`() =
    withIssuer { client ->
      val first = client.exchange(client.signInRedirect().parameters["code"]!!).json()

      val refreshed = client.refresh(first.string("refresh_token"))

      refreshed.status shouldBe HttpStatusCode.OK
      val body = refreshed.json()
      body.string("refresh_token") shouldNotBe first.string("refresh_token")
      JWT.decode(body.string("id_token")).getClaim("name").asString() shouldBe "Ann Example"
      JWT.decode(body.string("access_token")).subject shouldBe
        JWT.decode(first.string("access_token")).subject
    }

  @Test
  fun `refresh with an unknown token gives invalid_grant`() = withIssuer { client ->
    val response = client.refresh("never-issued")

    response.status shouldBe HttpStatusCode.BadRequest
    response.json().string("error") shouldBe "invalid_grant"
  }

  @Test
  fun `unregistered redirect uri answers 400 and does not redirect`() = withIssuer { client ->
    val response = client.authorize(redirectUri = "https://evil.test/steal")

    response.status shouldBe HttpStatusCode.BadRequest
    response.headers[HttpHeaders.Location] shouldBe null
  }

  @Test
  fun `unknown client answers 400`() = withIssuer { client ->
    client.authorize(clientId = "unknown-app").status shouldBe HttpStatusCode.BadRequest
  }

  @Test
  fun `plain code challenge method redirects with invalid_request`() = withIssuer { client ->
    val response = client.authorize(method = "plain")

    response.status shouldBe HttpStatusCode.Found
    val location = Url(response.headers[HttpHeaders.Location]!!)
    location.parameters["error"] shouldBe "invalid_request"
    location.parameters["state"] shouldBe "client-state"
  }

  @Test
  fun `missing code challenge redirects with invalid_request`() = withIssuer { client ->
    val response = client.authorize(codeChallenge = null)

    Url(response.headers[HttpHeaders.Location]!!).parameters["error"] shouldBe "invalid_request"
  }

  @Test
  fun `another response type redirects with invalid_request`() = withIssuer { client ->
    val response = client.authorize(responseType = "token")

    Url(response.headers[HttpHeaders.Location]!!).parameters["error"] shouldBe "invalid_request"
  }

  @Test
  fun `missing state redirects with invalid_request and no state`() = withIssuer { client ->
    val response = client.authorize(state = null)

    val location = Url(response.headers[HttpHeaders.Location]!!)
    location.parameters["error"] shouldBe "invalid_request"
    location.parameters["state"] shouldBe null
  }

  @Test
  fun `android custom scheme redirect keeps its scheme`() = withIssuer { client ->
    val response =
      client.authorize(
        clientId = "memorchess-android",
        redirectUri = "app.memorchess://oauth",
        method = "plain",
      )

    response.headers[HttpHeaders.Location]!! shouldStartWith "app.memorchess://oauth?"
  }

  @Test
  fun `upstream error redirects with access_denied and the client state`() = withIssuer { client ->
    val loginId = client.startLogin()

    val response = client.get("/oauth/callback/google?state=$loginId&error=access_denied")

    response.status shouldBe HttpStatusCode.Found
    val location = Url(response.headers[HttpHeaders.Location]!!)
    location.toString() shouldStartWith "$redirect?"
    location.parameters["error"] shouldBe "access_denied"
    location.parameters["state"] shouldBe "client-state"
    location.parameters["code"] shouldBe null
  }

  @Test
  fun `failed upstream identification redirects with server_error`() =
    withIssuer(upstreamIdentity = null) { client ->
      val loginId = client.startLogin()

      val response = client.get("/oauth/callback/google?state=$loginId&code=upstream-code")

      Url(response.headers[HttpHeaders.Location]!!).parameters["error"] shouldBe "server_error"
    }

  @Test
  fun `replayed callback answers 400`() = withIssuer { client ->
    val loginId = client.startLogin()
    client.get("/oauth/callback/google?state=$loginId&code=upstream-code")

    val replay = client.get("/oauth/callback/google?state=$loginId&code=upstream-code")

    replay.status shouldBe HttpStatusCode.BadRequest
    replay.headers[HttpHeaders.Location] shouldBe null
  }

  @Test
  fun `callback without state answers 400`() = withIssuer { client ->
    client.get("/oauth/callback/google?code=upstream-code").status shouldBe
      HttpStatusCode.BadRequest
  }

  @Test
  fun `upstream start with an unknown login answers 400`() = withIssuer { client ->
    client.get("/oauth/upstream/google?login=never-created").status shouldBe
      HttpStatusCode.BadRequest
  }

  @Test
  fun `unknown or unconfigured provider answers 404`() = withIssuer { client ->
    client.get("/oauth/upstream/unknown?login=x").status shouldBe HttpStatusCode.NotFound
    client.get("/oauth/upstream/github?login=x").status shouldBe HttpStatusCode.NotFound
    client.get("/oauth/callback/unknown?state=x&code=y").status shouldBe HttpStatusCode.NotFound
  }

  @Test
  fun `code redeemed twice gives invalid_grant`() = withIssuer { client ->
    val code = client.signInRedirect().parameters["code"]!!
    client.exchange(code)

    val second = client.exchange(code)

    second.status shouldBe HttpStatusCode.BadRequest
    second.json().string("error") shouldBe "invalid_grant"
  }

  @Test
  fun `wrong code verifier gives invalid_grant`() = withIssuer { client ->
    val code = client.signInRedirect().parameters["code"]!!

    val response = client.exchange(code, codeVerifier = "not-the-verifier")

    response.status shouldBe HttpStatusCode.BadRequest
    response.json().string("error") shouldBe "invalid_grant"
  }

  @Test
  fun `unknown grant type gives unsupported_grant_type`() = withIssuer { client ->
    val response =
      client.submitForm("/oauth/token", Parameters.build { append("grant_type", "password") })

    response.status shouldBe HttpStatusCode.BadRequest
    response.json().string("error") shouldBe "unsupported_grant_type"
  }

  @Test
  fun `missing parameters give invalid_request`() = withIssuer { client ->
    val response =
      client.submitForm(
        "/oauth/token",
        Parameters.build { append("grant_type", "authorization_code") },
      )

    response.status shouldBe HttpStatusCode.BadRequest
    response.json().string("error") shouldBe "invalid_request"
  }

  @Test
  fun `token request from an unknown client gives invalid_client`() = withIssuer { client ->
    val response =
      client.submitForm(
        "/oauth/token",
        Parameters.build {
          append("grant_type", "refresh_token")
          append("refresh_token", "r")
          append("client_id", "unknown-app")
        },
      )

    response.status shouldBe HttpStatusCode.BadRequest
    response.json().string("error") shouldBe "invalid_client"
  }

  @Test
  fun `discovery document lists the endpoints under the issuer`() = withIssuer { client ->
    val body = client.get("/.well-known/openid-configuration").json()
    val base = TEST_ISSUER.trimEnd('/')

    body.string("issuer") shouldBe TEST_ISSUER
    body.string("authorization_endpoint") shouldBe "$base/oauth/authorize"
    body.string("token_endpoint") shouldBe "$base/oauth/token"
    body.string("jwks_uri") shouldBe "$base/oauth/jwks.json"
    body["code_challenge_methods_supported"]!!.jsonArray.map { it.jsonPrimitive.content } shouldBe
      listOf("S256")
    body["token_endpoint_auth_methods_supported"]!!.jsonArray.map {
      it.jsonPrimitive.content
    } shouldBe listOf("none")
  }

  @Test
  fun `jwks answers the current key`() = withIssuer { client ->
    val keysJson = client.get("/oauth/jwks.json").json()["keys"]!!.jsonArray

    keysJson[0].jsonObject.string("kid") shouldBe keys.current.keyId
  }

  @Test
  fun `token endpoint is rate limited by IP`() =
    withIssuer(oauthTier = RateLimitTier(limit = 2, refillPeriod = 1.minutes)) { client ->
      repeat(2) { client.refresh("never-issued") }

      client.refresh("never-issued").status shouldBe HttpStatusCode.TooManyRequests
    }

  @Test
  fun `authorize is rate limited by IP`() =
    withIssuer(oauthTier = RateLimitTier(limit = 2, refillPeriod = 1.minutes)) { client ->
      repeat(2) { client.authorize().status shouldBe HttpStatusCode.OK }

      client.authorize().status shouldBe HttpStatusCode.TooManyRequests
    }

  @Test
  fun `token answer hands over the shared upstream token once with its provider`() =
    withIssuer(sharedToken = SharedUpstreamToken("upstream-secret")) { client ->
      val code = client.signInRedirect().parameters["code"]!!

      val tokens = client.exchange(code).json()
      val refreshed = client.refresh(tokens.string("refresh_token")).json()

      tokens.string("upstream_access_token") shouldBe "upstream-secret"
      tokens.string("upstream_provider") shouldBe "google"
      refreshed["upstream_access_token"] shouldBe null
      refreshed["upstream_provider"] shouldBe null
    }

  @Test
  fun `token answer has no upstream token when the upstream shares none`() = withIssuer { client ->
    val code = client.signInRedirect().parameters["code"]!!

    val tokens = client.exchange(code).json()

    tokens["upstream_access_token"] shouldBe null
    tokens["upstream_provider"] shouldBe null
  }

  @Test
  fun `login page links the configured providers`() = withIssuer { client ->
    val page = client.authorize().bodyAsText()

    page shouldContain "/oauth/upstream/google?login="
  }

  @Test
  fun `login page and error page set a restrictive content security policy`() =
    withIssuer { client ->
      val page = client.authorize()
      val error = client.authorize(clientId = "unknown")

      for (response in listOf(page, error)) {
        response.headers["Content-Security-Policy"] shouldBe
          "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'"
      }
    }

  @Test
  fun `login page follows the browser language`() = withIssuer { client ->
    val french =
      client
        .get("/oauth/authorize") {
          header(HttpHeaders.AcceptLanguage, "fr-FR,fr;q=0.9,en;q=0.8")
          url.parameters.append("response_type", "code")
          url.parameters.append("client_id", desktop)
          url.parameters.append("redirect_uri", redirect)
          url.parameters.append("state", "s")
          url.parameters.append("code_challenge", challenge)
          url.parameters.append("code_challenge_method", "S256")
        }
        .bodyAsText()

    french shouldContain """<html lang="fr">"""
    client.authorize().bodyAsText() shouldContain """<html lang="en">"""
  }

  @Test
  fun `the page fonts are served by the issuer`() = withIssuer { client ->
    val fonts =
      listOf(
        "Baloo2-ExtraBold.ttf",
        "Nunito-Regular.ttf",
        "Nunito-Bold.ttf",
        "Nunito-ExtraBold.ttf",
      )

    for (font in fonts) {
      val response = client.get("/oauth/assets/$font")
      response.status shouldBe HttpStatusCode.OK
      response.headers[HttpHeaders.CacheControl] shouldContain "max-age"
    }
  }
}
