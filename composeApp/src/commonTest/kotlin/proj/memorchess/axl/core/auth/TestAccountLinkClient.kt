package proj.memorchess.axl.core.auth

import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

class TestAccountLinkClient {

  private fun client(engine: MockEngine) =
    AccountLinkClient(
      HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
      },
      issuer = "https://issuer.example",
    )

  private fun answering(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
    MockEngine { _ ->
      respond(
        content = ByteReadChannel(body),
        status = status,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

  @Test
  fun `createTicket sends the bearer token and returns the ticket`() = runTest {
    var seen: Pair<String, String?>? = null
    val engine = MockEngine { request ->
      seen = "${request.method.value} ${request.url}" to request.headers[HttpHeaders.Authorization]
      respond(
        content = ByteReadChannel("""{"link_ticket":"t-1"}"""),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    val ticket = client(engine).createTicket(AccessToken("tok"))

    ticket shouldBe LinkTicket("t-1")
    seen shouldBe ("POST https://issuer.example/oauth/link" to "Bearer tok")
  }

  @Test
  fun `createTicket returns null when the server refuses the token`() = runTest {
    val engine = answering("", HttpStatusCode.Unauthorized)

    client(engine).createTicket(AccessToken("tok")) shouldBe null
  }

  @Test
  fun `signIns decodes each login with its provider and name`() = runTest {
    val engine =
      answering(
        """{"sign_ins":[{"provider":"google","name":"Ann"},{"provider":"lichess","name":"magnus"},{"provider":"github"}]}""",
      )

    client(engine).signIns(AccessToken("tok")) shouldBe
      listOf(
        LinkedSignIn(SignInProvider.GOOGLE, "Ann"),
        LinkedSignIn(SignInProvider.LICHESS, "magnus"),
        LinkedSignIn(SignInProvider.GITHUB, null),
      )
  }

  @Test
  fun `signIns decodes an unknown provider as UNKNOWN`() = runTest {
    val engine = answering("""{"sign_ins":[{"provider":"apple","name":"Ann"}]}""")

    client(engine).signIns(AccessToken("tok")) shouldBe
      listOf(LinkedSignIn(SignInProvider.UNKNOWN, "Ann"))
  }

  @Test
  fun `signIns returns null on a server error`() = runTest {
    val engine = answering("", HttpStatusCode.InternalServerError)

    client(engine).signIns(AccessToken("tok")) shouldBe null
  }

  @Test
  fun `a link ticket never prints its value`() {
    LinkTicket("secret").toString() shouldBe "LinkTicket(redacted)"
  }
}
