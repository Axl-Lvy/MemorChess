package proj.memorchess.axl.core.data.repertoire

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import proj.memorchess.axl.core.auth.AccessToken
import proj.memorchess.axl.core.sync.ApiError
import proj.memorchess.axl.core.sync.ApiErrorCode

/**
 * HTTP client for publishing repertoires. Every failure maps to a sealed outcome.
 *
 * @param baseUrl Root URL of `/v1/repertoires`, without a trailing slash.
 */
class RepertoirePublishClient(
  private val httpClient: HttpClient,
  private val baseUrl: String = DEFAULT_BASE_URL,
) {

  /** Publishes or republishes [id] as the caller's own repertoire. */
  suspend fun publish(
    accessToken: AccessToken,
    id: String,
    title: String,
    description: String,
    side: RepertoireColor,
    moves: List<RepertoireMove>,
  ): PublishOutcome =
    try {
      val response: HttpResponse =
        httpClient.post(baseUrl) {
          bearerAuth(accessToken.value)
          contentType(ContentType.Application.Json)
          setBody(PublishRepertoireRequest(id, title, description, side, moves))
        }
      when {
        response.status == HttpStatusCode.Created -> PublishOutcome.Published(response.body())
        response.status == HttpStatusCode.Unauthorized -> PublishOutcome.Unauthorized
        response.status == HttpStatusCode.TooManyRequests -> PublishOutcome.RateLimited
        response.status == HttpStatusCode.PayloadTooLarge ->
          PublishOutcome.PayloadTooLarge(response.errorMessage())
        response.status == HttpStatusCode.BadRequest ->
          PublishOutcome.InvalidPayload(response.errorMessage())
        response.status == HttpStatusCode.Forbidden && response.namesCode(ApiErrorCode.REMOVED) ->
          PublishOutcome.RemovedOnServer
        response.status == HttpStatusCode.Forbidden &&
          response.namesCode(ApiErrorCode.QUOTA_EXCEEDED) ->
          PublishOutcome.QuotaExceeded(response.errorMessage())
        response.status == HttpStatusCode.Forbidden -> PublishOutcome.Forbidden
        else -> {
          LOGGER.w { "Publish of $id failed with ${response.status}" }
          PublishOutcome.Failed(response.errorMessage())
        }
      }
    } catch (e: Exception) {
      LOGGER.w(e) { "Publish of $id threw" }
      PublishOutcome.Failed(e.message ?: "Publish failed")
    }

  /** Removes [id], the caller's own repertoire. */
  suspend fun remove(accessToken: AccessToken, id: String): RemoveOutcome =
    try {
      val response: HttpResponse =
        httpClient.delete("$baseUrl/$id") { bearerAuth(accessToken.value) }
      when {
        response.status == HttpStatusCode.NoContent -> RemoveOutcome.Removed
        response.status == HttpStatusCode.NotFound -> RemoveOutcome.NotFound
        response.status == HttpStatusCode.Unauthorized -> RemoveOutcome.Unauthorized
        response.status == HttpStatusCode.TooManyRequests -> RemoveOutcome.RateLimited
        response.status == HttpStatusCode.Forbidden -> RemoveOutcome.Forbidden
        else -> {
          LOGGER.w { "Remove of $id failed with ${response.status}" }
          RemoveOutcome.Failed(response.errorMessage())
        }
      }
    } catch (e: Exception) {
      LOGGER.w(e) { "Remove of $id threw" }
      RemoveOutcome.Failed(e.message ?: "Remove failed")
    }

  companion object {
    /** Unresolvable placeholder, so a missing URL override fails as an error. */
    const val DEFAULT_BASE_URL = "https://chess.invalid/v1/repertoires"
  }
}

/** Whether the body names [code]. An undecodable body does not. */
private suspend fun HttpResponse.namesCode(code: String): Boolean =
  runCatching { body<ApiError>() }.getOrNull()?.code == code

/** The error message of the response, or a generic fallback. */
private suspend fun HttpResponse.errorMessage(): String =
  runCatching { body<ApiError>() }.getOrNull()?.message ?: "HTTP ${status.value}"

/** Outcome of [RepertoirePublishClient.publish]. */
sealed class PublishOutcome {
  data class Published(val descriptor: RepertoireDescriptor) : PublishOutcome()

  data class InvalidPayload(val reason: String) : PublishOutcome()

  data class PayloadTooLarge(val reason: String) : PublishOutcome()

  /** This id belongs to a different author. */
  data object Forbidden : PublishOutcome()

  /** This id was permanently removed and can never be republished. */
  data object RemovedOnServer : PublishOutcome()

  data class QuotaExceeded(val reason: String) : PublishOutcome()

  data object Unauthorized : PublishOutcome()

  data object RateLimited : PublishOutcome()

  data class Failed(val reason: String) : PublishOutcome()
}

/** Outcome of [RepertoirePublishClient.remove]. */
sealed class RemoveOutcome {
  data object Removed : RemoveOutcome()

  data object NotFound : RemoveOutcome()

  data object Forbidden : RemoveOutcome()

  data object Unauthorized : RemoveOutcome()

  data object RateLimited : RemoveOutcome()

  data class Failed(val reason: String) : RemoveOutcome()
}

private val LOGGER = Logger.withTag("RepertoirePublishClient")
