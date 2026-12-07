package proj.memorchess.axl.server.auth.issuer

import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.slf4j.LoggerFactory
import proj.memorchess.axl.server.RATE_LIMIT_OAUTH
import proj.memorchess.axl.server.ServerConfig
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.link.AccountLinker
import proj.memorchess.axl.server.auth.upstream.SharedUpstreamToken
import proj.memorchess.axl.server.auth.upstream.Upstream
import proj.memorchess.axl.server.auth.upstream.UpstreamCode
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UserStore

private val logger = LoggerFactory.getLogger("proj.memorchess.axl.server.auth.issuer")

/** Everything the issuer routes work with. */
internal class IssuerDependencies(
  val keys: IssuerKeys,
  val signer: TokenSigner,
  val clients: ClientRegistry,
  val grants: GrantStore,
  val users: UserStore,
  val upstreams: Map<UpstreamProvider, Upstream>,
  val linker: AccountLinker,
)

/**
 * Mounts the OpenID Connect issuer: discovery, JWKS, the authorize page, the upstream legs and the
 * token endpoint. Needs the rate limit tiers and JSON content negotiation already installed.
 */
internal fun Application.issuerModule(config: ServerConfig, deps: IssuerDependencies) {
  val base = config.jwtIssuer.trimEnd('/')
  routing {
    get("/.well-known/openid-configuration") {
      respondJson(discovery(config.jwtIssuer, base))
    }
    get("/oauth/jwks.json") { respondJson(deps.keys.jwks()) }
    staticResources(LOGIN_ASSETS_PATH, "oauth/assets") {
      cacheControl { listOf(CacheControl.MaxAge(maxAgeSeconds = ASSET_MAX_AGE_SECONDS)) }
    }
    rateLimit(RATE_LIMIT_OAUTH) {
      // Every authorize writes a pending login, so it is limited like the other sign-in steps.
      get("/oauth/authorize") { authorize(deps) }
      get("/oauth/upstream/{provider}") { startUpstream(deps, base) }
      get("/oauth/callback/{provider}") { callback(deps, base) }
      post("/oauth/token") { token(deps) }
    }
  }
}

private fun discovery(issuer: String, base: String): JsonObject = buildJsonObject {
  put("issuer", issuer)
  put("authorization_endpoint", "$base/oauth/authorize")
  put("token_endpoint", "$base/oauth/token")
  put("jwks_uri", "$base/oauth/jwks.json")
  putJsonArray("response_types_supported") { add("code") }
  putJsonArray("grant_types_supported") {
    add("authorization_code")
    add("refresh_token")
  }
  putJsonArray("code_challenge_methods_supported") { add("S256") }
  putJsonArray("subject_types_supported") { add("public") }
  putJsonArray("id_token_signing_alg_values_supported") { add("ES256") }
  putJsonArray("token_endpoint_auth_methods_supported") { add("none") }
}

private suspend fun RoutingContext.authorize(deps: IssuerDependencies) {
  val params = call.request.queryParameters
  val client = params["client_id"]?.let { deps.clients.find(ClientId(it)) }
  val redirectUri = params["redirect_uri"]?.let(::RedirectUri)
  // Never redirect to a URI that is not registered for the client: that would be an open redirect.
  if (client == null || redirectUri == null || redirectUri !in client.redirectUris) {
    return respondPage(HttpStatusCode.BadRequest, errorPage(call.locale()))
  }
  val state = params["state"]?.takeIf { it.isNotEmpty() }?.let(::ClientState)
  val challenge = params["code_challenge"]?.takeIf { it.isNotEmpty() }?.let(::CodeChallenge)
  if (
    params["response_type"] != "code" ||
      state == null ||
      challenge == null ||
      params["code_challenge_method"] != "S256"
  ) {
    return call.respondRedirect(
      redirectUri.with("error" to "invalid_request", "state" to state?.value),
    )
  }
  val loginId =
    deps.grants.createPendingLogin(PendingLogin(client.id, redirectUri, challenge, state))
  respondPage(HttpStatusCode.OK, loginPage(loginId, deps.upstreams.keys, call.locale()))
}

private suspend fun RoutingContext.startUpstream(deps: IssuerDependencies, base: String) {
  val upstream = call.upstreamOrNull(deps) ?: return call.respond(HttpStatusCode.NotFound)
  val loginId = call.request.queryParameters["login"]?.let(::LoginId)
  val verifier = loginId?.let { deps.grants.startUpstream(it, upstream.provider) }
  if (loginId == null || verifier == null) {
    return respondPage(HttpStatusCode.BadRequest, errorPage(call.locale()))
  }
  call.respondRedirect(upstream.authorizationUrl(loginId, verifier, callbackOf(base, upstream)))
}

private suspend fun RoutingContext.callback(deps: IssuerDependencies, base: String) {
  val upstream = call.upstreamOrNull(deps) ?: return call.respond(HttpStatusCode.NotFound)
  val params = call.request.queryParameters
  val consumed =
    params["state"]?.let { deps.grants.consumePendingLogin(LoginId(it), upstream.provider) }
      ?: return respondPage(HttpStatusCode.BadRequest, errorPage(call.locale()))
  val login = consumed.login
  fun back(extra: Pair<String, String>) =
    login.redirectUri.with(extra, "state" to login.clientState.value)
  if (params["error"] != null) {
    logger.info("{} sign-in declined at the upstream", upstream.provider.wireName)
    return call.respondRedirect(back("error" to "access_denied"))
  }
  val upstreamLogin =
    params["code"]?.let {
      upstream.identify(UpstreamCode(it), consumed.upstreamVerifier, callbackOf(base, upstream))
    } ?: return call.respondRedirect(back("error" to "server_error"))
  val userId = deps.users.resolve(upstreamLogin.identity)
  val code = deps.grants.issueCode(login, userId, upstream.provider, upstreamLogin.sharedToken)
  logger.info("{} sign-in completed", upstream.provider.wireName)
  call.respondRedirect(back("code" to code.value))
}

