package proj.memorchess.axl.server.routes

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlin.time.Instant
import proj.memorchess.axl.core.dataapi.AddLinesRequest
import proj.memorchess.axl.core.dataapi.ApiKeyCreatedResponse
import proj.memorchess.axl.core.dataapi.ApiKeyStatusResponse
import proj.memorchess.axl.server.RATE_LIMIT_SYNC_READ
import proj.memorchess.axl.server.RATE_LIMIT_SYNC_WRITE
import proj.memorchess.axl.server.RateLimitTiers
import proj.memorchess.axl.server.auth.API_KEY_AUTH
import proj.memorchess.axl.server.auth.SYNC_AUTH
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.callerId
import proj.memorchess.axl.server.auth.installApiKeyAuth
import proj.memorchess.axl.server.dataapi.ApiKeyStore
import proj.memorchess.axl.server.dataapi.LineAddition
import proj.memorchess.axl.server.dataapi.lines
import proj.memorchess.axl.server.dataapi.progress
import proj.memorchess.axl.server.installRateLimiting
import proj.memorchess.axl.server.sync.SyncStore

private const val KEY_ROUTE: String = "/v1/me/api-key"

/** How many hard cards a progress report holds when the caller states no `limit`. */
private const val DEFAULT_HARDEST: Int = 20

/** Most hard cards a progress report holds. */
internal const val MAX_HARDEST: Int = 100

/**
 * Mounts the data API: programmatic access to the synced data of one account with a personal key,
 * which the signed-in user creates and revokes. The key opens no other route.
 *
 * Needs the plugins of the sync module already installed.
 *
 * @param accountActive Whether a key's account may still be used. `false` answers 401.
 */
internal fun Application.dataModule(
  store: SyncStore,
  keys: ApiKeyStore,
  clock: () -> Instant,
  rateLimits: RateLimitTiers,
  accountActive: suspend (UserId) -> Boolean = { true },
) {
  installRateLimiting(rateLimits)
  installApiKeyAuth(keys, accountActive)
  routing {
    authenticate(SYNC_AUTH) { keyRoutes(keys) }
    authenticate(API_KEY_AUTH) { dataRoutes(store, clock) }
  }
}

private fun Route.keyRoutes(keys: ApiKeyStore) {
  rateLimit(RATE_LIMIT_SYNC_READ) {
    get(KEY_ROUTE) {
      call.respond(ApiKeyStatusResponse(keys.createdAt(call.callerId)))
    }
  }
  rateLimit(RATE_LIMIT_SYNC_WRITE) {
    post(KEY_ROUTE) {
      val created = keys.create(call.callerId)
      call.response.header(HttpHeaders.CacheControl, "no-store")
      call.respond(HttpStatusCode.Created, ApiKeyCreatedResponse(created.key, created.createdAt))
    }
    delete(KEY_ROUTE) {
      keys.revoke(call.callerId)
      call.respond(HttpStatusCode.NoContent)
    }
  }
}

private fun Route.dataRoutes(store: SyncStore, clock: () -> Instant) {
  rateLimit(RATE_LIMIT_SYNC_READ) {
    get("/v1/data/progress") {
      val limit = pageLimit(DEFAULT_HARDEST, MAX_HARDEST)
      call.respond(store.rowsOf(call.callerId).progress(clock(), limit))
    }
    get("/v1/data/lines") { call.respond(store.rowsOf(call.callerId).lines()) }
  }
  rateLimit(RATE_LIMIT_SYNC_WRITE) {
    post("/v1/data/lines") {
      val addition = LineAddition(call.receive<AddLinesRequest>(), clock())
      call.respond(store.amend(call.callerId, addition::plan))
    }
  }
}
