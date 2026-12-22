package proj.memorchess.axl.server.routes

import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.dataapi.AddLinesMode
import proj.memorchess.axl.core.dataapi.AddLinesOutcome
import proj.memorchess.axl.core.dataapi.AddLinesRequest
import proj.memorchess.axl.core.dataapi.AddLinesResponse
import proj.memorchess.axl.core.dataapi.ApiKeyCreatedResponse
import proj.memorchess.axl.core.dataapi.ApiKeyStatusResponse
import proj.memorchess.axl.core.dataapi.LinesResponse
import proj.memorchess.axl.core.dataapi.ProgressResponse
import proj.memorchess.axl.core.sync.ApiError
import proj.memorchess.axl.core.sync.ApiErrorCode
import proj.memorchess.axl.core.sync.SYNC_JSON
import proj.memorchess.axl.server.RateLimitTier
import proj.memorchess.axl.server.RateLimitTiers
import proj.memorchess.axl.server.ServerStores
import proj.memorchess.axl.server.auth.TestJwkProvider
import proj.memorchess.axl.server.auth.TestSigningKey
import proj.memorchess.axl.server.auth.testIssuerDependencies
import proj.memorchess.axl.server.auth.testServerConfig
import proj.memorchess.axl.server.dataapi.ApiKeyStore
import proj.memorchess.axl.server.dataapi.SAMPLE_NOW
import proj.memorchess.axl.server.dataapi.hold
import proj.memorchess.axl.server.dataapi.node
import proj.memorchess.axl.server.dataapi.rows
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.serverModules
import proj.memorchess.axl.server.sync.SyncStore
import proj.memorchess.axl.testpositions.TestPositions.distinct
import proj.memorchess.axl.testpositions.TestPositions.unused

/** Drives the data API through every module a deployment mounts. */
class TestDataRoutes {

  private val signingKey = TestSigningKey("kid-1")
  private val roomy = RateLimitTier(limit = 1_000, refillPeriod = 1.minutes)
  private val store = SyncStore(PostgresTestDb.dataSource())
  private val user = PostgresTestDb.newUserId()
  private val session = signingKey.token(subject = user.value)

  private fun withServer(block: suspend (HttpClient) -> Unit) = testApplication {
    val config = testServerConfig()
    val dataSource = PostgresTestDb.dataSource()
    application {
      serverModules(
        config = config,
        jwkProvider = TestJwkProvider(signingKey),
        stores =
          ServerStores(
            store,
            RepertoireStore(dataSource),
            ApiKeyStore(dataSource, clock = { SAMPLE_NOW }),
          ),
        readiness = { true },
        clock = { SAMPLE_NOW },
        rateLimits = RateLimitTiers(roomy, roomy, roomy, roomy, roomy),
        issuer = testIssuerDependencies(dataSource, config, { SAMPLE_NOW }),
      )
    }
    block(createClient {})
  }

  private suspend inline fun <reified T> HttpResponse.decoded(): T =
    SYNC_JSON.decodeFromString(bodyAsText())

  private suspend fun HttpClient.createKey(): String =
    post(KEY_ROUTE) { bearerAuth(session) }.decoded<ApiKeyCreatedResponse>().key.value

  private suspend fun HttpClient.read(route: String, bearer: String): HttpResponse =
    get(route) { bearerAuth(bearer) }

  private suspend fun HttpClient.postLines(bearer: String, body: String): HttpResponse =
    post(LINES_ROUTE) {
      bearerAuth(bearer)
      contentType(ContentType.Application.Json)
      setBody(body)
    }

  private suspend fun HttpResponse.shouldBeRefusedWith(status: HttpStatusCode, code: String) {
    this.status shouldBe status
    decoded<ApiError>().code shouldBe code
  }

  @Test
  fun `the user creates and sees and revokes the key`() = withServer { client ->
    client.read(KEY_ROUTE, session).decoded<ApiKeyStatusResponse>().createdAt shouldBe null

    val created = client.post(KEY_ROUTE) { bearerAuth(session) }

    created.status shouldBe HttpStatusCode.Created
    created.headers[HttpHeaders.CacheControl] shouldBe "no-store"
    client.read(KEY_ROUTE, session).decoded<ApiKeyStatusResponse>().createdAt shouldBe SAMPLE_NOW
    val key = created.decoded<ApiKeyCreatedResponse>().key.value
    client.read(PROGRESS_ROUTE, key).status shouldBe HttpStatusCode.OK

    client.delete(KEY_ROUTE) { bearerAuth(session) }.status shouldBe HttpStatusCode.NoContent

    client.read(KEY_ROUTE, session).decoded<ApiKeyStatusResponse>().createdAt shouldBe null
    client
      .read(PROGRESS_ROUTE, key)
      .shouldBeRefusedWith(HttpStatusCode.Unauthorized, ApiErrorCode.UNAUTHORIZED)
  }

