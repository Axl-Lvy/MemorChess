package proj.memorchess.axl.server.auth.issuer

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.server.auth.upstream.SharedUpstreamToken
import proj.memorchess.axl.server.auth.users.Email
import proj.memorchess.axl.server.auth.users.UpstreamEmail
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.db.PostgresTestDb

/** Verifies the link tickets and pending links of [GrantStore]. */
class TestLinkGrants {

  private var now = Instant.parse("2026-12-07T10:00:00Z")

  private val grants = GrantStore(PostgresTestDb.dataSource()) { now }

  private val users = UserStore(PostgresTestDb.dataSource()) { now }

  private val verifier = CodeVerifier("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")

  private val login =
    PendingLogin(
      ClientId("memorchess-desktop"),
      RedirectUri("http://127.0.0.1:4711/callback"),
      CodeChallenge("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"),
      ClientState("state"),
    )

  private fun identity(provider: UpstreamProvider = UpstreamProvider.LICHESS) =
    UpstreamIdentity(
      provider,
      UpstreamUserId(UUID.randomUUID().toString()),
      UpstreamEmail.Verified(Email.parse("${UUID.randomUUID()}@x.org")!!),
      "Magnus",
    )

  private suspend fun newUser() = users.resolve(identity(UpstreamProvider.GOOGLE))

  private suspend fun pendingLink(): PendingLink {
    val target = newUser()
    val source = newUser()
    return PendingLink(
      login.copy(linkTarget = target),
      target,
      source,
      identity(),
      SharedUpstreamToken("lichess-token"),
    )
  }

  @Test
  fun `a link ticket redeems once`() = runTest {
    val user = newUser()
    val ticket = grants.createLinkTicket(user)

    grants.redeemLinkTicket(ticket) shouldBe user
    grants.redeemLinkTicket(ticket).shouldBeNull()
  }

  @Test
  fun `a link ticket older than ten minutes is refused`() = runTest {
    val user = newUser()
    val ticket = grants.createLinkTicket(user)

    now += 10.minutes + 1.seconds

    grants.redeemLinkTicket(ticket).shouldBeNull()
  }

  @Test
  fun `a link ticket at ten minutes still redeems`() = runTest {
    val user = newUser()
    val ticket = grants.createLinkTicket(user)

    now += 10.minutes

    grants.redeemLinkTicket(ticket) shouldBe user
  }

  @Test
  fun `a pending login keeps its link target to the callback`() = runTest {
    val user = newUser()
    val loginId = grants.createPendingLogin(login.copy(linkTarget = user))
    grants.startUpstream(loginId, UpstreamProvider.LICHESS)

    val consumed = grants.consumePendingLogin(loginId, UpstreamProvider.LICHESS)

    consumed.shouldNotBeNull().login.linkTarget shouldBe user
  }

  @Test
  fun `a pending login without a link target has none at the callback`() = runTest {
    val loginId = grants.createPendingLogin(login)
    grants.startUpstream(loginId, UpstreamProvider.LICHESS)

    val consumed = grants.consumePendingLogin(loginId, UpstreamProvider.LICHESS)

    consumed.shouldNotBeNull().login.linkTarget.shouldBeNull()
  }

  @Test
  fun `a pending link confirms once`() = runTest {
    val link = pendingLink()
    val (key, confirmation) = grants.createPendingLink(link, confirmed = false)

    grants.pendingLinkFor(confirmation) shouldBe (key to link)
    grants.confirmPendingLink(confirmation) shouldBe (key to link)
    grants.confirmPendingLink(confirmation).shouldBeNull()
    grants.pendingLinkFor(confirmation).shouldBeNull()
  }

  @Test
  fun `a pending link older than ten minutes cannot be confirmed`() = runTest {
    val (_, confirmation) = grants.createPendingLink(pendingLink(), confirmed = false)

    now += 10.minutes + 1.seconds

    grants.pendingLinkFor(confirmation).shouldBeNull()
    grants.confirmPendingLink(confirmation).shouldBeNull()
  }

  @Test
  fun `a cancelled pending link cannot be confirmed`() = runTest {
    val link = pendingLink()
    val (_, confirmation) = grants.createPendingLink(link, confirmed = false)

    grants.cancelPendingLink(confirmation) shouldBe link

    grants.confirmPendingLink(confirmation).shouldBeNull()
    grants.cancelPendingLink(confirmation).shouldBeNull()
  }

  @Test
  fun `a redeemed code carries its pending link`() = runTest {
    val link = pendingLink()
    val (key, _) = grants.createPendingLink(link, confirmed = true)
    val code = grants.issueCode(login, link.target, UpstreamProvider.LICHESS, link = key)

    val redeemed = grants.redeemCode(code, login.clientId, login.redirectUri, verifier)

    redeemed.shouldNotBeNull().link shouldBe key
  }

  @Test
  fun `a redeemed code without a link carries none`() = runTest {
    val user = newUser()
    val code = grants.issueCode(login, user, UpstreamProvider.GOOGLE)

    val redeemed = grants.redeemCode(code, login.clientId, login.redirectUri, verifier)

    redeemed.shouldNotBeNull().link.shouldBeNull()
  }
}
