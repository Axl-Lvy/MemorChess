package proj.memorchess.axl.server.auth.upstream

import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import proj.memorchess.axl.server.auth.issuer.LoginId
import proj.memorchess.axl.server.auth.issuer.UpstreamVerifier
import proj.memorchess.axl.server.auth.users.Email
import proj.memorchess.axl.server.auth.users.UpstreamEmail
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId

private const val AUTHORIZE_URL = "https://lichess.org/oauth"

private const val TOKEN_URL = "https://lichess.org/api/token"

private const val ACCOUNT_URL = "https://lichess.org/api/account"

private const val EMAIL_URL = "https://lichess.org/api/account/email"

/** Lichess accepts any client id with PKCE, so this name needs no registration. */
private const val CLIENT_ID = "memorchess"

/**
 * Sign-in through Lichess. Lichess makes accounts confirm their email, so the owner chose to treat
 * the email it returns as verified. The access token is shared with the app, which uses it for the
 * opening explorer.
 */
internal class LichessUpstream(private val http: HttpClient) : Upstream {

  override val provider = UpstreamProvider.LICHESS

  override fun authorizationUrl(
    state: LoginId,
    verifier: UpstreamVerifier,
    callback: String,
  ): String = authorizationUrl(AUTHORIZE_URL, CLIENT_ID, callback, "email:read", state, verifier)

  override suspend fun identify(
    code: UpstreamCode,
    verifier: UpstreamVerifier,
    callback: String,
  ): UpstreamLogin? = provider.attempt {
    val token =
      http
        .submitForm(
          TOKEN_URL,
          Parameters.build {
            append("grant_type", "authorization_code")
            append("code", code.value)
            append("code_verifier", verifier.value)
            append("redirect_uri", callback)
            append("client_id", CLIENT_ID)
          },
        )
        .let { decode(it, LichessToken.serializer()) }
        .accessToken
    val account =
      http.get(ACCOUNT_URL) { bearerAuth(token) }.let { decode(it, LichessAccount.serializer()) }
    UpstreamLogin(
      UpstreamIdentity(
        provider,
        UpstreamUserId(account.id),
        email(token)?.let(UpstreamEmail::Verified),
        account.username,
      ),
      SharedUpstreamToken(token),
    )
  }

  // A missing scope or an account without email is not a failure: the login just cannot link.
  private suspend fun email(token: String): Email? {
    val response = http.get(EMAIL_URL) { bearerAuth(token) }
    if (!response.status.isSuccess()) return null
    return decode(response, LichessEmail.serializer()).email?.let(Email::parse)
  }
}

@Serializable private data class LichessToken(@SerialName("access_token") val accessToken: String)

@Serializable private data class LichessAccount(val id: String, val username: String? = null)

@Serializable private data class LichessEmail(val email: String? = null)
