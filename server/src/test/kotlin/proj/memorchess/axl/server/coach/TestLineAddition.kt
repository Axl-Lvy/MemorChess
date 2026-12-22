package proj.memorchess.axl.server.coach

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.coach.CoachAddLinesRequest
import proj.memorchess.axl.core.coach.CoachAddLinesResponse
import proj.memorchess.axl.core.coach.CoachAddMode
import proj.memorchess.axl.core.coach.CoachAddOutcome
import proj.memorchess.axl.core.coach.CoachConflict
import proj.memorchess.axl.core.coach.CoachConflictPolicy
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.data.repertoire.RepertoirePublishLimits
import proj.memorchess.axl.core.sync.DevicePlatform
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.SyncPullResponse
import proj.memorchess.axl.core.sync.SyncPushRequest
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.sync.QuotaExceededException
import proj.memorchess.axl.server.sync.SyncStore
import proj.memorchess.axl.server.sync.UserRows
import proj.memorchess.axl.testpositions.TestPositions.after

/** Adds lines to accounts of the real store that a device already pushed rows to. */
class TestLineAddition {

  private val store = SyncStore(PostgresTestDb.dataSource())

  private suspend fun accountWith(rows: UserRows = rows()): UserId {
    val user = PostgresTestDb.newUserId()
    store.registerDevice(user, PHONE, DevicePlatform.ANDROID, afterReset = false, COACH_NOW)
    push(user, rows)
    return user
  }

  private suspend fun push(user: UserId, rows: UserRows) {
    store.push(
      user,
      PHONE,
      SyncPushRequest(
        rows.nodes,
        rows.edges,
        rows.settings,
        rows.repertoires,
        rows.tags,
        device = PHONE,
      ),
      COACH_NOW,
    )
  }

  private suspend fun pull(user: UserId, ack: String? = null): SyncPullResponse =
    store.pull(user, PHONE, ack, 500, COACH_NOW)

  private suspend fun add(
    user: UserId,
    pgn: String,
    repertoire: String = "Vienna",
    side: RepertoireColor = RepertoireColor.WHITE,
    mode: CoachAddMode = CoachAddMode.SAVE,
    onConflict: CoachConflictPolicy = CoachConflictPolicy.REFUSE,
    now: Instant = COACH_NOW,
    into: SyncStore = store,
  ): CoachAddLinesResponse {
    val request = CoachAddLinesRequest(repertoire, side, pgn, mode, onConflict)
    return into.amend(user, LineAddition(request, now)::plan)
  }

  private suspend fun nodeAt(user: UserId, position: PositionKey) =
    store.rowsOf(user).nodes.single { it.positionKey == position }

  private suspend fun holdTo(user: UserId, position: PositionKey) =
    store.rowsOf(user).edges.single { it.destination == position }

  @Test
  fun `a line is stored with its positions and moves and tags and repertoire`() = runTest {
    val user = accountWith()

    val response = add(user, "1. e4 e5 2. Nc3", repertoire = " My Vienna ")

    response shouldBe
      CoachAddLinesResponse(
        outcome = CoachAddOutcome.SAVED,
        repertoireId = "my-vienna",
        added = listOf("1. e4", "1. e4 e5", "1. e4 e5 2. Nc3"),
        promoted = emptyList(),
        alreadyKnown = 0,
        conflicts = emptyList(),
      )
    val stored = store.rowsOf(user)
    stored.nodes.map { it.positionKey } shouldContainExactlyInAnyOrder
      listOf(after(), after("e4"), after("e4", "e5"), after("e4", "e5", "Nc3"))
    stored.nodes.map { Triple(it.phase, it.reps, it.lastReview) }.toSet() shouldBe
      setOf(Triple("NEW", 0, null))
    stored.edges.map { it.move to it.marking } shouldContainExactlyInAnyOrder
      listOf(
        "e4" to MoveMarking.TO_REMEMBER,
        "e5" to MoveMarking.TO_COUNTER,
        "Nc3" to MoveMarking.TO_REMEMBER,
      )
    stored.tags.map { it.repertoireId to it.move } shouldContainExactlyInAnyOrder
      listOf("my-vienna" to "e4", "my-vienna" to "e5", "my-vienna" to "Nc3")
    stored.repertoires.map { Triple(it.id, it.name, it.color) } shouldBe
      listOf(Triple("my-vienna", "My Vienna", RepertoireColor.WHITE))
  }

