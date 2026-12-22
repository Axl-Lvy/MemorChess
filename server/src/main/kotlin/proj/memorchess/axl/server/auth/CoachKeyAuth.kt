package proj.memorchess.axl.server.auth

import io.ktor.http.HttpStatusCode
import io.ktor.http.auth.AuthScheme
import io.ktor.http.auth.HttpAuthHeader
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.AuthenticationFailedCause
import io.ktor.server.auth.authentication
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.response.respond
import proj.memorchess.axl.core.coach.CoachKey
import proj.memorchess.axl.core.sync.ApiError
import proj.memorchess.axl.core.sync.ApiErrorCode
import proj.memorchess.axl.server.coach.CoachKeyStore

/** Name of the provider that accepts a coach key, and nothing else, as the bearer token. */
internal const val COACH_AUTH: String = "coach-key"

/** Installs authentication by coach key under [COACH_AUTH]. */
internal fun Application.installCoachKeyAuth(
  keys: CoachKeyStore,
  accountActive: suspend (UserId) -> Boolean,
) {
  authentication {
    provider(COACH_AUTH) {
      authenticate { context ->
        val owner = context.call.coachKey()?.let { keys.ownerOf(it) }?.takeIf { accountActive(it) }
        if (owner != null) {
          context.principal(COACH_AUTH, Caller(owner))
        } else {
          context.challenge(COACH_AUTH, AuthenticationFailedCause.InvalidCredentials) {
            challenge,
            call ->
            call.respond(
              HttpStatusCode.Unauthorized,
              ApiError(ApiErrorCode.UNAUTHORIZED, "a valid coach key is required"),
            )
            challenge.complete()
          }
        }
      }
    }
  }
}

private fun ApplicationCall.coachKey(): CoachKey? {
  val header = request.parseAuthorizationHeader() as? HttpAuthHeader.Single ?: return null
  if (!header.authScheme.equals(AuthScheme.Bearer, ignoreCase = true)) return null
  return CoachKey.parseOrNull(header.blob)
}
