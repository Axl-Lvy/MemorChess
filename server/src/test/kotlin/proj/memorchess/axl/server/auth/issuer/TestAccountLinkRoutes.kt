package proj.memorchess.axl.server.auth.issuer

import com.auth0.jwt.JWT
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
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
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DevicePlatform
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.NodeSyncRow
import proj.memorchess.axl.core.sync.SyncPushRequest
import proj.memorchess.axl.server.RateLimitTier
import proj.memorchess.axl.server.RateLimitTiers
import proj.memorchess.axl.server.ServerStores
import proj.memorchess.axl.server.auth.UserId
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
import proj.memorchess.axl.testpositions.TestPositions.unused

/** An upstream that signs in whoever [identity] names at the time of the callback. */
private class SwitchableUpstream(
  override val provider: UpstreamProvider,
  private val identity: () -> UpstreamIdentity,
  private val sharedToken: SharedUpstreamToken? = null,
) : Upstream {
  override fun authorizationUrl(state: LoginId, verifier: UpstreamVerifier, callback: String) =
    "https://upstream.test/auth?state=${state.value}"

  override suspend fun identify(code: UpstreamCode, verifier: UpstreamVerifier, callback: String) =
    UpstreamLogin(identity(), sharedToken)
}

/** Verifies linking a second login to an account through the issuer routes. */
class TestAccountLinkRoutes {

  private val roomy = RateLimitTier(limit = 1_000, refillPeriod = 1.minutes)

  private val desktop = "memorchess-desktop"

  private val redirect = "http://127.0.0.1:9009/callback"

  private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"

  private val challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

  private val now = Instant.fromEpochSeconds(System.currentTimeMillis() / 1000)

  private val google = identity(UpstreamProvider.GOOGLE, "Ann Example")

  private val lichess = identity(UpstreamProvider.LICHESS, "magnus")

  private val keys = IssuerKeys.generate()

  private val sync = SyncStore(PostgresTestDb.dataSource())

  private fun identity(provider: UpstreamProvider, name: String) =
    UpstreamIdentity(provider, UpstreamUserId(UUID.randomUUID().toString()), null, name)

  private fun withIssuer(
    linkStore: SyncStore = sync,
    block: suspend (HttpClient) -> Unit,
  ) = testApplication {
    val config = testServerConfig()
    application {
      serverModules(
        config = config,
        jwkProvider = keys.jwkProvider(),
        stores =
          ServerStores(
            sync,
            RepertoireStore(PostgresTestDb.dataSource()),
            CoachKeyStore(PostgresTestDb.dataSource(), clock = { now }),
          ),
        readiness = { true },
        clock = { now },
        rateLimits = RateLimitTiers(roomy, roomy, roomy, roomy, roomy),
        issuer =
          testIssuerDependencies(
            PostgresTestDb.dataSource(),
            config,
            { now },
            upstreams =
              mapOf(
                UpstreamProvider.GOOGLE to SwitchableUpstream(UpstreamProvider.GOOGLE, { google }),
                UpstreamProvider.LICHESS to
                  SwitchableUpstream(
                    UpstreamProvider.LICHESS,
                    { lichess },
                    SharedUpstreamToken("lichess-token"),
                  ),
              ),
            keys = keys,
            syncStore = linkStore,
          ),
      )
    }
    block(createClient { followRedirects = false })
  }

  private suspend fun HttpClient.authorize(linkTicket: String? = null): HttpResponse =
    get("/oauth/authorize") {
      url.parameters.append("response_type", "code")
      url.parameters.append("client_id", desktop)
      url.parameters.append("redirect_uri", redirect)
      url.parameters.append("state", "client-state")
      url.parameters.append("code_challenge", challenge)
      url.parameters.append("code_challenge_method", "S256")
      linkTicket?.let { url.parameters.append("link_ticket", it) }
    }

  /** Runs the browser part of a sign-in with [provider] and returns the callback answer. */
  private suspend fun HttpClient.callback(
    provider: UpstreamProvider,
    linkTicket: String? = null,
  ): HttpResponse {
    val page = authorize(linkTicket).bodyAsText()
    val loginId =
      Regex("/oauth/upstream/${provider.wireName}\\?login=([A-Za-z0-9_-]+)")
        .find(page)!!
        .groupValues[1]
    get("/oauth/upstream/${provider.wireName}?login=$loginId").status shouldBe HttpStatusCode.Found
    return get("/oauth/callback/${provider.wireName}?state=$loginId&code=upstream-code")
  }

  private suspend fun HttpClient.exchange(code: String) =
    submitForm(
      "/oauth/token",
      Parameters.build {
        append("grant_type", "authorization_code")
        append("code", code)
        append("redirect_uri", redirect)
        append("client_id", desktop)
        append("code_verifier", verifier)
      },
    )

