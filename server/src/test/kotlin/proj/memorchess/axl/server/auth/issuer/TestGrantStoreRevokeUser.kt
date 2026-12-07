package proj.memorchess.axl.server.auth.issuer

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.db.inTransaction

/** Verifies [GrantStore.revokeUser]. */
class TestGrantStoreRevokeUser {

  private val now = Instant.parse("2026-12-07T10:00:00Z")

  private val grants = GrantStore(PostgresTestDb.dataSource()) { now }

  private val users = UserStore(PostgresTestDb.dataSource()) { now }

  private val client = ClientId("memorchess-desktop")

  private suspend fun newUser() =
    users.resolve(
      UpstreamIdentity(
        UpstreamProvider.GOOGLE,
        UpstreamUserId(UUID.randomUUID().toString()),
        null,
        null,
      ),
    )

  @Test
  fun `revokeUser makes every refresh token of the user fail to rotate`() = runTest {
    val user = newUser()
    val first = grants.issueRefreshToken(user, client, UpstreamProvider.GOOGLE)
    val second = grants.issueRefreshToken(user, client, UpstreamProvider.LICHESS)

    PostgresTestDb.dataSource().inTransaction(Dispatchers.IO) { grants.revokeUser(it, user) }

    grants.rotate(first, client) shouldBe RotateOutcome.Rejected
    grants.rotate(second, client) shouldBe RotateOutcome.Rejected
  }

  @Test
  fun `revokeUser leaves other users alone`() = runTest {
    val user = newUser()
    val other = newUser()
    val kept = grants.issueRefreshToken(other, client, UpstreamProvider.GOOGLE)

    PostgresTestDb.dataSource().inTransaction(Dispatchers.IO) { grants.revokeUser(it, user) }

    grants.rotate(kept, client).shouldBeInstanceOf<RotateOutcome.Rotated>()
  }
}
