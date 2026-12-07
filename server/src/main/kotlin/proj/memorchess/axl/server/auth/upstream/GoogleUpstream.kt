package proj.memorchess.axl.server.auth.upstream

import com.auth0.jwt.JWT
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.http.Parameters
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import proj.memorchess.axl.server.auth.issuer.LoginId
import proj.memorchess.axl.server.auth.issuer.UpstreamVerifier
import proj.memorchess.axl.server.auth.users.Email
import proj.memorchess.axl.server.auth.users.UpstreamEmail
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId

private const val AUTHORIZE_URL = "https://accounts.google.com/o/oauth2/v2/auth"

private const val TOKEN_URL = "https://oauth2.googleapis.com/token"

/** Sign-in through Google, reading the user from the ID token of the code exchange. */
internal class GoogleUpstream(
  private val http: HttpClient,
  private val clientId: String,
  private val secret: ClientSecret,
) : Upstream {

  override val provider = UpstreamProvider.GOOGLE

  override fun authorizationUrl(
    state: LoginId,
    verifier: UpstreamVerifier,
    callback: String,
  ): String =
    authorizationUrl(AUTHORIZE_URL, clientId, callback, "openid email profile", state, verifier)

  override suspend fun identify(
    code: UpstreamCode,
    verifier: UpstreamVerifier,
    callback: String,
  ): UpstreamLogin? = provider.attempt {
    val idToken =
      http
        .submitForm(
          TOKEN_URL,
          Parameters.build {
            append("grant_type", "authorization_code")
            append("code", code.value)
            append("code_verifier", verifier.value)
            append("redirect_uri", callback)
            append("client_id", clientId)
            append("client_secret", secret.value)
          },
        )
        .let { decode(it, GoogleToken.serializer()) }
        .idToken ?: return@attempt null
    // No signature check: the token came straight from Google's token endpoint over TLS, in
    // exchange for the client secret (OpenID Connect Core 3.1.3.7).
    val claims = JWT.decode(idToken)
    val email = claims.getClaim("email").asString()?.let(Email::parse)
    val verified = claims.getClaim("email_verified").asBoolean() == true
    UpstreamLogin(
      UpstreamIdentity(
        provider,
        UpstreamUserId(claims.subject ?: return@attempt null),
        email?.let { if (verified) UpstreamEmail.Verified(it) else UpstreamEmail.Unverified(it) },
        claims.getClaim("name").asString(),
      ),
    )
  }
}

@Serializable private data class GoogleToken(@SerialName("id_token") val idToken: String? = null)
