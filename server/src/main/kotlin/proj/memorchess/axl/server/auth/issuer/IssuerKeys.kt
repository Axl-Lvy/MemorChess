package proj.memorchess.axl.server.auth.issuer

import com.auth0.jwk.Jwk
import com.auth0.jwk.JwkProvider
import com.auth0.jwk.SigningKeyNotFoundException
import com.auth0.jwt.algorithms.Algorithm
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Length in bytes of a P-256 coordinate. */
private const val COORDINATE_BYTES = 32

private const val CURVE = "P-256"

private const val ALGORITHM = "ES256"

/**
 * One P-256 key the issuer publishes. [keyId] is its RFC 7638 thumbprint. A key without its private
 * part can only verify.
 */
internal class SigningKey(val publicKey: ECPublicKey, private val privateKey: ECPrivateKey?) {

  /** The base64url `x` coordinate, padded to 32 bytes. */
  internal val x: String = publicKey.w.affineX.toCoordinate()

  /** The base64url `y` coordinate, padded to 32 bytes. */
  internal val y: String = publicKey.w.affineY.toCoordinate()

  /** The `kid` this key is published under. */
  val keyId: String =
    base64Url(
      MessageDigest.getInstance("SHA-256")
        .digest("""{"crv":"$CURVE","kty":"EC","x":"$x","y":"$y"}""".toByteArray()),
    )

  /** Whether this key can sign. */
  internal val canSign: Boolean = privateKey != null

  /** The java-jwt algorithm for this key, able to sign only when [canSign]. */
  internal val algorithm: Algorithm = Algorithm.ECDSA256(publicKey, privateKey)

  /** The public JWK of this key. */
  internal fun jwkValues(): Map<String, Any> =
    mapOf(
      "kty" to "EC",
      "crv" to CURVE,
      "alg" to ALGORITHM,
      "use" to "sig",
      "kid" to keyId,
      "x" to x,
      "y" to y,
    )
}

/**
 * The keys of the issuer: [current] signs, [previous] still verifies during a rotation.
 *
 * @throws IllegalArgumentException when [current] has no private part.
 */
internal class IssuerKeys(val current: SigningKey, val previous: SigningKey?) {

  init {
    require(current.canSign) { "the current signing key needs its private part" }
  }

  /** The JWKS document: current key first, then the previous one. */
  fun jwks(): JsonObject = buildJsonObject {
    put(
      "keys",
      buildJsonArray {
        listOfNotNull(current, previous).forEach { key ->
          add(
            buildJsonObject {
              key.jwkValues().forEach { (name, value) -> put(name, value.toString()) }
            },
          )
        }
      },
    )
  }

  /** A key source for [proj.memorchess.axl.server.auth.installJwtAuth] backed by these keys. */
  fun jwkProvider(): JwkProvider = JwkProvider { keyId ->
    listOfNotNull(current, previous)
      .firstOrNull { it.keyId == keyId }
      ?.let {
        Jwk.fromValues(it.jwkValues())
      } ?: throw SigningKeyNotFoundException("no key for kid $keyId", null)
  }

  companion object {

    /**
     * Reads the current key from a PEM file holding a `PRIVATE KEY` block and its `PUBLIC KEY`
     * block, and the previous key from a PEM file holding at least its `PUBLIC KEY` block.
     *
     * @throws IllegalStateException when a block is missing or the two blocks do not match.
     */
    fun load(current: File, previous: File?): IssuerKeys {
      val currentPem = current.readText()
      val publicKey = currentPem.publicKey() ?: error("${current.path} holds no PUBLIC KEY block")
      val privateKey =
        currentPem.privateKey() ?: error("${current.path} holds no PRIVATE KEY block")
      check(publicKey.matches(privateKey)) {
        "the PUBLIC KEY block of ${current.path} does not match its PRIVATE KEY block"
      }
      val previousKey = previous?.let {
        SigningKey(
          it.readText().publicKey() ?: error("${it.path} holds no PUBLIC KEY block"),
          privateKey = null,
        )
      }
      return IssuerKeys(SigningKey(publicKey, privateKey), previousKey)
    }

    /** A fresh random key with no previous key. */
    fun generate(): IssuerKeys {
      val pair =
        KeyPairGenerator.getInstance("EC")
          .apply { initialize(ECGenParameterSpec("secp256r1")) }
          .generateKeyPair()
      return IssuerKeys(
        SigningKey(pair.public as ECPublicKey, pair.private as ECPrivateKey),
        previous = null,
      )
    }
  }
}

private fun String.pemBlock(label: String): ByteArray? {
  val begin = "-----BEGIN $label-----"
  val start = indexOf(begin).takeIf { it >= 0 } ?: return null
  val end = indexOf("-----END $label-----", start).takeIf { it >= 0 } ?: return null
  return Base64.getMimeDecoder().decode(substring(start + begin.length, end).trim())
}

private fun String.publicKey(): ECPublicKey? =
  pemBlock("PUBLIC KEY")?.let {
    KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(it)) as ECPublicKey
  }

private fun String.privateKey(): ECPrivateKey? =
  pemBlock("PRIVATE KEY")?.let {
    KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(it)) as ECPrivateKey
  }

/** Whether [privateKey] signs what this key verifies. */
private fun ECPublicKey.matches(privateKey: ECPrivateKey): Boolean {
  val probe = "memorchess-key-check".toByteArray()
  val signature =
    Signature.getInstance("SHA256withECDSA").run {
      initSign(privateKey)
      update(probe)
      sign()
    }
  return Signature.getInstance("SHA256withECDSA").run {
    initVerify(this@matches)
    update(probe)
    verify(signature)
  }
}

// BigInteger.toByteArray() is signed and minimal: it can carry a leading zero byte, or be shorter
// than 32 bytes. A JWK coordinate is unsigned and always 32 bytes.
private fun BigInteger.toCoordinate(): String {
  val bytes =
    toByteArray().let { if (it.size > COORDINATE_BYTES) it.copyOfRange(1, it.size) else it }
  return base64Url(ByteArray(COORDINATE_BYTES - bytes.size) + bytes)
}

private fun base64Url(bytes: ByteArray): String =
  Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