  @Test
  fun `the data routes refuse anything but a current key`() = withServer { client ->
    val replaced = client.createKey()
    val current = client.createKey()

    for (route in listOf(PROGRESS_ROUTE, LINES_ROUTE)) {
      client.get(route).status shouldBe HttpStatusCode.Unauthorized
      client.read(route, replaced).status shouldBe HttpStatusCode.Unauthorized
      client.read(route, session).status shouldBe HttpStatusCode.Unauthorized
      client.read(route, "mck_").status shouldBe HttpStatusCode.Unauthorized
      client.get(route) { header(HttpHeaders.Authorization, "Basic $current") }.status shouldBe
        HttpStatusCode.Unauthorized
      client.read(route, current).status shouldBe HttpStatusCode.OK
    }
    client.postLines(session, SAVE_E4).status shouldBe HttpStatusCode.Unauthorized
    client.postLines(replaced, SAVE_E4).status shouldBe HttpStatusCode.Unauthorized
    store.rowsOf(user).edges.isEmpty() shouldBe true
  }

  @Test
  fun `an API key opens no other route`() = withServer { client ->
    val key = client.createKey()

    client.read(KEY_ROUTE, key).status shouldBe HttpStatusCode.Unauthorized
    client.post(KEY_ROUTE) { bearerAuth(key) }.status shouldBe HttpStatusCode.Unauthorized
    client.delete(KEY_ROUTE) { bearerAuth(key) }.status shouldBe HttpStatusCode.Unauthorized
    client.read("/v1/sync", key).status shouldBe HttpStatusCode.Unauthorized
    client.post("/v1/sync") { bearerAuth(key) }.status shouldBe HttpStatusCode.Unauthorized
    client.post("/v1/me/erase") { bearerAuth(key) }.status shouldBe HttpStatusCode.Unauthorized
    client.delete("/v1/me") { bearerAuth(key) }.status shouldBe HttpStatusCode.Unauthorized
    client.read("/oauth/sign-ins", key).status shouldBe HttpStatusCode.Unauthorized
    client.read(PROGRESS_ROUTE, key).status shouldBe HttpStatusCode.OK
  }

  @Test
  fun `a key only reaches its own account`() = withServer { client ->
    val other = PostgresTestDb.newUserId()
    store.amend(other) { rows(edges = listOf(hold("d4"))) to Unit }
    val key = client.createKey()

    client.postLines(key, SAVE_E4).status shouldBe HttpStatusCode.OK

    client.read(LINES_ROUTE, key).decoded<LinesResponse>().untagged shouldBe emptyList()
    store.rowsOf(other).edges.map { it.move } shouldBe listOf("d4")
  }

  @Test
  fun `a saved line is read back in the lines and the progress`() = withServer { client ->
    val key = client.createKey()

    val answer = client.postLines(key, SAVE_E4)

    answer.status shouldBe HttpStatusCode.OK
    answer.decoded<AddLinesResponse>().outcome shouldBe AddLinesOutcome.SAVED
    client.read(LINES_ROUTE, key).decoded<LinesResponse>().repertoires.single().lines shouldBe
      listOf("1. e4")
    val progress = client.read(PROGRESS_ROUTE, key).decoded<ProgressResponse>()
    progress.serverTime shouldBe SAMPLE_NOW
    progress.cards.new shouldBe 1
  }

  @Test
  fun `a request that states no mode writes nothing`() = withServer { client ->
    val key = client.createKey()

    val answer = client.postLines(key, """{"repertoire":"Vienna","side":"white","pgn":"1. e4"}""")

    answer.decoded<AddLinesResponse>().outcome shouldBe AddLinesOutcome.PREVIEW
    store.rowsOf(user).edges.isEmpty() shouldBe true
  }

  @Test
  fun `an invalid request answers 400`() = withServer { client ->
    val key = client.createKey()
    val illegal = SAVE_E4.replace("1. e4", "1. e5")
    val unknownMode = SAVE_E4.replace("save", "yolo")

    for (body in listOf(illegal, unknownMode, "{", "{}")) {
      client
        .postLines(key, body)
        .shouldBeRefusedWith(HttpStatusCode.BadRequest, ApiErrorCode.BAD_REQUEST)
    }

    store.rowsOf(user).edges.isEmpty() shouldBe true
  }

  /** One move to remember for each of [positions]. */
  private fun answersTo(positions: List<PositionKey>) =
    positions.zip(unused(positions.size)) { origin, destination ->
      hold("e4").copy(origin = origin, destination = destination)
    }

  @Test
  fun `the hardest cards are limited`() = withServer { client ->
    val positions = distinct(MAX_HARDEST + 1)
    store.amend(user) {
      val nodes = positions.map { node(it, lastReview = SAMPLE_NOW) }
      rows(nodes = nodes, edges = answersTo(positions)) to Unit
    }
    val key = client.createKey()

    suspend fun hardest(query: String) =
      client.read(PROGRESS_ROUTE + query, key).decoded<ProgressResponse>().hardest.size

    hardest("") shouldBe 20
    hardest("?limit=1") shouldBe 1
    hardest("?limit=$MAX_HARDEST") shouldBe MAX_HARDEST
    hardest("?limit=${MAX_HARDEST + 1}") shouldBe MAX_HARDEST
    client.read("$PROGRESS_ROUTE?limit=0", key).status shouldBe HttpStatusCode.BadRequest
  }

  private companion object {
    const val KEY_ROUTE = "/v1/me/api-key"
    const val PROGRESS_ROUTE = "/v1/data/progress"
    const val LINES_ROUTE = "/v1/data/lines"

    val SAVE_E4 =
      SYNC_JSON.encodeToString(
        AddLinesRequest(
          "Vienna",
          RepertoireColor.WHITE,
          "1. e4",
          AddLinesMode.SAVE,
        ),
      )
  }
}
