package proj.memorchess.axl.server.auth.issuer

import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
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
import proj.memorchess.axl.server.auth.SYNC_AUTH
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.callerId
import proj.memorchess.axl.server.auth.link.AccountLinker
import proj.memorchess.axl.server.auth.link.LinkOutcome
import proj.memorchess.axl.server.auth.upstream.SharedUpstreamToken
import proj.memorchess.axl.server.auth.upstream.Upstream
import proj.memorchess.axl.server.auth.upstream.UpstreamCode
import proj.memorchess.axl.server.auth.upstream.UpstreamLogin
import proj.memorchess.axl.server.auth.upstream.branding
import proj.memorchess.axl.server.auth.users.LinkedSignIn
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
      post("/oauth/link/confirm") { confirmLink(deps) }
      post("/oauth/token") { token(deps) }
      authenticate(SYNC_AUTH) {
        post("/oauth/link") {
          val ticket = deps.grants.createLinkTicket(call.callerId)
          call.noStore()
          call.respond(LinkTicketResponse(ticket.value))
        }
        get("/oauth/sign-ins") {
          val signIns =
            deps.users.signIns(call.callerId).map { SignInEntry(it.provider.wireName, it.name) }
          call.noStore()
          call.respond(SignInsResponse(signIns))
        }
      }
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
  val linkTarget =
    params["link_ticket"]?.let {
      deps.grants.redeemLinkTicket(LinkTicket(it))
        ?: return respondPage(HttpStatusCode.BadRequest, errorPage(call.locale()))
    }
  val loginId =
    deps.grants.createPendingLogin(
      PendingLogin(client.id, redirectUri, challenge, state, linkTarget),
    )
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
  val target = login.linkTarget
  if (target != null) return startLink(deps, login, target, upstreamLogin)
  val userId = deps.users.resolve(upstreamLogin.identity)
  val code = deps.grants.issueCode(login, userId, upstream.provider, upstreamLogin.sharedToken)
  logger.info("{} sign-in completed", upstream.provider.wireName)
  call.respondRedirect(back("code" to code.value))
}

/**
 * Records the link of [upstreamLogin] to [target]. A login no other account owns gets its code at
 * once. A login of another account first shows the confirm page.
 */
private suspend fun RoutingContext.startLink(
  deps: IssuerDependencies,
  login: PendingLogin,
  target: UserId,
  upstreamLogin: UpstreamLogin,
) {
  val identity = upstreamLogin.identity
  val source = deps.users.ownerOf(identity)?.takeIf { it != target }
  val link = PendingLink(login, target, source, identity, upstreamLogin.sharedToken)
  val (key, confirmation) = deps.grants.createPendingLink(link, confirmed = source == null)
  if (source == null) return redirectWithLinkCode(deps, key, link)
  val view =
    MergeView(
      target = deps.users.signIns(target).firstOrNull().label(),
      provider = identity.provider,
      login =
        identity.displayName ?: identity.email?.email?.value ?: identity.provider.branding.name,
      counts = deps.linker.counts(source),
      fits = deps.linker.fits(source, target),
    )
  respondPage(HttpStatusCode.OK, confirmPage(confirmation, view, call.locale()))
}

/** How the confirm page names an account: its oldest login's name, else that login's provider. */
private fun LinkedSignIn?.label(): String =
  this?.let { it.name ?: it.provider.branding.name }.orEmpty()

private suspend fun RoutingContext.redirectWithLinkCode(
  deps: IssuerDependencies,
  key: PendingLinkKey,
  link: PendingLink,
) {
  val code =
    deps.grants.issueCode(link.login, link.target, link.identity.provider, link.sharedToken, key)
  logger.info("{} link ready", link.identity.provider.wireName)
  call.respondRedirect(
    link.login.redirectUri.with("code" to code.value, "state" to link.login.clientState.value),
  )
}

private suspend fun RoutingContext.confirmLink(deps: IssuerDependencies) {
  val form = call.receiveParameters()
  val confirmation = form["confirmation"]?.let(::LinkConfirmation)
  val decision = form["decision"]
  suspend fun error() = respondPage(HttpStatusCode.BadRequest, errorPage(call.locale()))
  if (confirmation == null) return error()
  when (decision) {
    "merge" -> {
      val (key, link) = deps.grants.confirmPendingLink(confirmation) ?: return error()
      redirectWithLinkCode(deps, key, link)
    }
    "cancel" -> {
      val link = deps.grants.cancelPendingLink(confirmation) ?: return error()
      call.respondRedirect(
        link.login.redirectUri.with(
          "error" to "access_denied",
          "state" to link.login.clientState.value,
        ),
      )
    }
    else -> error()
  }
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
      val link = redeemed.link
      if (link != null) {
        if (deps.linker.complete(link, redeemed.userId) != LinkOutcome.Linked) {
          return tokenError("invalid_grant")
        }
        logger.info("{} link completed", redeemed.provider.wireName)
        // The app keeps the session it linked from; only the shared upstream token is new to it.
        return respondTokens(
          deps,
          redeemed.userId,
          redeemed.provider,
          clientId,
          refresh = null,
          redeemed.sharedToken,
        )
      }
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
  refresh: IssuedRefreshToken?,
  sharedToken: SharedUpstreamToken? = null,
) {
  call.noStore()
  call.respond(
    TokenResponse(
      accessToken = deps.signer.accessToken(userId, clientId).value,
      tokenType = "Bearer",
      expiresIn = ACCESS_TOKEN_LIFETIME.inWholeSeconds,
      refreshToken = refresh?.value,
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
  // Left out of the answer of a link, which keeps the session it was started from.
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  @SerialName("refresh_token")
  val refreshToken: String? = null,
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

@Serializable
private data class LinkTicketResponse(@SerialName("link_ticket") val linkTicket: String)

@Serializable
private data class SignInsResponse(@SerialName("sign_ins") val signIns: List<SignInEntry>)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class SignInEntry(
  val provider: String,
  @EncodeDefault(EncodeDefault.Mode.NEVER) val name: String? = null,
)
