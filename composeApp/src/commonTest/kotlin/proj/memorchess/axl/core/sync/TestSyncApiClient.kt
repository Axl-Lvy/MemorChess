package proj.memorchess.axl.core.sync

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.auth.AccessToken

class TestSyncApiClient {

  private fun client(engine: MockEngine) =
    SyncApiClient(
      HttpClient(engine) { install(ContentNegotiation) { json(SYNC_JSON) } },
      baseUrl = "https://issuer.example/v1",
    )

  @Test
  fun successfulPullReturnsResponse() = runTest {
    val engine = MockEngine { request ->
      request.url.encodedPath shouldBe "/v1/sync"
      respond(
        content =
          ByteReadChannel(
            """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":null,"pageToken":"tok-1","nodes":[],"edges":[],"settings":[]}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    val result = client(engine).pull(AccessToken("tok"), DEVICE, ack = null, limit = 500)

    result.shouldBeInstanceOf<SyncPullOutcome.Ok>()
    result.response.nextCursor shouldBe null
  }

  @Test
  fun unauthorizedPullReturnsUnauthorized() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.Unauthorized) }

    client(engine).pull(AccessToken("tok"), DEVICE, ack = null, limit = 500) shouldBe
      SyncPullOutcome.Unauthorized
  }

  @Test
  fun serverErrorPullReturnsError() = runTest {
    val engine = MockEngine { _ ->
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }

    client(engine)
      .pull(AccessToken("tok"), DEVICE, ack = null, limit = 500)
      .shouldBeInstanceOf<SyncPullOutcome.Error>()
  }

  @Test
  fun rateLimitedPullReturnsRateLimited() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.TooManyRequests) }

    client(engine).pull(AccessToken("tok"), DEVICE, ack = null, limit = 500) shouldBe
      SyncPullOutcome.RateLimited
  }

  @Test
  fun successfulPushReturnsResponse() = runTest {
    val engine = MockEngine { _ ->
      respond(
        content =
          ByteReadChannel("""{"serverTime":"2026-01-01T00:00:00Z","revision":5,"rejected":[]}"""),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    val result =
      client(engine)
        .push(
          AccessToken("tok"),
          SyncPushRequest(
            nodes = emptyList(),
            edges = emptyList(),
            settings = emptyList(),
            device = DEVICE,
          ),
        )

    result.shouldBeInstanceOf<SyncPushOutcome.Ok>()
    result.response.revision shouldBe Revision(5)
  }

  @Test
  fun tooLargePushReturnsTooLarge() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.PayloadTooLarge) }

    client(engine)
      .push(
        AccessToken("tok"),
        SyncPushRequest(emptyList(), emptyList(), emptyList(), device = DEVICE),
      ) shouldBe SyncPushOutcome.TooLarge
  }

  @Test
  fun quotaExceededPushReturnsQuotaExceeded() = runTest {
    val engine = MockEngine { _ ->
      respond(
        content = ByteReadChannel("""{"code":"quota_exceeded","message":"too many nodes"}"""),
        status = HttpStatusCode.Forbidden,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    client(engine)
      .push(
        AccessToken("tok"),
        SyncPushRequest(emptyList(), emptyList(), emptyList(), device = DEVICE),
      ) shouldBe SyncPushOutcome.QuotaExceeded
  }

  @Test
  fun forbiddenPushWithoutTheQuotaCodeReturnsError() = runTest {
    // 403 is not unambiguous the way 401/413 are: branch on ApiError.code, never on status alone.
    val engine = MockEngine { _ ->
      respond(
        content = ByteReadChannel("""{"code":"forbidden","message":"not your repertoire"}"""),
        status = HttpStatusCode.Forbidden,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    client(engine)
      .push(
        AccessToken("tok"),
        SyncPushRequest(emptyList(), emptyList(), emptyList(), device = DEVICE),
      )
      .shouldBeInstanceOf<SyncPushOutcome.Error>()
  }

  @Test
  fun rateLimitedPushReturnsRateLimited() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.TooManyRequests) }

    client(engine)
      .push(
        AccessToken("tok"),
        SyncPushRequest(emptyList(), emptyList(), emptyList(), device = DEVICE),
      ) shouldBe SyncPushOutcome.RateLimited
  }

  @Test
  fun registerSendsThePlatformAndTheResetFlag() = runTest {
    var body = ""
    val engine = MockEngine { request ->
      request.url.encodedPath shouldBe "/v1/me/devices/${DEVICE.value}"
      body = (request.body as io.ktor.http.content.TextContent).text
      respond(content = ByteReadChannel(""), status = HttpStatusCode.NoContent)
    }

    client(engine)
      .registerDevice(AccessToken("tok"), DEVICE, DevicePlatform.JVM, afterReset = true) shouldBe
      SyncRegisterOutcome.Ok

    body shouldBe """{"platform":"jvm","afterReset":true}"""
  }

  @Test
  fun registerMapsAResyncRequiredGone() = runTest {
    client(gone())
      .registerDevice(AccessToken("tok"), DEVICE, DevicePlatform.JVM, afterReset = false) shouldBe
      SyncRegisterOutcome.ResyncRequired
  }

  @Test
  fun pullMapsAResyncRequiredGone() = runTest {
    client(gone()).pull(AccessToken("tok"), DEVICE, ack = null, limit = 10) shouldBe
      SyncPullOutcome.ResyncRequired
  }

  @Test
  fun pushMapsAResyncRequiredGone() = runTest {
    client(gone())
      .push(
        AccessToken("tok"),
        SyncPushRequest(emptyList(), emptyList(), emptyList(), device = DEVICE),
      ) shouldBe SyncPushOutcome.ResyncRequired
  }

  @Test
  fun aGoneWithoutThatCodeIsAnError() = runTest {
    val engine = MockEngine {
      respond(
        content = ByteReadChannel("""{"code":"not_found","message":"nope"}"""),
        status = HttpStatusCode.Gone,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    client(engine)
      .pull(AccessToken("tok"), DEVICE, ack = null, limit = 10)
      .shouldBeInstanceOf<SyncPullOutcome.Error>()
  }

  @Test
  fun pullSendsTheDeviceAndOmitsAckWhenItIsNull() = runTest {
    var query = ""
    val engine = MockEngine { request ->
      query = request.url.parameters.entries().joinToString(",") { it.key }
      respond(
        content =
          ByteReadChannel(
            """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":null,"pageToken":"t","nodes":[],"edges":[],"settings":[]}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    client(engine).pull(AccessToken("tok"), DEVICE, ack = null, limit = 10)

    query shouldBe "device,limit"
  }

  @Test
  fun pullSendsTheAckWhenThereIsOne() = runTest {
    var ack: String? = null
    val engine = MockEngine { request ->
      ack = request.url.parameters["ack"]
      respond(
        content =
          ByteReadChannel(
            """{"serverTime":"2026-01-01T00:00:00Z","nextCursor":null,"pageToken":"t","nodes":[],"edges":[],"settings":[]}""",
          ),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    client(engine).pull(AccessToken("tok"), DEVICE, ack = "tok-1", limit = 10)

    ack shouldBe "tok-1"
  }

  @Test
  fun eraseSendsTheDeviceAndSeq() = runTest {
    var method: HttpMethod? = null
    var path = ""
    var authorization: String? = null
    var body = ""
    val engine = MockEngine { request ->
      method = request.method
      path = request.url.encodedPath
      authorization = request.headers[HttpHeaders.Authorization]
      body = (request.body as io.ktor.http.content.TextContent).text
      respond(
        content = ByteReadChannel(ERASE_OK_BODY),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    client(engine).erase(AccessToken("tok"), DEVICE, deviceSeq = DeviceSeq(7L))

    method shouldBe HttpMethod.Post
    path shouldBe "/v1/me/erase"
    authorization shouldBe "Bearer tok"
    SYNC_JSON.decodeFromString<SyncEraseRequest>(body) shouldBe
      SyncEraseRequest(DEVICE, DeviceSeq(7L))
  }

  @Test
  fun eraseOkDecodesTheResponse() = runTest {
    val engine = MockEngine { _ ->
      respond(
        content = ByteReadChannel(ERASE_OK_BODY),
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
      )
    }

    val result = client(engine).erase(AccessToken("tok"), DEVICE, deviceSeq = DeviceSeq(7L))

    result shouldBe
      SyncEraseOutcome.Ok(
        SyncEraseResponse(Instant.parse("2026-01-01T00:00:00Z"), revision = Revision(9L)),
      )
  }

  @Test
  fun erase401IsUnauthorized() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.Unauthorized) }

    client(engine).erase(AccessToken("tok"), DEVICE, deviceSeq = DeviceSeq(7L)) shouldBe
      SyncEraseOutcome.Unauthorized
  }

  @Test
  fun erase429IsRateLimited() = runTest {
    val engine = MockEngine { _ -> respond(content = "", status = HttpStatusCode.TooManyRequests) }

    client(engine).erase(AccessToken("tok"), DEVICE, deviceSeq = DeviceSeq(7L)) shouldBe
      SyncEraseOutcome.RateLimited
  }

  @Test
  fun erase410WithResyncBodyIsResyncRequired() = runTest {
    client(gone()).erase(AccessToken("tok"), DEVICE, deviceSeq = DeviceSeq(7L)) shouldBe
      SyncEraseOutcome.ResyncRequired
  }

  @Test
  fun erase500IsError() = runTest {
    val engine = MockEngine { _ ->
      respond(content = "", status = HttpStatusCode.InternalServerError)
    }

    client(engine)
      .erase(AccessToken("tok"), DEVICE, deviceSeq = DeviceSeq(7L))
      .shouldBeInstanceOf<SyncEraseOutcome.Error>()
  }

  @Test
  fun eraseThatThrowsIsError() = runTest {
    val engine = MockEngine { _ -> throw IllegalStateException("boom") }

    client(engine).erase(AccessToken("tok"), DEVICE, deviceSeq = DeviceSeq(7L)) shouldBe
      SyncEraseOutcome.Error("boom")
  }

  private fun gone() = MockEngine {
    respond(
      content = ByteReadChannel("""{"code":"resync_required","message":"start over"}"""),
      status = HttpStatusCode.Gone,
      headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )
  }

  private companion object {
    val DEVICE = DeviceId("11111111-1111-4111-8111-111111111111")
    const val ERASE_OK_BODY = """{"serverTime":"2026-01-01T00:00:00Z","revision":9}"""
  }
}
