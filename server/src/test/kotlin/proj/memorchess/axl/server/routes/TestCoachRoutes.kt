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
import proj.memorchess.axl.core.coach.CoachAddLinesRequest
import proj.memorchess.axl.core.coach.CoachAddLinesResponse
import proj.memorchess.axl.core.coach.CoachAddMode
import proj.memorchess.axl.core.coach.CoachAddOutcome
import proj.memorchess.axl.core.coach.CoachKeyCreatedResponse
import proj.memorchess.axl.core.coach.CoachKeyStatusResponse
import proj.memorchess.axl.core.coach.CoachLinesResponse
import proj.memorchess.axl.core.coach.CoachProgressResponse
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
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
import proj.memorchess.axl.server.coach.COACH_NOW
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.coach.hold
import proj.memorchess.axl.server.coach.node
import proj.memorchess.axl.server.coach.rows
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.serverModules
import proj.memorchess.axl.server.sync.SyncStore
import proj.memorchess.axl.testpositions.TestPositions.distinct
import proj.memorchess.axl.testpositions.TestPositions.unused

/** Drives the coach API through every module a deployment mounts. */
class TestCoachRoutes {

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
            CoachKeyStore(dataSource, clock = { COACH_NOW }),
          ),
        readiness = { true },
        clock = { COACH_NOW },
        rateLimits = RateLimitTiers(roomy, roomy, roomy, roomy, roomy),
        issuer = testIssuerDependencies(dataSource, config, { COACH_NOW }),
      )
    }
    block(createClient {})
  }

  private suspend inline fun <reified T> HttpResponse.decoded(): T =
    SYNC_JSON.decodeFromString(bodyAsText())

  private suspend fun HttpClient.createKey(): String =
    post(KEY_ROUTE) { bearerAuth(session) }.decoded<CoachKeyCreatedResponse>().key.value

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
    client.read(KEY_ROUTE, session).decoded<CoachKeyStatusResponse>().createdAt shouldBe null

    val created = client.post(KEY_ROUTE) { bearerAuth(session) }

    created.status shouldBe HttpStatusCode.Created
    created.headers[HttpHeaders.CacheControl] shouldBe "no-store"
    client.read(KEY_ROUTE, session).decoded<CoachKeyStatusResponse>().createdAt shouldBe COACH_NOW
    val key = created.decoded<CoachKeyCreatedResponse>().key.value
    client.read(PROGRESS_ROUTE, key).status shouldBe HttpStatusCode.OK

    client.delete(KEY_ROUTE) { bearerAuth(session) }.status shouldBe HttpStatusCode.NoContent

    client.read(KEY_ROUTE, session).decoded<CoachKeyStatusResponse>().createdAt shouldBe null
    client
      .read(PROGRESS_ROUTE, key)
      .shouldBeRefusedWith(HttpStatusCode.Unauthorized, ApiErrorCode.UNAUTHORIZED)
  }

  @Test
  fun `the coach routes refuse anything but a current key`() = withServer { client ->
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
  fun `a coach key opens no other route`() = withServer { client ->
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

    client.read(LINES_ROUTE, key).decoded<CoachLinesResponse>().untagged shouldBe emptyList()
    store.rowsOf(other).edges.map { it.move } shouldBe listOf("d4")
  }

  @Test
  fun `a saved line is read back in the lines and the progress`() = withServer { client ->
    val key = client.createKey()

    val answer = client.postLines(key, SAVE_E4)

    answer.status shouldBe HttpStatusCode.OK
    answer.decoded<CoachAddLinesResponse>().outcome shouldBe CoachAddOutcome.SAVED
    client.read(LINES_ROUTE, key).decoded<CoachLinesResponse>().repertoires.single().lines shouldBe
      listOf("1. e4")
    val progress = client.read(PROGRESS_ROUTE, key).decoded<CoachProgressResponse>()
    progress.serverTime shouldBe COACH_NOW
    progress.cards.new shouldBe 1
  }

  @Test
  fun `a request that states no mode writes nothing`() = withServer { client ->
    val key = client.createKey()

    val answer = client.postLines(key, """{"repertoire":"Vienna","side":"white","pgn":"1. e4"}""")

    answer.decoded<CoachAddLinesResponse>().outcome shouldBe CoachAddOutcome.PREVIEW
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
  fun `the weakest cards are limited`() = withServer { client ->
    val positions = distinct(MAX_WEAKEST + 1)
    store.amend(user) {
      val nodes = positions.map { node(it, lastReview = COACH_NOW) }
      rows(nodes = nodes, edges = answersTo(positions)) to Unit
    }
    val key = client.createKey()

    suspend fun weakest(query: String) =
      client.read(PROGRESS_ROUTE + query, key).decoded<CoachProgressResponse>().weakest.size

    weakest("") shouldBe 20
    weakest("?limit=1") shouldBe 1
    weakest("?limit=$MAX_WEAKEST") shouldBe MAX_WEAKEST
    weakest("?limit=${MAX_WEAKEST + 1}") shouldBe MAX_WEAKEST
    client.read("$PROGRESS_ROUTE?limit=0", key).status shouldBe HttpStatusCode.BadRequest
  }

  private companion object {
    const val KEY_ROUTE = "/v1/me/coach-key"
    const val PROGRESS_ROUTE = "/v1/coach/progress"
    const val LINES_ROUTE = "/v1/coach/lines"

    val SAVE_E4 =
      SYNC_JSON.encodeToString(
        CoachAddLinesRequest(
          "Vienna",
          RepertoireColor.WHITE,
          "1. e4",
          CoachAddMode.SAVE,
        ),
      )
  }
}
