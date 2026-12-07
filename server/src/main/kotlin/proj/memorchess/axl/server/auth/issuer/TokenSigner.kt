package proj.memorchess.axl.server.auth.issuer

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTCreator
import java.util.Date
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import proj.memorchess.axl.server.auth.UserId

/** How long an access token, and the ID token issued with it, stays valid. */
internal val ACCESS_TOKEN_LIFETIME: Duration = 1.hours

/** Signs the access and ID tokens of the issuer with the current key of [keys]. */
internal class TokenSigner(
  private val keys: IssuerKeys,
  private val issuer: String,
  private val audience: String,
  private val clock: () -> Instant,
) {

  /** An access token for the sync API, naming [clientId] as the authorized party. */
  fun accessToken(userId: UserId, clientId: ClientId): SignedAccessToken =
    SignedAccessToken(
      base(userId).withAudience(audience).withClaim("azp", clientId.value).sign(),
    )

  /** An ID token for [clientId], carrying [name] when the user has one. */
  fun idToken(userId: UserId, clientId: ClientId, name: String?): SignedIdToken =
    SignedIdToken(
      base(userId)
        .withAudience(clientId.value)
        .apply { if (name != null) withClaim("name", name) }
        .sign(),
    )

  private fun base(userId: UserId): JWTCreator.Builder {
    val issuedAt = clock().epochSeconds
    return JWT.create()
      .withKeyId(keys.current.keyId)
      .withIssuer(issuer)
      .withSubject(userId.value)
      .withIssuedAt(Date(issuedAt * 1000))
      .withExpiresAt(Date((issuedAt + ACCESS_TOKEN_LIFETIME.inWholeSeconds) * 1000))
  }

  private fun JWTCreator.Builder.sign(): String = sign(keys.current.algorithm)
}
