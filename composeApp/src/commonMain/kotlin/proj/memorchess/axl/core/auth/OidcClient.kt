package proj.memorchess.axl.core.auth

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** OAuth 2.0 with PKCE and OpenID Connect against [issuer]: code exchange and refresh. */
class OidcClient(private val httpClient: HttpClient, private val issuer: String = SYNC_ISSUER) {

  /** Builds the authorization URL the user must visit to grant access. */
  fun buildAuthorizationUrl(
    clientId: String,
    redirectUri: String,
    codeChallenge: String,
    state: String,
    linkTicket: LinkTicket? = null,
  ): String =
    "$issuer/oauth/authorize?response_type=code" +
      "&client_id=${clientId.encode()}" +
      "&redirect_uri=${redirectUri.encode()}" +
      "&code_challenge_method=S256" +
      "&code_challenge=${codeChallenge.encode()}" +
      "&scope=${"openid offline_access profile".encode()}" +
      "&state=${state.encode()}" +
      linkTicket?.let { "&link_ticket=${it.value.encode()}" }.orEmpty()

  /** Exchanges the authorization [code] for a token set, proving possession with [codeVerifier]. */
  suspend fun exchangeCode(
    clientId: String,
    redirectUri: String,
    code: String,
    codeVerifier: String,
  ): OidcTokenExchangeResult =
    tokenRequest(
      Parameters.build {
        append("grant_type", "authorization_code")
        append("code", code)
        append("redirect_uri", redirectUri)
        append("client_id", clientId)
        append("code_verifier", codeVerifier)
      },
    )

  /** Exchanges [refreshToken] for a new token set. The returned refresh token replaces it. */
  suspend fun refresh(clientId: String, refreshToken: RefreshToken): OidcTokenExchangeResult =
    tokenRequest(
      Parameters.build {
        append("grant_type", "refresh_token")
        append("refresh_token", refreshToken.value)
        append("client_id", clientId)
      },
    )

  private suspend fun tokenRequest(parameters: Parameters): OidcTokenExchangeResult {
    return try {
      val response: HttpResponse =
        httpClient.submitForm(url = "$issuer/oauth/token", formParameters = parameters)
      when {
        response.status.isSuccess() -> {
          val payload: OidcTokenResponse = response.body()
          OidcTokenExchangeResult.Ok(
            accessToken = AccessToken(payload.accessToken),
            refreshToken = payload.refreshToken?.let(::RefreshToken),
            expiresInSeconds = payload.expiresIn,
            account = payload.idToken?.let(::decodeIdToken),
            lichessToken =
              payload.upstreamAccessToken
                ?.takeIf { payload.upstreamProvider == LICHESS_UPSTREAM }
                ?.let(::LichessToken),
          )
        }
        response.status == HttpStatusCode.BadRequest -> {
          LOGGER.w { "Token request rejected with ${response.status}" }
          OidcTokenExchangeResult.Rejected
        }
        else -> {
          LOGGER.w { "Token request failed with ${response.status}" }
          OidcTokenExchangeResult.Error("HTTP ${response.status.value}")
        }
      }
    } catch (e: Exception) {
      LOGGER.w(e) { "Token request threw" }
      OidcTokenExchangeResult.Error(e.message ?: "Token request failed")
    }
  }

  private fun String.encode(): String = encodeURLComponent(this)
}

/** Outcome of [OidcClient.exchangeCode] and [OidcClient.refresh]. */
sealed class OidcTokenExchangeResult {
  /**
   * Exchange succeeded. [refreshToken] is `null` only if the request did not ask for one.
   * [lichessToken] is set only by a code exchange after a Lichess sign-in, for the opening
   * explorer.
   */
  data class Ok(
    val accessToken: AccessToken,
    val refreshToken: RefreshToken?,
    val expiresInSeconds: Long,
    val account: Account?,
    val lichessToken: LichessToken? = null,
  ) : OidcTokenExchangeResult() {

    /** Signs the opening explorer in with [lichessToken], when the issuer shared one. */
    fun shareLichessSignIn(explorerTokenStore: OAuthTokenStore) {
      lichessToken?.let { explorerTokenStore.save(it, username = account?.name) }
    }
  }

  /** The issuer rejected the request itself (HTTP 400, e.g. an invalid or expired grant). */
  data object Rejected : OidcTokenExchangeResult()

  /** Any other failure: a non-400 HTTP status, or a network/parse exception. */
  data class Error(val message: String) : OidcTokenExchangeResult()
}

@Serializable
private data class OidcTokenResponse(
  @SerialName("access_token") val accessToken: String,
  @SerialName("refresh_token") val refreshToken: String? = null,
  @SerialName("expires_in") val expiresIn: Long,
  @SerialName("id_token") val idToken: String? = null,
  @SerialName("upstream_access_token") val upstreamAccessToken: String? = null,
  @SerialName("upstream_provider") val upstreamProvider: String? = null,
)

/** The issuer's name for Lichess in `upstream_provider`. */
private const val LICHESS_UPSTREAM = "lichess"

@Serializable private data class IdTokenPayload(val sub: String, val name: String? = null)

/**
 * Decodes the `sub` and `name` claims of an id token for display. The signature is not checked: the
 * token came straight from the issuer's token endpoint over TLS.
 */
@OptIn(ExperimentalEncodingApi::class)
internal fun decodeIdToken(idToken: String): Account? {
  val segments = idToken.split(".")
  if (segments.size != 3) return null
  return try {
    val json =
      Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).decode(segments[1]).decodeToString()
    val payload = ID_TOKEN_JSON.decodeFromString<IdTokenPayload>(json)
    Account(sub = payload.sub, name = payload.name)
  } catch (e: Exception) {
    LOGGER.w(e) { "Could not decode id token" }
    null
  }
}

private val LOGGER = Logger.withTag("OidcClient")

private val ID_TOKEN_JSON = Json { ignoreUnknownKeys = true }
