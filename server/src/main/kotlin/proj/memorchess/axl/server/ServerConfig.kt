package proj.memorchess.axl.server

import java.io.File
import proj.memorchess.axl.server.auth.upstream.ClientSecret
import proj.memorchess.axl.server.auth.upstream.UpstreamCredentials

/** Port used when `SYNC_PORT` is absent. */
private const val DEFAULT_PORT = 8080

/**
 * Everything the server needs from its environment, already validated.
 *
 * @property port TCP port to bind.
 * @property jdbcUrl Postgres JDBC URL.
 * @property dbUser Postgres role.
 * @property dbPassword Password for [dbUser].
 * @property jwtIssuer Expected `iss` claim, compared exactly.
 * @property jwtAudience Expected `aud` claim, compared exactly.
 * @property signingKeyFile PEM file holding the current signing key, private and public blocks.
 * @property previousSigningKeyFile PEM file holding the previous public key, still published during
 *   a rotation, or `null`.
 * @property upstreams The registrations of the issuer at Google and GitHub.
 * @property staticDir Directory holding the compiled wasmJs frontend bundle, or `null` to not serve
 *   it.
 */
internal data class ServerConfig(
  val port: Int,
  val jdbcUrl: String,
  val dbUser: String,
  val dbPassword: String,
  val jwtIssuer: String,
  val jwtAudience: String,
  val signingKeyFile: File,
  val previousSigningKeyFile: File? = null,
  val upstreams: UpstreamCredentials,
  val staticDir: File? = null,
)

/**
 * Builds the configuration from the environment, failing before anything binds or connects.
 *
 * @throws IllegalStateException naming the offending variable.
 */
internal fun serverConfigFromEnv(getenv: (String) -> String? = System::getenv): ServerConfig =
  ServerConfig(
    port = getenv.port(),
    jdbcUrl = getenv.required("SYNC_DB_URL"),
    dbUser = getenv.required("SYNC_DB_USER"),
    dbPassword = getenv.required("SYNC_DB_PASSWORD"),
    jwtIssuer = getenv.required("SYNC_JWT_ISSUER"),
    jwtAudience = getenv.required("SYNC_JWT_AUDIENCE"),
    signingKeyFile = getenv.requiredFile("SYNC_SIGNING_KEY_FILE"),
    previousSigningKeyFile = getenv.optionalFile("SYNC_SIGNING_KEY_PREVIOUS_FILE"),
    upstreams =
      UpstreamCredentials(
        googleClientId = getenv.required("SYNC_GOOGLE_CLIENT_ID"),
        googleSecret = ClientSecret(getenv.required("SYNC_GOOGLE_CLIENT_SECRET")),
        githubClientId = getenv.required("SYNC_GITHUB_CLIENT_ID"),
        githubSecret = ClientSecret(getenv.required("SYNC_GITHUB_CLIENT_SECRET")),
      ),
    staticDir = getenv.optionalDir("SYNC_STATIC_DIR"),
  )

private fun ((String) -> String?).required(name: String): String {
  val value = this(name)
  check(!value.isNullOrBlank()) { "$name is required and must not be blank" }
  return value
}

private fun ((String) -> String?).port(): Int {
  val raw = this("SYNC_PORT")?.takeIf { it.isNotBlank() } ?: return DEFAULT_PORT
  val port = raw.toIntOrNull()
  check(port != null && port in 1..65535) { "SYNC_PORT must be a port number, was '$raw'" }
  return port
}

private fun ((String) -> String?).requiredFile(name: String): File {
  val raw = required(name)
  val file = File(raw)
  check(file.isFile) { "$name must be an existing file, was '$raw'" }
  return file
}

private fun ((String) -> String?).optionalFile(name: String): File? {
  val raw = this(name)?.takeIf { it.isNotBlank() } ?: return null
  val file = File(raw)
  check(file.isFile) { "$name must be an existing file, was '$raw'" }
  return file
}

private fun ((String) -> String?).optionalDir(name: String): File? {
  val raw = this(name)?.takeIf { it.isNotBlank() } ?: return null
  val dir = File(raw)
  check(dir.isDirectory) { "$name must be an existing directory, was '$raw'" }
  return dir
}
