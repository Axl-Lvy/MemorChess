package proj.memorchess.axl.server.auth.upstream

import io.ktor.client.HttpClient
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import proj.memorchess.axl.server.auth.issuer.LoginId
import proj.memorchess.axl.server.auth.issuer.Pkce
import proj.memorchess.axl.server.auth.issuer.UpstreamVerifier
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider

/** The secret of a confidential client registered at an upstream. */
@JvmInline
internal value class ClientSecret(val value: String) {
  override fun toString(): String = "ClientSecret(redacted)"
}

/** The authorization code an upstream sent back to the callback. */
@JvmInline
internal value class UpstreamCode(val value: String) {
  override fun toString(): String = "UpstreamCode(redacted)"
}

/** The registrations of the issuer at the upstreams that need one. */
internal data class UpstreamCredentials(
  val googleClientId: String,
  val googleSecret: ClientSecret,
  val githubClientId: String,
  val githubSecret: ClientSecret,
)

/**
 * An upstream access token that the issuer hands to the app once, so the app can call that upstream
 * itself. [toString] is redacted.
 */
@JvmInline
internal value class SharedUpstreamToken(val value: String) {
  override fun toString(): String = "SharedUpstreamToken(redacted)"
}

/** Who signed in at an upstream, and the token it shares with the app, if any. */
internal data class UpstreamLogin(
  val identity: UpstreamIdentity,
  val sharedToken: SharedUpstreamToken? = null,
)

/** An identity provider the issuer sends users to, with PKCE on its own leg. */
internal interface Upstream {

  /** Which provider this is. */
  val provider: UpstreamProvider

  /** Where to send the user, with [state] and the S256 challenge of [verifier]. */
  fun authorizationUrl(state: LoginId, verifier: UpstreamVerifier, callback: String): String

  /** Who signed in, from the [code] sent to [callback], or `null` on any upstream failure. */
  suspend fun identify(
    code: UpstreamCode,
    verifier: UpstreamVerifier,
    callback: String,
  ): UpstreamLogin?
}

/** The three upstreams of a production server. */
internal fun productionUpstreams(
  credentials: UpstreamCredentials,
  http: HttpClient,
): Map<UpstreamProvider, Upstream> =
  listOf(
      LichessUpstream(http),
      GoogleUpstream(http, credentials.googleClientId, credentials.googleSecret),
      GithubUpstream(http, credentials.githubClientId, credentials.githubSecret),
    )
    .associateBy { it.provider }

/** Lenient JSON for upstream answers, which carry many fields the issuer ignores. */
internal val UPSTREAM_JSON = Json { ignoreUnknownKeys = true }

private val logger = LoggerFactory.getLogger("proj.memorchess.axl.server.auth.upstream")

/** An upstream answer that is not a success, carrying only its status for the log. */
internal class UpstreamFailure(val status: Int) : Exception("upstream answered $status")

/**
 * Runs [block], turning any failure into `null` with one log line naming the provider and the
 * status or exception type, never a code, token or email.
 */
internal suspend fun <T> UpstreamProvider.attempt(block: suspend () -> T?): T? =
  try {
    block()
  } catch (e: CancellationException) {
    throw e
  } catch (e: UpstreamFailure) {
    logger.warn("{} sign-in failed: HTTP {}", wireName, e.status)
    null
  } catch (e: Exception) {
    logger.warn("{} sign-in failed: {}", wireName, e.javaClass.simpleName)
    null
  }

/** The body of [response] decoded with [deserializer], or [UpstreamFailure] when it failed. */
internal suspend fun <T> decode(
  response: HttpResponse,
  deserializer: DeserializationStrategy<T>,
): T {
  if (!response.status.isSuccess()) throw UpstreamFailure(response.status.value)
  return UPSTREAM_JSON.decodeFromString(deserializer, response.bodyAsText())
}

/** [base] with the authorization request parameters every upstream shares, plus [extra]. */
internal fun authorizationUrl(
  base: String,
  clientId: String,
  callback: String,
  scope: String,
  state: LoginId,
  verifier: UpstreamVerifier,
  vararg extra: Pair<String, String>,
): String =
  URLBuilder(base)
    .apply {
      parameters.append("response_type", "code")
      parameters.append("client_id", clientId)
      parameters.append("redirect_uri", callback)
      parameters.append("scope", scope)
      parameters.append("state", state.value)
      parameters.append("code_challenge_method", "S256")
      parameters.append("code_challenge", Pkce.challengeOf(verifier))
      extra.forEach { (name, value) -> parameters.append(name, value) }
    }
    .buildString()
