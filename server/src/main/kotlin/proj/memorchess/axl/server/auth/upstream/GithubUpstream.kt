package proj.memorchess.axl.server.auth.upstream

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import proj.memorchess.axl.server.auth.issuer.LoginId
import proj.memorchess.axl.server.auth.issuer.UpstreamVerifier
import proj.memorchess.axl.server.auth.users.Email
import proj.memorchess.axl.server.auth.users.UpstreamEmail
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId

private const val AUTHORIZE_URL = "https://github.com/login/oauth/authorize"

private const val TOKEN_URL = "https://github.com/login/oauth/access_token"

private const val USER_URL = "https://api.github.com/user"

private const val EMAILS_URL = "https://api.github.com/user/emails"

/** Sign-in through a GitHub OAuth app. */
internal class GithubUpstream(
  private val http: HttpClient,
  private val clientId: String,
  private val secret: ClientSecret,
) : Upstream {

  override val provider = UpstreamProvider.GITHUB

  override fun authorizationUrl(
    state: LoginId,
    verifier: UpstreamVerifier,
    callback: String,
  ): String =
    authorizationUrl(AUTHORIZE_URL, clientId, callback, "read:user user:email", state, verifier)

  override suspend fun identify(
    code: UpstreamCode,
    verifier: UpstreamVerifier,
    callback: String,
  ): UpstreamLogin? = provider.attempt {
    // GitHub answers a bad code with status 200 and an error body, hence the nullable token.
    val token =
      http
        .submitForm(
          TOKEN_URL,
          Parameters.build {
            append("code", code.value)
            append("code_verifier", verifier.value)
            append("redirect_uri", callback)
            append("client_id", clientId)
            append("client_secret", secret.value)
          },
        ) {
          header(HttpHeaders.Accept, "application/json")
        }
        .let { decode(it, GithubToken.serializer()) }
        .accessToken ?: return@attempt null
    val user = http.get(USER_URL) { api(token) }.let { decode(it, GithubUser.serializer()) }
    val emails =
      http
        .get(EMAILS_URL) { api(token) }
        .let { decode(it, ListSerializer(GithubEmail.serializer())) }
    UpstreamLogin(
      UpstreamIdentity(provider, UpstreamUserId(user.id.toString()), emails.best(), user.login),
    )
  }

  private fun HttpRequestBuilder.api(token: String) {
    bearerAuth(token)
    header(HttpHeaders.Accept, "application/vnd.github+json")
    header(HttpHeaders.UserAgent, "MemorChess")
  }
}

/** The primary verified email, else the first verified one, else `null`. */
private fun List<GithubEmail>.best(): UpstreamEmail? = filter {
  it.verified
}
  .sortedByDescending { it.primary }
  .firstNotNullOfOrNull { Email.parse(it.email) }
  ?.let(UpstreamEmail::Verified)

@Serializable
private data class GithubToken(@SerialName("access_token") val accessToken: String? = null)

@Serializable private data class GithubUser(val id: Long, val login: String? = null)

@Serializable
private data class GithubEmail(
  val email: String,
  val primary: Boolean = false,
  val verified: Boolean = false,
)
