package proj.memorchess.axl.server.auth.issuer

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class TestIssuerKeys {

  @Test
  fun `load reads a PEM with private and public blocks`() {
    val pair = newPair()
    val file = pemFile(privateBlock(pair) + publicBlock(pair))

    val keys = IssuerKeys.load(file, previous = null)

    keys.current.publicKey shouldBe pair.public
    keys.previous shouldBe null
  }

  @Test
  fun `load reads a previous file holding only a public block`() {
    val current = newPair()
    val previous = newPair()

    val keys =
      IssuerKeys.load(
        pemFile(privateBlock(current) + publicBlock(current)),
        pemFile(publicBlock(previous)),
      )

    keys.previous!!.publicKey shouldBe previous.public
  }

  @Test
  fun `load fails when the public block does not match the private key`() {
    val file = pemFile(privateBlock(newPair()) + publicBlock(newPair()))

    shouldThrow<IllegalStateException> { IssuerKeys.load(file, previous = null) }
  }

  @Test
  fun `load fails when the private block is missing`() {
    val file = pemFile(publicBlock(newPair()))

    shouldThrow<IllegalStateException> { IssuerKeys.load(file, previous = null) }
  }

  @Test
  fun `jwks lists current then previous with distinct kids`() {
    val current = IssuerKeys.generate().current
    val previous = IssuerKeys.generate().current
    val keys = IssuerKeys(current, previous)

    val published = keys.jwks()["keys"]!!.jsonArray.map { it.jsonObject }

    published shouldHaveSize 2
    published[0]["kid"]!!.jsonPrimitive.content shouldBe current.keyId
    published[1]["kid"]!!.jsonPrimitive.content shouldBe previous.keyId
    current.keyId shouldNotBe previous.keyId
    published[0]["kty"]!!.jsonPrimitive.content shouldBe "EC"
    published[0]["crv"]!!.jsonPrimitive.content shouldBe "P-256"
    published[0]["alg"]!!.jsonPrimitive.content shouldBe "ES256"
    published[0]["use"]!!.jsonPrimitive.content shouldBe "sig"
  }

  @Test
  fun `jwks never publishes the private part`() {
    val published = IssuerKeys.generate().jwks()["keys"]!!.jsonArray[0].jsonObject

    published["d"] shouldBe null
  }

  @Test
  fun `kid is the RFC 7638 thumbprint`() {
    val key = IssuerKeys.generate().current
    val jwk = IssuerKeys(key, null).jwks()["keys"]!!.jsonArray[0].jsonObject
    val x = jwk["x"]!!.jsonPrimitive.content
    val y = jwk["y"]!!.jsonPrimitive.content
    val canonical = """{"crv":"P-256","kty":"EC","x":"$x","y":"$y"}"""

    val expected =
      Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()))

    key.keyId shouldBe expected
  }

  @Test
  fun `coordinates are 32 bytes even when the high byte is zero`() {
    repeat(64) {
      val jwk = IssuerKeys.generate().jwks()["keys"]!!.jsonArray[0].jsonObject

      Base64.getUrlDecoder().decode(jwk["x"]!!.jsonPrimitive.content).size shouldBe 32
      Base64.getUrlDecoder().decode(jwk["y"]!!.jsonPrimitive.content).size shouldBe 32
    }
  }

  private fun newPair(): KeyPair =
    KeyPairGenerator.getInstance("EC")
      .apply { initialize(ECGenParameterSpec("secp256r1")) }
      .generateKeyPair()

  private fun privateBlock(pair: KeyPair): String = pem("PRIVATE KEY", pair.private.encoded)

  private fun publicBlock(pair: KeyPair): String = pem("PUBLIC KEY", pair.public.encoded)

  private fun pem(label: String, der: ByteArray): String =
    "-----BEGIN $label-----\n" +
      Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) +
      "\n-----END $label-----\n"

  private fun pemFile(content: String): File =
    createTempFile(prefix = "issuer-key", suffix = ".pem").toFile().apply { writeText(content) }
}
