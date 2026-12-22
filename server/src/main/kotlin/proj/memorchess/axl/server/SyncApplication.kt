package proj.memorchess.axl.server

import com.auth0.jwk.JwkProvider
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.application.pluginOrNull
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.contentLength
import io.ktor.server.request.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.serialization.SerializationException
import org.slf4j.LoggerFactory
import proj.memorchess.axl.core.data.InvalidPositionKeyException
import proj.memorchess.axl.core.sync.ApiError
import proj.memorchess.axl.core.sync.ApiErrorCode
import proj.memorchess.axl.core.sync.SYNC_JSON
import proj.memorchess.axl.server.auth.Caller
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.installJwtAuth
import proj.memorchess.axl.server.auth.issuer.IssuerDependencies
import proj.memorchess.axl.server.auth.issuer.issuerModule
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.coach.InvalidLinesException
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.routes.coachModule
import proj.memorchess.axl.server.routes.repertoireModule
import proj.memorchess.axl.server.routes.syncRoutes
import proj.memorchess.axl.server.routes.versionRoute
import proj.memorchess.axl.server.sync.QuotaExceededException
import proj.memorchess.axl.server.sync.ResyncRequiredException
import proj.memorchess.axl.server.sync.SyncStore
import proj.memorchess.axl.server.sync.UnknownDeviceException

/** Largest request body accepted, checked on the declared length before any byte is buffered. */
internal const val MAX_BODY_BYTES: Long = 8L * 1024 * 1024

private val logger = LoggerFactory.getLogger("proj.memorchess.axl.server")

/** A request that exceeded a server side cap, whether in bytes or in row count. */
internal class TooLargeException(message: String) : Exception(message)

/** One named budget: requests allowed per [refillPeriod], reset in full at each period's end. */
internal data class RateLimitTier(val limit: Int, val refillPeriod: Duration)

/**
 * Every rate limit tier the server enforces. Tests build their own instance with tiny budgets.
 *
 * @property syncWrite Authenticated writes, keyed by caller.
 * @property syncRead Authenticated reads, keyed by caller.
 * @property publicRead Anonymous reads, keyed by caller IP.
 * @property admin The moderation route, keyed by caller IP. It has no credential of its own, so
 *   this budget only slows whoever reaches it.
 * @property oauth The sign-in legs and the token endpoint, keyed by caller IP.
 */
internal data class RateLimitTiers(
  val syncWrite: RateLimitTier,
  val syncRead: RateLimitTier,
  val publicRead: RateLimitTier,
  val admin: RateLimitTier,
  val oauth: RateLimitTier,
)

/** The budgets every production deployment enforces. */
internal val PRODUCTION_RATE_LIMITS =
  RateLimitTiers(
    syncWrite = RateLimitTier(60, 1.minutes),
    syncRead = RateLimitTier(300, 1.minutes),
    publicRead = RateLimitTier(300, 1.minutes),
    admin = RateLimitTier(30, 1.minutes),
    oauth = RateLimitTier(30, 1.minutes),
  )

internal val RATE_LIMIT_SYNC_WRITE = RateLimitName("sync-write")
internal val RATE_LIMIT_SYNC_READ = RateLimitName("sync-read")
internal val RATE_LIMIT_PUBLIC_READ = RateLimitName("public-read")
internal val RATE_LIMIT_ADMIN = RateLimitName("admin")
internal val RATE_LIMIT_OAUTH = RateLimitName("oauth")

/**
 * Assembles the server: plugins, error mapping, probes and routes.
 *
 * Every collaborator is a parameter so a test builds the same module production does.
 *
 * @param readiness Whether the server can currently do work, answered by `/ready`.
 * @param clock Source of server time, substituted in tests that pin the skew boundary.
 * @param rateLimits The request budgets to enforce, substituted in tests that need to exhaust one.
 * @param accountActive Whether a token's subject may still sync. `false` answers 401.
 */
