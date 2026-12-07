package proj.memorchess.axl.server.auth

import javax.sql.DataSource
import kotlin.time.Instant
import proj.memorchess.axl.server.ServerConfig
import proj.memorchess.axl.server.auth.issuer.ClientRegistry
import proj.memorchess.axl.server.auth.issuer.GrantStore
import proj.memorchess.axl.server.auth.issuer.IssuerDependencies
import proj.memorchess.axl.server.auth.issuer.IssuerKeys
import proj.memorchess.axl.server.auth.issuer.TokenSigner
import proj.memorchess.axl.server.auth.link.AccountLinker
import proj.memorchess.axl.server.auth.upstream.Upstream
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.sync.SyncStore

/**
 * Issuer collaborators on [dataSource] with a fresh key, for tests and the e2e server.
 *
 * @param syncStore The store account merges move synced rows through.
 */
internal fun testIssuerDependencies(
  dataSource: DataSource,
  config: ServerConfig,
  clock: () -> Instant,
  upstreams: Map<UpstreamProvider, Upstream> = emptyMap(),
  keys: IssuerKeys = IssuerKeys.generate(),
  syncStore: SyncStore = SyncStore(dataSource),
): IssuerDependencies {
  val grants = GrantStore(dataSource, clock = clock)
  val users = UserStore(dataSource, clock = clock)
  return IssuerDependencies(
    keys = keys,
    signer = TokenSigner(keys, config.jwtIssuer, config.jwtAudience, clock),
    clients = ClientRegistry(config.jwtIssuer),
    grants = grants,
    users = users,
    upstreams = upstreams,
    linker =
      AccountLinker(
        dataSource,
        syncStore,
        users,
        grants,
        RepertoireStore(dataSource),
        clock = clock,
      ),
  )
}