  @Test
  fun `a line for black makes the black moves the ones to remember`() = runTest {
    val user = accountWith()

    add(user, "1. e4 d5", side = RepertoireColor.BLACK)

    holdTo(user, after("e4")).marking shouldBe MoveMarking.TO_COUNTER
    holdTo(user, after("e4", "d5")).marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun `a preview reports the same and writes nothing`() = runTest {
    val user = accountWith()

    val response = add(user, "1. e4 e5", mode = CoachAddMode.PREVIEW)

    response.outcome shouldBe CoachAddOutcome.PREVIEW
    response.added shouldBe listOf("1. e4", "1. e4 e5")
    val stored = store.rowsOf(user)
    stored.nodes.shouldBeEmpty()
    stored.edges.shouldBeEmpty()
    stored.tags.shouldBeEmpty()
    stored.repertoires.shouldBeEmpty()
  }

  @Test
  fun `the review state of a known position is untouched`() = runTest {
    val reviewed = node(after("e4", "e5"), lastReview = COACH_NOW - 2.days, lapses = 3)
    val user = accountWith(rows(nodes = listOf(reviewed)))

    add(user, "1. e4 e5 2. Nc3", now = COACH_NOW + 1.days)

    nodeAt(user, after("e4", "e5")) shouldBe reviewed
  }

  @Test
  fun `a review a device had not pushed yet replaces the new card`() = runTest {
    val user = accountWith()
    val longAgo = COACH_NOW - 300.days
    val reviewed = node(after("e4", "e5"), lastReview = longAgo, updatedAt = longAgo)

    add(user, "1. e4 e5 2. Nc3")
    push(user, rows(nodes = listOf(reviewed)))

    nodeAt(user, after("e4", "e5")) shouldBe reviewed
  }

  @Test
  fun `adding the same line again changes nothing`() = runTest {
    val user = accountWith()
    add(user, "1. e4 e5 2. Nc3")
    val before = store.rowsOf(user)

    val response = add(user, "1. e4 e5 2. Nc3", now = COACH_NOW + 1.days)

    response.added.shouldBeEmpty()
    response.alreadyKnown shouldBe 3
    val now = store.rowsOf(user)
    now.nodes shouldContainExactlyInAnyOrder before.nodes
    now.edges shouldContainExactlyInAnyOrder before.edges
    now.tags shouldContainExactlyInAnyOrder before.tags
    now.repertoires shouldBe before.repertoires
  }

  @Test
  fun `a deleted line comes back even when a fast clock stamped the deletion`() = runTest {
    val fast = COACH_NOW + 4.minutes
    val user =
      accountWith(
        rows(
          nodes = listOf(node(after("e4"), lapses = 7, isDeleted = true, updatedAt = fast)),
          edges = listOf(hold("e4", isDeleted = true, updatedAt = fast)),
          repertoires = listOf(repertoire("vienna", isDeleted = true, updatedAt = fast)),
          tags = listOf(tag("vienna", "e4", isDeleted = true, updatedAt = fast)),
        ),
      )

    val response = add(user, "1. e4")

    response.added shouldBe listOf("1. e4")
    nodeAt(user, after("e4")).isDeleted shouldBe false
    nodeAt(user, after("e4")).lapses shouldBe 0
    holdTo(user, after("e4")).isDeleted shouldBe false
    val stored = store.rowsOf(user)
    stored.tags.single().isDeleted shouldBe false
    stored.repertoires.single().isDeleted shouldBe false
    stored.repertoires.single().name shouldBe "Vienna"
  }

  @Test
  fun `an opponent move never lowers a move to remember`() = runTest {
    val user = accountWith(rows(edges = listOf(hold("e4"))))

    val response = add(user, "1. e4 d5", side = RepertoireColor.BLACK)

    response.alreadyKnown shouldBe 1
    holdTo(user, after("e4")).marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun `a move to counter becomes one to remember when it is the user's own move`() = runTest {
    val user = accountWith(rows(edges = listOf(hold("e4", marking = MoveMarking.TO_COUNTER))))

    val response = add(user, "1. e4")

    response.added.shouldBeEmpty()
    response.promoted shouldBe listOf("1. e4")
    response.alreadyKnown shouldBe 0
    holdTo(user, after("e4")).marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun `a move only an installed repertoire holds gets a manual hold with its marking`() = runTest {
    val user =
      accountWith(
        rows(tags = listOf(tag("catalog", "e4", marking = MoveMarking.TO_REMEMBER))),
      )

    val response = add(user, "1. e4 d5", side = RepertoireColor.BLACK)

    response.alreadyKnown shouldBe 1
    holdTo(user, after("e4")).marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun `another answer to a known position is refused as a whole`() = runTest {
    val user = accountWith(rows(edges = listOf(hold("d4"))))

    val response = add(user, "1. e4 e5 2. Nc3")

    response.outcome shouldBe CoachAddOutcome.REFUSED
    response.conflicts shouldBe listOf(CoachConflict("1. e4", listOf("d4")))
    val stored = store.rowsOf(user)
    stored.edges.map { it.move } shouldBe listOf("d4")
    stored.nodes.shouldBeEmpty()
    stored.repertoires.shouldBeEmpty()
  }

  @Test
  fun `another answer is stored beside the first one when both are wanted`() = runTest {
    val user = accountWith(rows(edges = listOf(hold("d4"))))

    val response = add(user, "1. e4", onConflict = CoachConflictPolicy.KEEP_BOTH)

    response.outcome shouldBe CoachAddOutcome.SAVED
    response.conflicts shouldBe listOf(CoachConflict("1. e4", listOf("d4")))
    store.rowsOf(user).edges.map { it.move to it.marking } shouldContainExactlyInAnyOrder
      listOf("d4" to MoveMarking.TO_REMEMBER, "e4" to MoveMarking.TO_REMEMBER)
  }

  @Test
  fun `a preview reports conflicts without refusing`() = runTest {
    val user = accountWith(rows(edges = listOf(hold("d4"))))

    val response = add(user, "1. e4", mode = CoachAddMode.PREVIEW)

    response.outcome shouldBe CoachAddOutcome.PREVIEW
    response.conflicts shouldBe listOf(CoachConflict("1. e4", listOf("d4")))
  }

  @Test
  fun `two answers inside one PGN conflict with each other`() = runTest {
    val user = accountWith()

    val response = add(user, "1. e4 (1. d4)")

    response.outcome shouldBe CoachAddOutcome.REFUSED
    response.conflicts shouldContainExactlyInAnyOrder
      listOf(CoachConflict("1. e4", listOf("d4")), CoachConflict("1. d4", listOf("e4")))
  }

  @Test
  fun `several opponent moves and an existing move to counter are no conflict`() = runTest {
    val user = accountWith(rows(edges = listOf(hold("d4", marking = MoveMarking.TO_COUNTER))))

    val response = add(user, "1. e4 e5 (1... c5) 2. Nc3")

    response.outcome shouldBe CoachAddOutcome.SAVED
    response.conflicts.shouldBeEmpty()
  }

  @Test
  fun `lines extend an existing repertoire without rewriting it`() = runTest {
    val mixed = repertoire("vienna", color = null)
    val user = accountWith(rows(repertoires = listOf(mixed)))

    add(user, "1. e4", now = COACH_NOW + 1.days)

    store.rowsOf(user).repertoires shouldBe listOf(mixed)
    store.rowsOf(user).tags.single().repertoireId shouldBe "vienna"
  }

  @Test
  fun `a catalog repertoire and one of the other side are refused`() = runTest {
    val user =
      accountWith(
        rows(
          repertoires =
            listOf(
              repertoire("catalog", installedVersion = 1),
              repertoire("scandinavian", color = RepertoireColor.BLACK),
            ),
        ),
      )

    shouldThrow<InvalidLinesException> { add(user, "1. e4", repertoire = "Catalog") }
    shouldThrow<InvalidLinesException> { add(user, "1. e4", repertoire = "Scandinavian") }

    store.rowsOf(user).edges.shouldBeEmpty()
  }

  @Test
  fun `text that holds no valid line is refused`() = runTest {
    val user = accountWith()
    val castledStart = "[FEN \"r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1\"]\n[SetUp \"1\"]\n\n1. O-O *"

    for (pgn in listOf("", "*", "1. e4 e5 2. Ke3", "1. e4 (1. d4", castledStart)) {
      shouldThrow<InvalidLinesException> { add(user, pgn) }
    }

    store.rowsOf(user).nodes.shouldBeEmpty()
  }

  @Test
  fun `the PGN length is capped`() = runTest {
    val user = accountWith()
    val longest = "1. e4".padEnd(MAX_COACH_PGN_LENGTH)

    add(user, longest).outcome shouldBe CoachAddOutcome.SAVED
    shouldThrow<InvalidLinesException> { add(user, "$longest ") }
  }

  @Test
  fun `the repertoire name needs a letter or a digit and is capped`() = runTest {
    val user = accountWith()
    val longest = "a".repeat(RepertoirePublishLimits.MAX_TITLE_LENGTH)

    add(user, "1. e4", repertoire = longest).outcome shouldBe CoachAddOutcome.SAVED
    shouldThrow<InvalidLinesException> { add(user, "1. e4", repertoire = "${longest}a") }
    shouldThrow<InvalidLinesException> { add(user, "1. e4", repertoire = "") }
    shouldThrow<InvalidLinesException> { add(user, "1. e4", repertoire = " ?! ") }
  }

  @Test
  fun `a line past a cap is refused as a whole`() = runTest {
    val user = accountWith()
    val fits = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 3)
    val tooSmall = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 2)

    shouldThrow<QuotaExceededException> { add(user, "1. e4 e5", into = tooSmall) }

    store.rowsOf(user).nodes.shouldBeEmpty()
    store.rowsOf(user).edges.shouldBeEmpty()
    add(user, "1. e4 e5", into = fits).outcome shouldBe CoachAddOutcome.SAVED
  }

  @Test
  fun `the next pull of a device serves the added line`() = runTest {
    val user = accountWith()
    val caughtUp = pull(user).pageToken

    add(user, "1. e4 e5")

    val page = pull(user, ack = caughtUp)
    page.nodes.size shouldBe 3
    page.edges.map { it.move } shouldContainExactlyInAnyOrder listOf("e4", "e5")
    page.tags.size shouldBe 2
    page.repertoires.single().id shouldBe "vienna"
  }

  @Test
  fun `adding a line does not hold tombstone collection back`() = runTest {
    val user = accountWith(rows(nodes = listOf(node(after("d4"), isDeleted = true))))

    add(user, "1. e4")
    pull(user, ack = pull(user).pageToken)
    store.collectTombstones()

    store.listDevicesForTest(user).map { it.deviceId } shouldBe listOf(PHONE)
    store.rowsOf(user).nodes.none { it.positionKey == after("d4") } shouldBe true
  }

  @Test
  fun `a line can be added after an erase`() = runTest {
    val user = accountWith()
    add(user, "1. e4 e5")
    store.erase(user, PHONE, DeviceSeq(2), COACH_NOW + 1.seconds)

    val response = add(user, "1. e4 e5", now = COACH_NOW + 2.seconds)

    response.added shouldBe listOf("1. e4", "1. e4 e5")
    store.rowsOf(user).nodes.all { !it.isDeleted } shouldBe true
  }
}
