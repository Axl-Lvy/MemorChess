package proj.memorchess.axl.server.auth.link

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DevicePlatform
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.NodeSyncRow
import proj.memorchess.axl.core.sync.SyncPushRequest
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.issuer.ClientId
import proj.memorchess.axl.server.auth.issuer.ClientState
import proj.memorchess.axl.server.auth.issuer.CodeChallenge
import proj.memorchess.axl.server.auth.issuer.GrantStore
import proj.memorchess.axl.server.auth.issuer.PendingLink
import proj.memorchess.axl.server.auth.issuer.PendingLinkKey
import proj.memorchess.axl.server.auth.issuer.PendingLogin
import proj.memorchess.axl.server.auth.issuer.RedirectUri
import proj.memorchess.axl.server.auth.issuer.RotateOutcome
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.repertoire.RepertoireStore
import proj.memorchess.axl.server.repertoire.line
import proj.memorchess.axl.server.sync.SyncStore
import proj.memorchess.axl.testpositions.TestPositions.unused

/** Verifies [AccountLinker]. */
class TestAccountLinker {

  private var now = Instant.parse("2026-12-07T10:00:00Z")

  private val dataSource = PostgresTestDb.dataSource()

  private val users = UserStore(dataSource) { now }

  private val grants = GrantStore(dataSource) { now }

  private val repertoires = RepertoireStore(dataSource)

  private val sync = SyncStore(dataSource)

  private val client = ClientId("memorchess-desktop")

  private val login =
    PendingLogin(
      client,
      RedirectUri("http://127.0.0.1:4711/callback"),
      CodeChallenge("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"),
      ClientState("state"),
    )

  private fun linker(syncStore: SyncStore = sync) =
    AccountLinker(dataSource, syncStore, users, grants, repertoires, clock = { now })

  private fun identity(provider: UpstreamProvider) =
    UpstreamIdentity(provider, UpstreamUserId(UUID.randomUUID().toString()), null, null)

  private suspend fun newUser(): UserId = users.resolve(identity(UpstreamProvider.GOOGLE))

  private suspend fun link(
    target: UserId,
    identity: UpstreamIdentity,
    source: UserId? = null,
    confirmed: Boolean = true,
  ): PendingLinkKey =
    grants
      .createPendingLink(
        PendingLink(login.copy(linkTarget = target), target, source, identity, null),
        confirmed,
      )
      .first

  private suspend fun pushNode(user: UserId, key: PositionKey = unused(1).single()) {
    sync.registerDevice(user, WRITER, DevicePlatform.JVM, afterReset = false, now)
    sync.push(
      user,
      WRITER,
      SyncPushRequest(
        listOf(node(key)),
        emptyList(),
        emptyList(),
        emptyList(),
        emptyList(),
        WRITER,
      ),
      now,
    )
  }

  private fun node(key: PositionKey) =
    NodeSyncRow(
      positionKey = key,
      dueDate = now,
      lastReview = null,
      firstReview = null,
      stability = 1.0,
      difficulty = 1.0,
      reps = 0,
      lapses = 0,
      phase = "NEW",
      step = 0,
      isDeleted = false,
      updatedAt = now,
      originDevice = WRITER,
      deviceSeq = DeviceSeq(1),
    )

  /** A source account that owns [login] and holds one synced position. */
  private suspend fun sourceWith(login: UpstreamIdentity): UserId {
    val source = users.resolve(login)
    pushNode(source)
    return source
  }

  @Test
  fun `a new login is attached to the target`() = runTest {
    val target = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)

    val outcome = linker().complete(link(target, lichess), target)

