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
import proj.memorchess.axl.core.dataapi.ApiKey
import proj.memorchess.axl.core.sync.ApiError
import proj.memorchess.axl.core.sync.ApiErrorCode
import proj.memorchess.axl.server.dataapi.ApiKeyStore

/** Name of the provider that accepts an API key, and nothing else, as the bearer token. */
internal const val API_KEY_AUTH: String = "api-key"

/** Installs authentication by API key under [API_KEY_AUTH]. */
internal fun Application.installApiKeyAuth(
  keys: ApiKeyStore,
  accountActive: suspend (UserId) -> Boolean,
) {
  authentication {
    provider(API_KEY_AUTH) {
      authenticate { context ->
        val owner = context.call.apiKey()?.let { keys.ownerOf(it) }?.takeIf { accountActive(it) }
        if (owner != null) {
          context.principal(API_KEY_AUTH, Caller(owner))
        } else {
          context.challenge(API_KEY_AUTH, AuthenticationFailedCause.InvalidCredentials) {
            challenge,
            call ->
            call.respond(
              HttpStatusCode.Unauthorized,
              ApiError(ApiErrorCode.UNAUTHORIZED, "a valid API key is required"),
            )
            challenge.complete()
          }
        }
      }
    }
  }
}

private fun ApplicationCall.apiKey(): ApiKey? {
  val header = request.parseAuthorizationHeader() as? HttpAuthHeader.Single ?: return null
  if (!header.authScheme.equals(AuthScheme.Bearer, ignoreCase = true)) return null
  return ApiKey.parseOrNull(header.blob)
}