  /** Signs in with [provider] and returns the token answer. */
  private suspend fun HttpClient.signIn(provider: UpstreamProvider): JsonObject =
    exchange(callback(provider).redirect().parameters["code"]!!).json()

  private suspend fun HttpClient.linkTicket(accessToken: String): String =
    post("/oauth/link") { header(HttpHeaders.Authorization, "Bearer $accessToken") }
      .json()
      .string("link_ticket")

  /**
   * Starts a link of [provider] for the holder of [accessToken] and returns the callback answer.
   */
  private suspend fun HttpClient.linkCallback(
    accessToken: String,
    provider: UpstreamProvider,
  ): HttpResponse = callback(provider, linkTicket(accessToken))

  private suspend fun HttpClient.confirm(confirmation: String, decision: String) =
    submitForm(
      "/oauth/link/confirm",
      Parameters.build {
        append("confirmation", confirmation)
        append("decision", decision)
      },
    )

  private suspend fun HttpClient.signIns(accessToken: String): List<Pair<String, String>> =
    get("/oauth/sign-ins") { header(HttpHeaders.Authorization, "Bearer $accessToken") }
      .json()["sign_ins"]!!
      .jsonArray
      .map { it.jsonObject.string("provider") to it.jsonObject.string("name") }

  private suspend fun HttpClient.syncStatus(accessToken: String) =
    get("/v1/me/devices/${UUID.randomUUID()}/status") {
        header(HttpHeaders.Authorization, "Bearer $accessToken")
      }
      .status

  private suspend fun HttpResponse.confirmation(): String =
    Regex("name=\"confirmation\" value=\"([^\"]+)\"").find(bodyAsText())!!.groupValues[1]

  private fun HttpResponse.redirect(): Url {
    status shouldBe HttpStatusCode.Found
    return Url(headers[HttpHeaders.Location]!!)
  }

  private suspend fun HttpResponse.json(): JsonObject =
    Json.parseToJsonElement(bodyAsText()).jsonObject

  private fun JsonObject.string(name: String) = this[name]!!.jsonPrimitive.content

  private fun JsonObject.subject(): String = JWT.decode(string("access_token")).subject

  private suspend fun pushNode(user: String, key: PositionKey = unused(1).single()) {
    val device = DeviceId.random()
    sync.registerDevice(UserId(user), device, DevicePlatform.JVM, afterReset = false, now)
    val node =
      NodeSyncRow(
        positionKey = key,
        dueDate = now,
        lastReview = null,
        firstReview = null,
        stability = 1.0,
        difficulty = 1.0,
        reps = 0,
        lapses = 0,
        phase = "NEW",
        step = 0,
        isDeleted = false,
        updatedAt = now,
        originDevice = device,
        deviceSeq = DeviceSeq(1),
      )
    sync.push(
      UserId(user),
      device,
      SyncPushRequest(listOf(node), emptyList(), emptyList(), emptyList(), emptyList(), device),
      now,
    )
  }

  @Test
  fun `linking a new login attaches it and keeps the account`() = withIssuer { client ->
    val account = client.signIn(UpstreamProvider.GOOGLE)

    val code =
      client
        .linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)
        .redirect()
        .parameters["code"]!!
    val tokens = client.exchange(code).json()

