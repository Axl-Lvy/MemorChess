package proj.memorchess.axl.server.auth.link

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import proj.memorchess.axl.server.auth.issuer.ClientId
import proj.memorchess.axl.server.auth.issuer.GrantStore
import proj.memorchess.axl.server.auth.issuer.RotateOutcome
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.db.inTransaction

/** Verifies that a link and the token grants of its accounts take their locks in one order. */
class TestLinkLockOrder {

  private val now = Instant.parse("2026-12-07T10:00:00Z")

  private val dataSource = PostgresTestDb.dataSource()

  private val users = UserStore(dataSource) { now }

  private val grants = GrantStore(dataSource) { now }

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
  fun `a new grant for an account does not wait on a link holding that account`() = runTest {
    val source = newUser()
    dataSource.connection.use { held ->
      held.autoCommit = false
      users.lockActive(held, source) shouldBe true

      val issued =
        async(Dispatchers.IO) {
          grants.issueRefreshToken(source, client, UpstreamProvider.LICHESS)
        }
      val finished =
        withContext(Dispatchers.Default) { withTimeoutOrNull(3.seconds) { issued.await() } }
      held.rollback()
      issued.await()

      finished shouldNotBe null
    }
  }

  @Test
  fun `a refresh token of a merged account no longer rotates`() = runTest {
    val target = newUser()
    val source = newUser()
    val token = grants.issueRefreshToken(source, client, UpstreamProvider.LICHESS)

    dataSource.inTransaction(Dispatchers.IO) { users.retireInto(it, source, target) }

    grants.rotate(token, client) shouldBe RotateOutcome.Rejected
  }
}
