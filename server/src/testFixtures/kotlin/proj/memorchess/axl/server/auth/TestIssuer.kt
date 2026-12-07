package proj.memorchess.axl.server.auth

import javax.sql.DataSource
import kotlin.time.Instant
import proj.memorchess.axl.server.ServerConfig
import proj.memorchess.axl.server.auth.issuer.ClientRegistry
import proj.memorchess.axl.server.auth.issuer.GrantStore
import proj.memorchess.axl.server.auth.issuer.IssuerDependencies
import proj.memorchess.axl.server.auth.issuer.IssuerKeys
import proj.memorchess.axl.server.auth.issuer.TokenSigner
import proj.memorchess.axl.server.auth.upstream.Upstream
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UserStore

/** Issuer collaborators on [dataSource] with a fresh key, for tests and the e2e server. */
internal fun testIssuerDependencies(
  dataSource: DataSource,
  config: ServerConfig,
  clock: () -> Instant,
  upstreams: Map<UpstreamProvider, Upstream> = emptyMap(),
  keys: IssuerKeys = IssuerKeys.generate(),
): IssuerDependencies =
  IssuerDependencies(
    keys = keys,
    signer = TokenSigner(keys, config.jwtIssuer, config.jwtAudience, clock),
    clients = ClientRegistry(config.jwtIssuer),
    grants = GrantStore(dataSource, clock = clock),
    users = UserStore(dataSource, clock = clock),
    upstreams = upstreams,
  )
