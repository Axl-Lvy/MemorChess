package proj.memorchess.axl.server.auth.issuer

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.test.Test

class TestPkce {

  @Test
  fun `RFC 7636 appendix B vector matches`() {
    val verifier = CodeVerifier("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")

    Pkce.matches(verifier, CodeChallenge("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")) shouldBe
      true
  }

  @Test
  fun `wrong verifier does not match`() {
    val verifier = CodeVerifier("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXl")

    Pkce.matches(verifier, CodeChallenge("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")) shouldBe
      false
  }

  @Test
  fun `an upstream verifier and its challenge use the same S256 rule`() {
    val verifier = Pkce.newVerifier()

    Pkce.matches(CodeVerifier(verifier.value), CodeChallenge(Pkce.challengeOf(verifier))) shouldBe
      true
  }

  @Test
  fun `new verifiers are 43 characters and differ`() {
    val first = Pkce.newVerifier()
    val second = Pkce.newVerifier()

    first.value.length shouldBe 43
    first shouldNotBe second
  }

  @Test
  fun `verifiers never appear in toString`() {
    Pkce.newVerifier().toString() shouldBe "UpstreamVerifier(redacted)"
    CodeVerifier("abc").toString() shouldBe "CodeVerifier(redacted)"
  }
}