private suspend fun RoutingContext.token(deps: IssuerDependencies) {
  val form = call.receiveParameters()
  val grantType = form["grant_type"] ?: return tokenError("invalid_request")
  val clientId = form["client_id"]?.let(::ClientId)
  when (grantType) {
    "authorization_code" -> {
      val code = form["code"]
      val redirectUri = form["redirect_uri"]
      val verifier = form["code_verifier"]
      if (clientId == null || code == null || redirectUri == null || verifier == null) {
        return tokenError("invalid_request")
      }
      if (deps.clients.find(clientId) == null) return tokenError("invalid_client")
      val redeemed =
        deps.grants.redeemCode(
          AuthorizationCode(code),
          clientId,
          RedirectUri(redirectUri),
          CodeVerifier(verifier),
        ) ?: return tokenError("invalid_grant")
      val refresh = deps.grants.issueRefreshToken(redeemed.userId, clientId, redeemed.provider)
      respondTokens(
        deps,
        redeemed.userId,
        redeemed.provider,
        clientId,
        refresh,
        redeemed.sharedToken,
      )
    }
    "refresh_token" -> {
      val refreshToken = form["refresh_token"]
      if (clientId == null || refreshToken == null) return tokenError("invalid_request")
      if (deps.clients.find(clientId) == null) return tokenError("invalid_client")
      when (val outcome = deps.grants.rotate(IssuedRefreshToken(refreshToken), clientId)) {
        is RotateOutcome.Rotated ->
          respondTokens(deps, outcome.userId, outcome.provider, clientId, outcome.next)
        RotateOutcome.Rejected -> tokenError("invalid_grant")
      }
    }
    else -> tokenError("unsupported_grant_type")
  }
}

private suspend fun RoutingContext.respondTokens(
  deps: IssuerDependencies,
  userId: UserId,
  provider: UpstreamProvider,
  clientId: ClientId,
  refresh: IssuedRefreshToken,
  sharedToken: SharedUpstreamToken? = null,
) {
  call.noStore()
  call.respond(
    TokenResponse(
      accessToken = deps.signer.accessToken(userId, clientId).value,
      tokenType = "Bearer",
      expiresIn = ACCESS_TOKEN_LIFETIME.inWholeSeconds,
      refreshToken = refresh.value,
      idToken =
        deps.signer.idToken(userId, clientId, deps.users.displayName(userId, provider)).value,
      upstreamAccessToken = sharedToken?.value,
      upstreamProvider = sharedToken?.let { provider.wireName },
    ),
  )
}

private suspend fun RoutingContext.tokenError(error: String) {
  call.noStore()
  call.respond(HttpStatusCode.BadRequest, TokenError(error))
}

private fun ApplicationCall.noStore() {
  response.header(HttpHeaders.CacheControl, "no-store")
  response.header(HttpHeaders.Pragma, "no-cache")
}

private fun ApplicationCall.upstreamOrNull(deps: IssuerDependencies): Upstream? =
  parameters["provider"]?.let(UpstreamProvider::fromWireName)?.let(deps.upstreams::get)

private fun callbackOf(base: String, upstream: Upstream): String =
  "$base/oauth/callback/${upstream.provider.wireName}"

/** This registered URI with [params] appended as a query. A `null` value is left out. */
private fun RedirectUri.with(vararg params: Pair<String, String?>): String =
  value +
    (if ('?' in value) "&" else "?") +
    params
      .filter { it.second != null }
      .joinToString("&") { (name, v) -> "$name=${v!!.encodeURLParameter()}" }

private suspend fun RoutingContext.respondPage(status: HttpStatusCode, html: String) {
  call.response.header("Content-Security-Policy", PAGE_CSP)
  call.response.header(HttpHeaders.CacheControl, "no-store")
  call.respondText(html, ContentType.Text.Html, status)
}

private fun ApplicationCall.locale(): LoginLocale =
  LoginLocale.fromAcceptLanguage(request.headers[HttpHeaders.AcceptLanguage])

// Inline styles and inline SVG only: no script, nothing from another origin, and no framing.
private const val PAGE_CSP =
  "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'"

private const val ASSET_MAX_AGE_SECONDS = 7 * 24 * 60 * 60

private suspend fun RoutingContext.respondJson(json: JsonObject) {
  call.respondText(json.toString(), ContentType.Application.Json)
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class TokenResponse(
  @SerialName("access_token") val accessToken: String,
  @SerialName("token_type") val tokenType: String,
  @SerialName("expires_in") val expiresIn: Long,
  @SerialName("refresh_token") val refreshToken: String,
  @SerialName("id_token") val idToken: String,
  // Left out of the answer when absent, so only a sign-in that shares a token carries the fields.
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  @SerialName("upstream_access_token")
  val upstreamAccessToken: String? = null,
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  @SerialName("upstream_provider")
  val upstreamProvider: String? = null,
)

@Serializable private data class TokenError(val error: String)
