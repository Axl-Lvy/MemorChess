package proj.memorchess.axl.server

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile
import kotlin.test.Test
import proj.memorchess.axl.server.auth.upstream.ClientSecret
import proj.memorchess.axl.server.auth.upstream.UpstreamCredentials

class TestServerConfig {

  private val signingKeyFile = createTempFile(prefix = "signing-key", suffix = ".pem").toFile()

  private val complete =
    mapOf(
      "SYNC_DB_URL" to "jdbc:postgresql://db:5432/memorchess",
      "SYNC_DB_USER" to "chess",
      "SYNC_DB_PASSWORD" to "secret",
      "SYNC_JWT_ISSUER" to "https://issuer.example/",
      "SYNC_JWT_AUDIENCE" to "memorchess",
      "SYNC_SIGNING_KEY_FILE" to signingKeyFile.absolutePath,
      "SYNC_GOOGLE_CLIENT_ID" to "google-client",
      "SYNC_GOOGLE_CLIENT_SECRET" to "google-secret",
      "SYNC_GITHUB_CLIENT_ID" to "github-client",
      "SYNC_GITHUB_CLIENT_SECRET" to "github-secret",
    )

  private fun config(overrides: Map<String, String?> = emptyMap()) =
    serverConfigFromEnv((complete + overrides)::get)

  @Test
  fun `reads every value from the environment`() {
    val result = config()

    result.jdbcUrl shouldBe "jdbc:postgresql://db:5432/memorchess"
    result.dbUser shouldBe "chess"
    result.dbPassword shouldBe "secret"
    result.jwtIssuer shouldBe "https://issuer.example/"
    result.jwtAudience shouldBe "memorchess"
    result.signingKeyFile shouldBe signingKeyFile
    result.previousSigningKeyFile shouldBe null
    result.upstreams shouldBe
      UpstreamCredentials(
        googleClientId = "google-client",
        googleSecret = ClientSecret("google-secret"),
        githubClientId = "github-client",
        githubSecret = ClientSecret("github-secret"),
      )
  }

  @Test
  fun `the upstream secrets never appear in the config's toString`() {
    val text = config().toString()

    text shouldNotContain "google-secret"
    text shouldNotContain "github-secret"
  }

  @Test
  fun `defaults the port when it is absent`() {
    config(mapOf("SYNC_PORT" to null)).port shouldBe 8080
  }

  @Test
  fun `reads the port when it is present`() {
    config(mapOf("SYNC_PORT" to "9443")).port shouldBe 9443
  }

  @Test
  fun `refuses a port that is not a number`() {
    val failure = shouldThrow<IllegalStateException> { config(mapOf("SYNC_PORT" to "http")) }

    failure.message!! shouldContain "SYNC_PORT"
  }

  @Test
  fun `refuses a port outside the legal range`() {
    shouldThrow<IllegalStateException> { config(mapOf("SYNC_PORT" to "0")) }
    shouldThrow<IllegalStateException> { config(mapOf("SYNC_PORT" to "65536")) }
  }

  @Test
  fun `names the variable that is missing`() {
    for (variable in complete.keys) {
      val failure = shouldThrow<IllegalStateException> { config(mapOf(variable to null)) }

      failure.message!! shouldContain variable
    }
  }

  @Test
  fun `treats a blank variable as missing`() {
    val failure = shouldThrow<IllegalStateException> { config(mapOf("SYNC_DB_USER" to "   ")) }

    failure.message!! shouldContain "SYNC_DB_USER"
  }

  @Test
  fun `refuses a signing key file that does not exist`() {
    val failure =
      shouldThrow<IllegalStateException> {
        config(mapOf("SYNC_SIGNING_KEY_FILE" to "/does/not/exist.pem"))
      }

    failure.message!! shouldContain "SYNC_SIGNING_KEY_FILE"
  }

  @Test
  fun `reads the previous signing key file when it is present`() {
    val previous = createTempFile(prefix = "previous-key", suffix = ".pem").toFile()

    val result = config(mapOf("SYNC_SIGNING_KEY_PREVIOUS_FILE" to previous.absolutePath))

    result.previousSigningKeyFile shouldBe previous
  }

  @Test
  fun `refuses a previous signing key file that does not exist`() {
    val failure =
      shouldThrow<IllegalStateException> {
        config(mapOf("SYNC_SIGNING_KEY_PREVIOUS_FILE" to "/does/not/exist.pem"))
      }

    failure.message!! shouldContain "SYNC_SIGNING_KEY_PREVIOUS_FILE"
  }

  @Test
  fun `static dir is null when SYNC_STATIC_DIR is absent`() {
    config().staticDir shouldBe null
  }

  @Test
  fun `static dir is read when it points at an existing directory`() {
    val tempDir = createTempDirectory(prefix = "server-config-test").toFile()

    val result = config(mapOf("SYNC_STATIC_DIR" to tempDir.absolutePath))

    result.staticDir shouldBe tempDir
  }

  @Test
  fun `refuses a static dir that does not exist`() {
    val failure =
      shouldThrow<IllegalStateException> { config(mapOf("SYNC_STATIC_DIR" to "/does/not/exist")) }

    failure.message!! shouldContain "SYNC_STATIC_DIR"
  }
}
