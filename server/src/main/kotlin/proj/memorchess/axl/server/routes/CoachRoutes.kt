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
import proj.memorchess.axl.core.coach.CoachAddLinesRequest
import proj.memorchess.axl.core.coach.CoachKeyCreatedResponse
import proj.memorchess.axl.core.coach.CoachKeyStatusResponse
import proj.memorchess.axl.server.RATE_LIMIT_SYNC_READ
import proj.memorchess.axl.server.RATE_LIMIT_SYNC_WRITE
import proj.memorchess.axl.server.RateLimitTiers
import proj.memorchess.axl.server.auth.COACH_AUTH
import proj.memorchess.axl.server.auth.SYNC_AUTH
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.callerId
import proj.memorchess.axl.server.auth.installCoachKeyAuth
import proj.memorchess.axl.server.coach.CoachKeyStore
import proj.memorchess.axl.server.coach.LineAddition
import proj.memorchess.axl.server.coach.lines
import proj.memorchess.axl.server.coach.progress
import proj.memorchess.axl.server.installRateLimiting
import proj.memorchess.axl.server.sync.SyncStore

/** How many weak cards a progress report holds when the caller states no `limit`. */
private const val DEFAULT_WEAKEST: Int = 20

/** Most weak cards a progress report holds. */
internal const val MAX_WEAKEST: Int = 100

/**
 * Mounts the coach API: an external coach reads training and adds lines with a personal key, which
 * the signed-in user creates and revokes. The key opens no other route.
 *
 * Needs the plugins of the sync module already installed.
 *
 * @param accountActive Whether a key's account may still be used. `false` answers 401.
 */
internal fun Application.coachModule(
  store: SyncStore,
  keys: CoachKeyStore,
  clock: () -> Instant,
  rateLimits: RateLimitTiers,
  accountActive: suspend (UserId) -> Boolean = { true },
) {
  installRateLimiting(rateLimits)
  installCoachKeyAuth(keys, accountActive)
  routing {
    authenticate(SYNC_AUTH) { keyRoutes(keys) }
    authenticate(COACH_AUTH) { coachRoutes(store, clock) }
  }
}

private fun Route.keyRoutes(keys: CoachKeyStore) {
  rateLimit(RATE_LIMIT_SYNC_READ) {
    get("/v1/me/coach-key") {
      call.respond(CoachKeyStatusResponse(keys.createdAt(call.callerId)))
    }
  }
  rateLimit(RATE_LIMIT_SYNC_WRITE) {
    post("/v1/me/coach-key") {
      val created = keys.create(call.callerId)
      call.response.header(HttpHeaders.CacheControl, "no-store")
      call.respond(HttpStatusCode.Created, CoachKeyCreatedResponse(created.key, created.createdAt))
    }
    delete("/v1/me/coach-key") {
      keys.revoke(call.callerId)
      call.respond(HttpStatusCode.NoContent)
    }
  }
}

private fun Route.coachRoutes(store: SyncStore, clock: () -> Instant) {
  rateLimit(RATE_LIMIT_SYNC_READ) {
    get("/v1/coach/progress") {
      val limit = pageLimit(DEFAULT_WEAKEST, MAX_WEAKEST)
      call.respond(store.rowsOf(call.callerId).progress(clock(), limit))
    }
    get("/v1/coach/lines") { call.respond(store.rowsOf(call.callerId).lines()) }
  }
  rateLimit(RATE_LIMIT_SYNC_WRITE) {
    post("/v1/coach/lines") {
      val addition = LineAddition(call.receive<CoachAddLinesRequest>(), clock())
      call.respond(store.amend(call.callerId, addition::plan))
    }
  }
}