    tokens["refresh_token"].shouldBeNull()
    tokens.subject() shouldBe account.subject()
    tokens.string("upstream_access_token") shouldBe "lichess-token"
    client.signIns(account.string("access_token")) shouldContainExactly
      listOf("google" to "Ann Example", "lichess" to "magnus")
    client.signIn(UpstreamProvider.LICHESS).subject() shouldBe account.subject()
  }

  @Test
  fun `linking a login of another account shows the confirm page`() = withIssuer { client ->
    client.signIn(UpstreamProvider.LICHESS)
    val account = client.signIn(UpstreamProvider.GOOGLE)

    val page = client.linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)

    page.status shouldBe HttpStatusCode.OK
    val html = page.bodyAsText()
    html shouldContain "Merge accounts?"
    html shouldContain "Ann Example"
    html shouldContain "magnus"
    html shouldContain """value="merge""""
  }

  @Test
  fun `confirming merges the accounts at code redemption`() = withIssuer { client ->
    val other = client.signIn(UpstreamProvider.LICHESS)
    pushNode(other.subject())
    val account = client.signIn(UpstreamProvider.GOOGLE)
    val page = client.linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)

    val back = client.confirm(page.confirmation(), "merge").redirect()
    val tokens = client.exchange(back.parameters["code"]!!).json()

    back.parameters["state"] shouldBe "client-state"
    tokens.subject() shouldBe account.subject()
    tokens["refresh_token"].shouldBeNull()
    sync.liveCounts(UserId(account.subject())).positions shouldBe 1
    client.syncStatus(other.string("access_token")) shouldBe HttpStatusCode.Unauthorized
    client.signIn(UpstreamProvider.LICHESS).subject() shouldBe account.subject()
  }

  @Test
  fun `nothing merges before the code is redeemed`() = withIssuer { client ->
    val other = client.signIn(UpstreamProvider.LICHESS)
    val account = client.signIn(UpstreamProvider.GOOGLE)
    val page = client.linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)

    client.confirm(page.confirmation(), "merge").redirect()

    client.syncStatus(other.string("access_token")) shouldNotBe HttpStatusCode.Unauthorized
    client.signIn(UpstreamProvider.LICHESS).subject() shouldBe other.subject()
  }

  @Test
  fun `cancelling returns access_denied with the client state`() = withIssuer { client ->
    val other = client.signIn(UpstreamProvider.LICHESS)
    val account = client.signIn(UpstreamProvider.GOOGLE)
    val page = client.linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)
    val confirmation = page.confirmation()

    val back = client.confirm(confirmation, "cancel").redirect()

    back.parameters["error"] shouldBe "access_denied"
    back.parameters["state"] shouldBe "client-state"
    client.confirm(confirmation, "merge").status shouldBe HttpStatusCode.BadRequest
    client.signIn(UpstreamProvider.LICHESS).subject() shouldBe other.subject()
  }

  @Test
  fun `linking a login already on the account returns a code and merges nothing`() =
    withIssuer { client ->
      val account = client.signIn(UpstreamProvider.GOOGLE)

      val code =
        client
          .linkCallback(account.string("access_token"), UpstreamProvider.GOOGLE)
          .redirect()
          .parameters["code"]!!
      val tokens = client.exchange(code).json()

      tokens.subject() shouldBe account.subject()
      client.signIns(account.string("access_token")) shouldContainExactly
        listOf("google" to "Ann Example")
    }

  @Test
  fun `a reused link ticket gives the error page`() = withIssuer { client ->
    val account = client.signIn(UpstreamProvider.GOOGLE)
    val ticket = client.linkTicket(account.string("access_token"))
    client.authorize(ticket).status shouldBe HttpStatusCode.OK

    val reused = client.authorize(ticket)

    reused.status shouldBe HttpStatusCode.BadRequest
    reused.bodyAsText() shouldContain "Link expired"
  }

  @Test
  fun `an unknown confirmation gives the error page`() = withIssuer { client ->
    val answer = client.confirm("not-a-confirmation", "merge")

    answer.status shouldBe HttpStatusCode.BadRequest
    answer.bodyAsText() shouldContain "Link expired"
  }

  @Test
  fun `an unknown decision gives the error page and keeps the link`() = withIssuer { client ->
    client.signIn(UpstreamProvider.LICHESS)
    val account = client.signIn(UpstreamProvider.GOOGLE)
    val page = client.linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)
    val confirmation = page.confirmation()

    client.confirm(confirmation, "maybe").status shouldBe HttpStatusCode.BadRequest

    client.confirm(confirmation, "merge").status shouldBe HttpStatusCode.Found
  }

  @Test
  fun `the confirm page offers only cancel when the merge is over a cap`() =
    withIssuer(linkStore = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 1)) { client ->
      val other = client.signIn(UpstreamProvider.LICHESS)
      pushNode(other.subject())
      val account = client.signIn(UpstreamProvider.GOOGLE)
      pushNode(account.subject())

      val page = client.linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)

      val html = page.bodyAsText()
      html shouldContain "over the limit"
      html shouldNotContain """value="merge""""
      html shouldContain """value="cancel""""
    }

  @Test
  fun `a merge over a cap at redemption answers invalid_grant`() =
    withIssuer(linkStore = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 1)) { client ->
      val other = client.signIn(UpstreamProvider.LICHESS)
      pushNode(other.subject())
      val account = client.signIn(UpstreamProvider.GOOGLE)
      pushNode(account.subject())
      val page = client.linkCallback(account.string("access_token"), UpstreamProvider.LICHESS)
      val code = client.confirm(page.confirmation(), "merge").redirect().parameters["code"]!!

      val answer = client.exchange(code)

      answer.status shouldBe HttpStatusCode.BadRequest
      answer.json().string("error") shouldBe "invalid_grant"
      client.signIn(UpstreamProvider.LICHESS).subject() shouldBe other.subject()
    }

  @Test
  fun `link and sign-ins need a bearer token`() = withIssuer { client ->
    client.post("/oauth/link").status shouldBe HttpStatusCode.Unauthorized
    client.get("/oauth/sign-ins").status shouldBe HttpStatusCode.Unauthorized
  }

  @Test
  fun `a plain sign-in still gets a refresh token`() = withIssuer { client ->
    client.signIn(UpstreamProvider.GOOGLE)["refresh_token"] shouldNotBe null
  }
}