internal fun Application.syncModule(
  config: ServerConfig,
  jwkProvider: JwkProvider,
  store: SyncStore,
  readiness: suspend () -> Boolean,
  clock: () -> Instant = Clock.System::now,
  rateLimits: RateLimitTiers = PRODUCTION_RATE_LIMITS,
  accountActive: suspend (UserId) -> Boolean = { true },
) {
  install(ContentNegotiation) { json(SYNC_JSON) }
  installErrorMapping()
  installBodySizeGuard()
  installRateLimiting(rateLimits)
  installJwtAuth(config, jwkProvider, accountActive)

  routing {
    versionRoute()
    get("/health") { call.respondText("ok") }
    get("/ready") {
      if (readiness()) call.respondText("ok")
      else
        call.respond(
          HttpStatusCode.ServiceUnavailable,
          ApiError(ApiErrorCode.INTERNAL, "the server is not ready"),
        )
    }
    syncRoutes(store, clock)
  }
}

/**
 * Mounts every module a deployment answers requests with: sync, the sign-in issuer, the repertoire
 * catalog, then the coach API.
 *
 * @param clock Source of server time, substituted in tests that pin the skew boundary.
 * @param rateLimits The request budgets to enforce, substituted in tests that need to exhaust one.
 */
internal fun Application.serverModules(
  config: ServerConfig,
  jwkProvider: JwkProvider,
  stores: ServerStores,
  readiness: suspend () -> Boolean,
  clock: () -> Instant,
  rateLimits: RateLimitTiers,
  issuer: IssuerDependencies,
) {
  syncModule(config, jwkProvider, stores.sync, readiness, clock, rateLimits, issuer.users::isActive)
  issuerModule(config, issuer)
  repertoireModule(stores.repertoires, clock, rateLimits)
  coachModule(stores.sync, stores.coachKeys, clock, rateLimits, issuer.users::isActive)
}

/** The stores behind the sync API, the repertoire catalog and the coach API. */
internal class ServerStores(
  val sync: SyncStore,
  val repertoires: RepertoireStore,
  val coachKeys: CoachKeyStore,
)

/**
 * Installs the named rate limit tiers if not already installed.
 *
 * Both [syncModule] and [proj.memorchess.axl.server.routes.repertoireModule] call this, in either
 * order, so neither may assume the other registered the tiers.
 */
internal fun Application.installRateLimiting(tiers: RateLimitTiers = PRODUCTION_RATE_LIMITS) {
  if (pluginOrNull(RateLimit) != null) return
  install(RateLimit) {
    register(RATE_LIMIT_SYNC_WRITE) {
      rateLimiter(limit = tiers.syncWrite.limit, refillPeriod = tiers.syncWrite.refillPeriod)
      requestKey { call -> call.callerKey() }
    }
    register(RATE_LIMIT_SYNC_READ) {
      rateLimiter(limit = tiers.syncRead.limit, refillPeriod = tiers.syncRead.refillPeriod)
      requestKey { call -> call.callerKey() }
    }
    register(RATE_LIMIT_PUBLIC_READ) {
      rateLimiter(limit = tiers.publicRead.limit, refillPeriod = tiers.publicRead.refillPeriod)
      requestKey { call -> call.clientIp() }
    }
    register(RATE_LIMIT_ADMIN) {
      rateLimiter(limit = tiers.admin.limit, refillPeriod = tiers.admin.refillPeriod)
      requestKey { call -> call.clientIp() }
    }
    register(RATE_LIMIT_OAUTH) {
      rateLimiter(limit = tiers.oauth.limit, refillPeriod = tiers.oauth.refillPeriod)
      requestKey { call -> call.clientIp() }
    }
  }
}

/** The authenticated caller's user id, or its IP on a route with no principal. */
private fun ApplicationCall.callerKey(): String = principal<Caller>()?.userId?.value ?: clientIp()

