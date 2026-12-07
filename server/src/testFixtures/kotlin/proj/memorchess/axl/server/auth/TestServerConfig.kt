package proj.memorchess.axl.server.auth

import java.io.File
import proj.memorchess.axl.server.ServerConfig
import proj.memorchess.axl.server.auth.upstream.ClientSecret
import proj.memorchess.axl.server.auth.upstream.UpstreamCredentials

/**
 * The configuration every route test and the e2e server use. Nothing in it is read from disk or
 * dialed: tests pass their own key provider and data source.
 */
internal fun testServerConfig(): ServerConfig =
  ServerConfig(
    port = 0,
    jdbcUrl = "unused",
    dbUser = "unused",
    dbPassword = "unused",
    jwtIssuer = TEST_ISSUER,
    jwtAudience = TEST_AUDIENCE,
    signingKeyFile = File("unused.pem"),
    upstreams =
      UpstreamCredentials(
        googleClientId = "unused",
        googleSecret = ClientSecret("unused"),
        githubClientId = "unused",
        githubSecret = ClientSecret("unused"),
      ),
  )
