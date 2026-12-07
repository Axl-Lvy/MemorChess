package proj.memorchess.axl.core.sync

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.graph.TrainableProjection
import proj.memorchess.axl.test_util.GatingDatabaseQueryManager
import proj.memorchess.axl.test_util.testNodeCache
import proj.memorchess.axl.test_util.testSyncApplier
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3_NC6
import proj.memorchess.axl.testpositions.TestPositions.START

/** Tests for [SyncApplier]'s resolution of pulled rows against their local copies. */
@OptIn(ExperimentalCoroutinesApi::class)
class TestSyncApplier {

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private fun applier(database: InMemoryDatabaseQueryManager = InMemoryDatabaseQueryManager()) =
    testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))

  private fun row(
    key: PositionKey,
    deviceSeq: Long = 1L,
    originDevice: String = "remote",
    dueDate: Instant = now,
  ) =
    NodeSyncRow(
      positionKey = key,
      dueDate = dueDate,
      lastReview = null,
      firstReview = null,
      stability = 0.0,
      difficulty = 0.0,
      reps = 0,
      lapses = 0,
      phase = "NEW",
      step = 0,
      isDeleted = false,
      updatedAt = now,
      originDevice = DeviceId(originDevice),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  @Test
  fun applyNodeOnANewPositionWrites() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)

    val outcome = applier.applyNode(row(START))

    outcome shouldBe ResolutionSource.REMOTE
    database.getPosition(START)?.positionKey shouldBe START
  }

  @Test
  fun applyNodeLocalWinsSkipsTheWrite() = runTest {
    val applier = applier()
    // A local row from the same origin device as the incoming remote row, with a higher deviceSeq.
    applier.applyNode(row(START, deviceSeq = 5L))

    val outcome = applier.applyNode(row(START, deviceSeq = 1L))

    outcome shouldBe ResolutionSource.LOCAL
  }

  @Test
  fun applyNodeEvictsTheCachedEntrySoTheNextReadSeesTheWrite() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val cache = testNodeCache(database, CoroutineScope(Dispatchers.Unconfined))
    val applier = SyncApplier(database, cache, TrainableProjection(database, cache))
    val laterDueDate = Instant.parse("2026-06-01T00:00:00Z")
    applier.applyNode(row(START, deviceSeq = 1L, dueDate = now))
    cache.resolve(START) // warms the cache with the deviceSeq=1 due date

    applier.applyNode(row(START, deviceSeq = 2L, dueDate = laterDueDate))

    // If the invalidation did not happen this would still read the deviceSeq=1 cached due date.
    cache.resolve(START).node?.cardState?.dueDate shouldBe laterDueDate
  }

  @Test
  fun eraseAllWipesTheDatabaseAndTheCache() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val cache = testNodeCache(database, CoroutineScope(Dispatchers.Unconfined))
    val applier = SyncApplier(database, cache, TrainableProjection(database, cache))
    applier.applyNode(row(AFTER_E4))
    applier.applyNode(row(AFTER_E4_E5))
    cache.resolve(AFTER_E4)
    cache.resolve(AFTER_E4_E5)

    applier.eraseAll()

    database.getPositionIncludingDeleted(AFTER_E4) shouldBe null
    database.getPositionIncludingDeleted(AFTER_E4_E5) shouldBe null
    cache.peek(AFTER_E4) shouldBe null
    cache.peek(AFTER_E4_E5) shouldBe null
  }

  @Test
  fun applyMoveOnExistingEndpointsWritesAndFlipsHasMoveToRemember() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val cache = testNodeCache(database, CoroutineScope(Dispatchers.Unconfined))
    val applier = SyncApplier(database, cache, TrainableProjection(database, cache))
    applier.applyNode(row(AFTER_E4))
    applier.applyNode(row(AFTER_E4_E5))

    val outcome =
      applier.applyHold(
        EdgeSyncRow(
          origin = AFTER_E4,
          destination = AFTER_E4_E5,
          move = "e4",
          marking = MoveMarking.TO_REMEMBER,
          isDeleted = false,
          updatedAt = now,
          originDevice = DeviceId("remote"),
          deviceSeq = DeviceSeq(1L),
        ),
      )

    outcome shouldBe ResolutionSource.REMOTE
    cache.resolve(AFTER_E4).node?.outgoing?.keys shouldBe setOf("e4")
  }

  @Test
  fun anAppliedRemoteNodeIsNotResurrectedByAnInFlightLoad() = runTest {
    val positionKey = START
    val laterDueDate = Instant.parse("2026-06-01T00:00:00Z")
    val database = InMemoryDatabaseQueryManager()
    val gating = GatingDatabaseQueryManager(database, positionKey)
    val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
    val cache = testNodeCache(gating, scope)
    val applier = SyncApplier(database, cache, TrainableProjection(database, cache))
    applier.applyNode(row(START, deviceSeq = 1L, dueDate = now))

    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { cache.resolve(positionKey) }
    applier.applyNode(row(START, deviceSeq = 2L, dueDate = laterDueDate)) shouldBe
      ResolutionSource.REMOTE
    gating.gate.complete(Unit)

    // The load started before the apply and resumed after it. It must not have put the pre sync row
    // back over the applied one.
    cache.peek(positionKey)?.cardState?.dueDate shouldBe laterDueDate
  }

  private val start = PositionKey.START_POSITION

  private fun edge(
    origin: PositionKey,
    destination: PositionKey,
    move: String,
    isDeleted: Boolean = false,
    deviceSeq: Long = 1L,
  ) =
    EdgeSyncRow(
      origin = origin,
      destination = destination,
      move = move,
      marking = MoveMarking.TO_REMEMBER,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = DeviceId("remote"),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  private suspend fun InMemoryDatabaseQueryManager.depthOf(key: PositionKey): Int? =
    getPosition(key)?.depth

  @Test
  fun pulledPositionsTakeTheirDepthFromTheStart() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    listOf(start, AFTER_E4, AFTER_E4_E5).forEach { applier.applyNode(row(it)) }

    applier.applyHold(edge(start, AFTER_E4, "e4"))
    applier.applyHold(edge(AFTER_E4, AFTER_E4_E5, "e5"))

    listOf(start, AFTER_E4, AFTER_E4_E5).map { database.depthOf(it) } shouldBe listOf(0, 1, 2)
  }

  @Test
  fun aMovePulledBeforeItsOriginIsReachableSettlesOnceTheLineConnects() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    listOf(start, AFTER_E4, AFTER_E4_E5).forEach { applier.applyNode(row(it)) }

    applier.applyHold(edge(AFTER_E4, AFTER_E4_E5, "e5"))
    applier.applyHold(edge(start, AFTER_E4, "e4"))

    listOf(start, AFTER_E4, AFTER_E4_E5).map { database.depthOf(it) } shouldBe listOf(0, 1, 2)
  }

  @Test
  fun aPulledPositionWithNoPathFromTheStartIsNotTheShallowest() = runTest {
    val database = InMemoryDatabaseQueryManager()

    applier(database).applyNode(row(AFTER_E4))

    database.depthOf(AFTER_E4) shouldBe Int.MAX_VALUE
  }

  @Test
  fun aShorterPulledLineLowersTheDepthOfAPositionAndItsDescendants() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    listOf(start, AFTER_E4, AFTER_E4_E5, AFTER_E4_E5_NF3, AFTER_E4_E5_NF3_NC6).forEach {
      applier.applyNode(row(it))
    }
    applier.applyHold(edge(start, AFTER_E4, "e4"))
    applier.applyHold(edge(AFTER_E4, AFTER_E4_E5, "e5"))
    applier.applyHold(edge(AFTER_E4_E5, AFTER_E4_E5_NF3, "Nf3"))
    applier.applyHold(edge(AFTER_E4_E5_NF3, AFTER_E4_E5_NF3_NC6, "Nc6"))

    applier.applyHold(edge(start, AFTER_E4_E5_NF3, "d4"))

    listOf(AFTER_E4_E5_NF3, AFTER_E4_E5_NF3_NC6).map { database.depthOf(it) } shouldBe listOf(1, 2)
  }

  @Test
  fun aMoveCreatedByAPulledTagGivesItsDestinationADepth() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    listOf(start, AFTER_E4).forEach { applier.applyNode(row(it)) }

    applier.applyTag(
      EdgeRepertoireTagSyncRow(
        origin = start,
        destination = AFTER_E4,
        repertoireId = "r",
        move = "e4",
        marking = MoveMarking.TO_REMEMBER,
        isDeleted = false,
        updatedAt = now,
        originDevice = DeviceId("remote"),
        deviceSeq = DeviceSeq(1L),
      ),
    )

    database.depthOf(AFTER_E4) shouldBe 1
  }

  @Test
  fun aPulledTombstoneOfTheShortLineRaisesThePositionAndItsDescendants() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    listOf(start, AFTER_E4, AFTER_E4_E5, AFTER_E4_E5_NF3, AFTER_E4_E5_NF3_NC6).forEach {
      applier.applyNode(row(it))
    }
    applier.applyHold(edge(start, AFTER_E4, "e4"))
    applier.applyHold(edge(AFTER_E4, AFTER_E4_E5, "e5"))
    applier.applyHold(edge(AFTER_E4_E5, AFTER_E4_E5_NF3, "Nf3"))
    applier.applyHold(edge(AFTER_E4_E5_NF3, AFTER_E4_E5_NF3_NC6, "Nc6"))
    applier.applyHold(edge(start, AFTER_E4_E5_NF3, "d4"))

    applier.applyHold(edge(start, AFTER_E4_E5_NF3, "d4", isDeleted = true, deviceSeq = 2L))

    listOf(AFTER_E4_E5_NF3, AFTER_E4_E5_NF3_NC6).map { database.depthOf(it) } shouldBe listOf(3, 4)
  }

  @Test
  fun aPositionRevivedByALongerLineTakesTheDepthOfThatLine() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    listOf(start, AFTER_E4, AFTER_E4_E5, AFTER_D4).forEach { applier.applyNode(row(it)) }
    applier.applyHold(edge(start, AFTER_E4, "e4"))
    applier.applyHold(edge(AFTER_E4, AFTER_E4_E5, "e5"))
    applier.applyHold(edge(start, AFTER_D4, "d4"))
    applier.applyHold(edge(start, AFTER_D4, "d4", isDeleted = true, deviceSeq = 2L))
    database.getPosition(AFTER_D4) shouldBe null

    applier.applyHold(edge(AFTER_E4_E5, AFTER_D4, "Nf3"))

    database.depthOf(AFTER_D4) shouldBe 3
  }

  @Test
  fun aPulledRowRevivingAPositionWithNoLiveMoveSortsLast() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    listOf(start, AFTER_D4).forEach { applier.applyNode(row(it)) }
    applier.applyHold(edge(start, AFTER_D4, "d4"))
    applier.applyHold(edge(start, AFTER_D4, "d4", isDeleted = true, deviceSeq = 2L))

    applier.applyNode(row(AFTER_D4, deviceSeq = 3L))

    database.depthOf(AFTER_D4) shouldBe Int.MAX_VALUE
  }

  private fun edgeRow(
    marking: MoveMarking,
    updatedAt: Instant,
    device: String = "remote",
    seq: Long = 1L,
  ) =
    EdgeSyncRow(
      origin = AFTER_E4,
      destination = AFTER_E4_E5,
      move = "e5",
      marking = marking,
      isDeleted = false,
      updatedAt = updatedAt,
      originDevice = DeviceId(device),
      deviceSeq = DeviceSeq(seq),
    )

  @Test
  fun aWinningPulledEdgeIsStoredAsAHold() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    applier.applyNode(row(AFTER_E4))
    applier.applyNode(row(AFTER_E4_E5))

    applier.applyHold(edgeRow(marking = MoveMarking.TO_COUNTER, updatedAt = now, seq = 4L))

    database.getHold(AFTER_E4, AFTER_E4_E5) shouldBe
      edgeRow(marking = MoveMarking.TO_COUNTER, updatedAt = now, seq = 4L).toDataManualHold()
  }

  @Test
  fun aLosingPulledEdgeLeavesTheHoldAsItIs() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = applier(database)
    applier.applyNode(row(AFTER_E4))
    applier.applyNode(row(AFTER_E4_E5))
    applier.applyHold(edgeRow(marking = MoveMarking.TO_REMEMBER, updatedAt = now, seq = 4L))

    val outcome =
      applier.applyHold(
        edgeRow(marking = MoveMarking.TO_COUNTER, updatedAt = now - 1.hours, device = "other"),
      )

    outcome shouldBe ResolutionSource.LOCAL
    database.getHold(AFTER_E4, AFTER_E4_E5)!!.marking shouldBe MoveMarking.TO_REMEMBER
  }
}