/**
 * The caller's IP, from Cloudflare's header, since the socket address is always Cloudflare's edge.
 *
 * The header is trustworthy only while the origin is reachable exclusively through Cloudflare. If
 * it is ever exposed directly, [RateLimitTiers.publicRead] and [RateLimitTiers.admin] are trivially
 * bypassed; the sync tiers key on the verified JWT subject and are unaffected.
 */
private fun ApplicationCall.clientIp(): String =
  request.header("CF-Connecting-IP") ?: request.local.remoteHost

/** The message of the [InvalidPositionKeyException] in this cause chain, if it holds one. */
private fun Throwable.invalidPositionKeyMessage(): String? =
  generateSequence(this) { it.cause }
    .filterIsInstance<InvalidPositionKeyException>()
    .firstOrNull()
    ?.message

/** Maps every failure to an [ApiError], so no stack trace or SQL text reaches a caller. */
private fun Application.installErrorMapping() {
  install(StatusPages) {
    // The RateLimit plugin answers with an empty body; rewrite it to the common ApiError shape.
    status(HttpStatusCode.TooManyRequests) { call, status ->
      call.respond(status, ApiError(ApiErrorCode.RATE_LIMITED, "too many requests, slow down"))
    }
    exception<BadRequestException> { call, cause ->
      call.respond(
        HttpStatusCode.BadRequest,
        ApiError(
          ApiErrorCode.BAD_REQUEST,
          cause.invalidPositionKeyMessage() ?: cause.message ?: "malformed request",
        ),
      )
    }
    exception<NotFoundException> { call, cause ->
      call.respond(
        HttpStatusCode.NotFound,
        ApiError(ApiErrorCode.NOT_FOUND, cause.message ?: "no such resource"),
      )
    }
    exception<InvalidLinesException> { call, cause ->
      call.respond(
        HttpStatusCode.BadRequest,
        ApiError(ApiErrorCode.BAD_REQUEST, cause.message ?: "the lines cannot be added"),
      )
    }
    exception<UnknownDeviceException> { call, cause ->
      call.respond(
        HttpStatusCode.BadRequest,
        ApiError(ApiErrorCode.BAD_REQUEST, cause.message ?: "unknown device"),
      )
    }
    exception<ResyncRequiredException> { call, cause ->
      call.respond(
        HttpStatusCode.Gone,
        ApiError(ApiErrorCode.RESYNC_REQUIRED, cause.message ?: "the caller must resync"),
      )
    }
    exception<SerializationException> { call, cause ->
      call.respond(
        HttpStatusCode.BadRequest,
        ApiError(
          ApiErrorCode.BAD_REQUEST,
          cause.invalidPositionKeyMessage() ?: "the request body could not be decoded",
        ),
      )
    }
    exception<TooLargeException> { call, cause ->
      call.respond(
        HttpStatusCode.PayloadTooLarge,
        ApiError(ApiErrorCode.TOO_LARGE, cause.message ?: "the request was too large"),
      )
    }
    exception<QuotaExceededException> { call, cause ->
      call.respond(
        HttpStatusCode.Forbidden,
        ApiError(ApiErrorCode.QUOTA_EXCEEDED, cause.message ?: "a per user quota was exceeded"),
      )
    }
    exception<Throwable> { call, cause ->
      logger.error("unhandled failure serving ${call.request.local.uri}", cause)
      call.respond(
        HttpStatusCode.InternalServerError,
        ApiError(ApiErrorCode.INTERNAL, "the server failed to handle the request"),
      )
    }
  }
}

/** Refuses an oversized body on its declared length, before a byte of it is read. */
private fun Application.installBodySizeGuard() {
  intercept(ApplicationCallPipeline.Plugins) {
    val declared = call.request.contentLength()
    if (declared != null && declared > MAX_BODY_BYTES) {
      call.respond(
        HttpStatusCode.PayloadTooLarge,
        ApiError(ApiErrorCode.TOO_LARGE, "the request body exceeds $MAX_BODY_BYTES bytes"),
      )
      finish()
    }
  }
}
