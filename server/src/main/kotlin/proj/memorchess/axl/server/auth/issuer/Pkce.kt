package proj.memorchess.axl.server.auth.issuer

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Bytes of entropy in every secret the issuer generates. */
private const val SECRET_BYTES = 32

private val random = SecureRandom()

/** 32 random bytes, base64url without padding: 43 characters. */
internal fun newSecret(): String =
  ByteArray(SECRET_BYTES).also(random::nextBytes).let {
    Base64.getUrlEncoder().withoutPadding().encodeToString(it)
  }

/** The SHA-256 of [value], the form every secret is stored in. */
internal fun sha256(value: String): ByteArray =
  MessageDigest.getInstance("SHA-256").digest(value.toByteArray())

/** PKCE with the S256 method only (RFC 7636). */
internal object Pkce {

  /** Whether [verifier] is the one [challenge] was derived from. Compares in constant time. */
  fun matches(verifier: CodeVerifier, challenge: CodeChallenge): Boolean =
    MessageDigest.isEqual(s256(verifier.value).toByteArray(), challenge.value.toByteArray())

  /** A fresh verifier for a leg to an upstream. */
  fun newVerifier(): UpstreamVerifier = UpstreamVerifier(newSecret())

  /** The S256 challenge of [verifier]. */
  fun challengeOf(verifier: UpstreamVerifier): String = s256(verifier.value)

  private fun s256(verifier: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(verifier))
}