    outcome shouldBe LinkOutcome.Linked
    users.ownerOf(lichess) shouldBe target
  }

  @Test
  fun `a confirmed link merges the source into the target`() = runTest {
    val target = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val source = sourceWith(lichess)
    val repertoireId = UUID.randomUUID().toString()
    repertoires.publish(source, repertoireId, "T", "D", RepertoireColor.WHITE, line("e4"), now)
    val sourceToken = grants.issueRefreshToken(source, client, UpstreamProvider.LICHESS)

    val outcome = linker().complete(link(target, lichess, source), target)

    outcome shouldBe LinkOutcome.Linked
    sync.liveCounts(target).positions shouldBe 1
    sync.liveCounts(source).positions shouldBe 0
    users.ownerOf(lichess) shouldBe target
    users.isActive(source) shouldBe false
    repertoires.get(repertoireId).shouldNotBeNull().authorId shouldBe target
    grants.rotate(sourceToken, client) shouldBe RotateOutcome.Rejected
  }

  @Test
  fun `an unconfirmed link with a source is refused`() = runTest {
    val target = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val source = sourceWith(lichess)

    val outcome = linker().complete(link(target, lichess, source, confirmed = false), target)

    outcome shouldBe LinkOutcome.Refused
    users.ownerOf(lichess) shouldBe source
    users.isActive(source) shouldBe true
  }

  @Test
  fun `a link whose source was merged elsewhere is refused and changes nothing`() = runTest {
    val target = newUser()
    val elsewhere = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val source = sourceWith(lichess)
    val first = link(target, lichess, source)
    linker().complete(link(elsewhere, lichess, source), elsewhere) shouldBe LinkOutcome.Linked

    val outcome = linker().complete(first, target)

    outcome shouldBe LinkOutcome.Refused
    users.ownerOf(lichess) shouldBe elsewhere
    sync.liveCounts(target).positions shouldBe 0
    sync.liveCounts(elsewhere).positions shouldBe 1
  }

  @Test
  fun `a link whose login changed owner since the callback is refused`() = runTest {
    val target = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val pending = link(target, lichess)
    val owner = users.resolve(lichess)

    val outcome = linker().complete(pending, target)

    outcome shouldBe LinkOutcome.Refused
    users.ownerOf(lichess) shouldBe owner
  }

  @Test
  fun `a link for another target is refused`() = runTest {
    val target = newUser()
    val other = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val pending = link(target, lichess)

    val outcome = linker().complete(pending, other)

    outcome shouldBe LinkOutcome.Refused
    users.ownerOf(lichess) shouldBe null
  }

  @Test
  fun `a link older than ten minutes is refused`() = runTest {
    val target = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val pending = link(target, lichess)

    now += 10.minutes + 1.seconds

    linker().complete(pending, target) shouldBe LinkOutcome.Refused
    users.ownerOf(lichess) shouldBe null
  }

  @Test
  fun `a merge over a cap returns OverQuota and changes nothing`() = runTest {
    val target = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val source = sourceWith(lichess)
    pushNode(target)
    val capped = SyncStore(dataSource, maxNodesPerUser = 1)

    val outcome = linker(capped).complete(link(target, lichess, source), target)

    outcome shouldBe LinkOutcome.OverQuota
    users.ownerOf(lichess) shouldBe source
    users.isActive(source) shouldBe true
    sync.liveCounts(source).positions shouldBe 1
    sync.liveCounts(target).positions shouldBe 1
  }

  @Test
  fun `a completed link cannot complete twice`() = runTest {
    val target = newUser()
    val pending = link(target, identity(UpstreamProvider.LICHESS))
    linker().complete(pending, target) shouldBe LinkOutcome.Linked

    linker().complete(pending, target) shouldBe LinkOutcome.Refused
  }

  @Test
  fun `counts and fits read the source account`() = runTest {
    val target = newUser()
    val source = sourceWith(identity(UpstreamProvider.LICHESS))
    pushNode(target)

    linker().counts(source).positions shouldBe 1
    linker().fits(source, target) shouldBe true
    linker(SyncStore(dataSource, maxNodesPerUser = 1)).fits(source, target) shouldBe false
  }

  @Test
  fun `a refused link leaves no synced row behind`() = runTest {
    val target = newUser()
    val lichess = identity(UpstreamProvider.LICHESS)
    val source = sourceWith(lichess)

    linker().complete(link(target, lichess, source, confirmed = false), target)

    sync.liveCounts(target).positions shouldBe 0
    sync.liveCounts(source).positions shouldBe 1
  }

  private companion object {
    val WRITER = DeviceId("99999999-9999-4999-8999-999999999999")
  }
}
