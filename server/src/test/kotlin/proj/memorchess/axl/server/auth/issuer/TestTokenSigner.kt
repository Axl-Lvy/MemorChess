package proj.memorchess.axl.server.auth.issuer

import com.auth0.jwk.JwkProvider
import com.auth0.jwt.JWT
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.time.Clock
import proj.memorchess.axl.core.sync.SYNC_JSON
import proj.memorchess.axl.server.auth.SYNC_AUTH
import proj.memorchess.axl.server.auth.TEST_AUDIENCE
import proj.memorchess.axl.server.auth.TEST_ISSUER
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.callerId
import proj.memorchess.axl.server.auth.installJwtAuth
import proj.memorchess.axl.server.auth.testServerConfig

class TestTokenSigner {

  private val keys = IssuerKeys.generate()

  private val userId = UserId("6f1c2a52-8b0e-4c51-9a77-0b9d1e3f4a10")

  private val clientId = ClientId("memorchess-desktop")

  private fun signer(keys: IssuerKeys = this.keys) =
    TokenSigner(keys, TEST_ISSUER, TEST_AUDIENCE, Clock.System::now)

  private fun withAuth(provider: JwkProvider, block: suspend (HttpClient) -> Unit) =
    testApplication {
      application {
        install(ContentNegotiation) { json(SYNC_JSON) }
        installJwtAuth(testServerConfig(), provider)
        routing {
          authenticate(SYNC_AUTH) { get("/whoami") { call.respondText(call.callerId.value) } }
        }
      }
      block(createClient {})
    }

  @Test
  fun `access token verifies through installJwtAuth with the local key provider`() =
    withAuth(keys.jwkProvider()) { client ->
      val token = signer().accessToken(userId, clientId)

      val response =
        client.get("/whoami") { header(HttpHeaders.Authorization, "Bearer ${token.value}") }

      response.status shouldBe HttpStatusCode.OK
      response.bodyAsText() shouldBe userId.value
    }

  @Test
  fun `access token expires after one hour`() {
    val decoded = JWT.decode(signer().accessToken(userId, clientId).value)

    (decoded.expiresAtAsInstant.epochSecond - decoded.issuedAtAsInstant.epochSecond) shouldBe 3600
  }

  @Test
  fun `access token carries issuer, audience and the client as azp`() {
    val decoded = JWT.decode(signer().accessToken(userId, clientId).value)

    decoded.issuer shouldBe TEST_ISSUER
    decoded.audience shouldBe listOf(TEST_AUDIENCE)
    decoded.getClaim("azp").asString() shouldBe clientId.value
    decoded.keyId shouldBe keys.current.keyId
  }

  @Test
  fun `id token carries sub, aud = client id, and name`() {
    val decoded = JWT.decode(signer().idToken(userId, clientId, name = "MagnusFan").value)

    decoded.subject shouldBe userId.value
    decoded.audience shouldBe listOf(clientId.value)
    decoded.getClaim("name").asString() shouldBe "MagnusFan"
  }

  @Test
  fun `id token omits name when null`() {
    val decoded = JWT.decode(signer().idToken(userId, clientId, name = null).value)

    decoded.getClaim("name").isMissing shouldBe true
  }

  @Test
  fun `token signed by the previous key still verifies`() {
    val old = IssuerKeys.generate()
    val rotated = IssuerKeys(keys.current, old.current)

    withAuth(rotated.jwkProvider()) { client ->
      val token = signer(old).accessToken(userId, clientId)

      val response =
        client.get("/whoami") { header(HttpHeaders.Authorization, "Bearer ${token.value}") }

      response.status shouldBe HttpStatusCode.OK
    }
  }

  @Test
  fun `token signed by an unknown key is rejected`() =
    withAuth(keys.jwkProvider()) { client ->
      val token = signer(IssuerKeys.generate()).accessToken(userId, clientId)

      val response =
        client.get("/whoami") { header(HttpHeaders.Authorization, "Bearer ${token.value}") }

      response.status shouldBe HttpStatusCode.Unauthorized
    }

  @Test
  fun `token values never appear in toString`() {
    val access = signer().accessToken(userId, clientId)
    val id = signer().idToken(userId, clientId, name = null)

    access.toString() shouldBe "SignedAccessToken(redacted)"
    id.toString() shouldBe "SignedIdToken(redacted)"
  }
}
