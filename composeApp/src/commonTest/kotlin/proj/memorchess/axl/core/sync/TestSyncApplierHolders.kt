package proj.memorchess.axl.core.sync

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TagMarking
import proj.memorchess.axl.core.graph.InstalledMove
import proj.memorchess.axl.test_util.testSyncApplier
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3_NC6

/** How [SyncApplier] derives a move's effective marking and existence from holds and tags. */
class TestSyncApplierHolders {

  private val now = Instant.parse("2026-01-01T00:00:00Z")
  private val origin = AFTER_E4_E5
  private val destination = AFTER_E4_E5_NF3

  private fun node(key: PositionKey, deleted: Boolean = false, seq: Long = 1L) =
    NodeSyncRow(
      positionKey = key,
      dueDate = now,
      lastReview = null,
      firstReview = null,
      stability = 0.0,
      difficulty = 0.0,
      reps = 0,
      lapses = 0,
      phase = "NEW",
      step = 0,
      isDeleted = deleted,
      updatedAt = now,
      originDevice = DeviceId("remote"),
      deviceSeq = DeviceSeq(seq),
    )

  private fun tag(
    repertoireId: String,
    marking: TagMarking,
    deleted: Boolean = false,
    seq: Long = 1L,
  ) =
    EdgeRepertoireTagSyncRow(
      origin = origin,
      destination = destination,
      repertoireId = repertoireId,
      move = "Ng3",
      marking = marking,
      isDeleted = deleted,
      updatedAt = now,
      originDevice = DeviceId("remote"),
      deviceSeq = DeviceSeq(seq),
    )

  private fun edge(marking: MoveMarking, deleted: Boolean = false, seq: Long = 1L) =
    EdgeSyncRow(
      origin = origin,
      destination = destination,
      move = "Ng3",
      marking = marking,
      isDeleted = deleted,
      updatedAt = now,
      originDevice = DeviceId("remote"),
      deviceSeq = DeviceSeq(seq),
    )

  private suspend fun withBothNodes(): Pair<InMemoryDatabaseQueryManager, SyncApplier> {
    val database = InMemoryDatabaseQueryManager()
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))
    applier.applyNode(node(origin))
    applier.applyNode(node(destination))
    return database to applier
  }

  private suspend fun InMemoryDatabaseQueryManager.move(): DataMove? =
    getPositionIncludingDeleted(origin)?.previousAndNextMoves?.nextMoves?.get("Ng3")

  @Test
  fun aPulledTagCreatesAMoveTheDeviceHasNeverSeen() = runTest {
    val (database, applier) = withBothNodes()

    applier.applyTag(tag("a", marking = MoveMarking.TO_COUNTER))

    val move = database.move()!!
    move.marking shouldBe MoveMarking.TO_COUNTER
    database.getHold(origin, destination)?.marking shouldBe null
  }

  @Test
  fun aMembershipTagCreatesNoMove() = runTest {
    val (database, applier) = withBothNodes()

    applier.applyTag(tag("own", marking = TagMarking.MembershipOnly))

    database.move() shouldBe null
  }

  @Test
  fun aTagWhoseEndpointNodeIsMissingIsStoredWithoutCreatingTheMove() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))
    applier.applyNode(node(destination))

    val outcome = applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))

    outcome shouldBe ResolutionSource.REMOTE
    database.getTags(origin, destination).single().repertoireId shouldBe "a"
    database.move() shouldBe null
  }

  @Test
  fun theOwnersExampleConverges() = runTest {
    val (database, applier) = withBothNodes()

    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))
    applier.applyTag(tag("b", marking = MoveMarking.TO_COUNTER))
    database.move()!!.marking shouldBe MoveMarking.TO_REMEMBER

    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))
    database.move()!!.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun aPulledManualHoldBeatsInstallMarkings() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))

    applier.applyHold(edge(marking = MoveMarking.TO_COUNTER))

    database.move()!!.marking shouldBe MoveMarking.TO_COUNTER
    database.getHold(origin, destination)?.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun aPulledManualHoldTombstoneKeepsAMoveAnInstallStillHolds() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyHold(edge(marking = MoveMarking.TO_COUNTER))
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))

    applier.applyHold(edge(marking = MoveMarking.TO_COUNTER, deleted = true, seq = 2L))

    val move = database.move()!!
    move.marking shouldBe MoveMarking.TO_REMEMBER
    database.getHold(origin, destination)?.marking shouldBe null
  }

  @Test
  fun aPulledManualHoldWinsOverANeverHeldLocalMove() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = testTreeStore(database)
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))
    store.install(
      "a",
      listOf(InstalledMove(origin, "Ng3", destination, MoveMarking.TO_REMEMBER, 0)),
    )

    val outcome = applier.applyHold(edge(marking = MoveMarking.TO_COUNTER))

    outcome shouldBe ResolutionSource.REMOTE
    database.getHold(origin, destination)?.marking shouldBe MoveMarking.TO_COUNTER
    database.move()!!.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun aPulledManualHoldFromAnotherDeviceBeatsATagOnlyMove() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = testTreeStore(database)
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))
    store.install(
      "a",
      listOf(InstalledMove(origin, "Ng3", destination, MoveMarking.TO_REMEMBER, 0)),
    )
    database.getHold(origin, destination) shouldBe null

    // The pulled hold is older than the local install, so only the absent local stamp lets it win.
    val outcome = applier.applyHold(edge(marking = MoveMarking.TO_COUNTER, seq = 4L))

    outcome shouldBe ResolutionSource.REMOTE
    database.getHold(origin, destination)?.marking shouldBe MoveMarking.TO_COUNTER
    database.getHold(origin, destination)!!.originDevice shouldBe DeviceId("remote")
    database.getHold(origin, destination)!!.deviceSeq shouldBe DeviceSeq(4L)
  }

  @Test
  fun aPulledHoldTombstoneRemovesAMoveNothingElseHolds() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER))

    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))

    database.move() shouldBe null
    database.getPosition(destination) shouldBe null
  }

  @Test
  fun aTagPulledBeforeItsOriginCreatesTheMoveOnceTheOriginArrives() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))
    applier.applyNode(node(destination))
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))

    applier.applyNode(node(origin))

    database.move()!!.marking shouldBe MoveMarking.TO_REMEMBER
    database.getPosition(origin)!!.hasMoveToRemember shouldBe true
  }

  @Test
  fun aPulledHolderRevivesADeletedEndpointWithAFreshReviewState() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyNode(node(destination, deleted = true, seq = 2L))

    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))

    database.move() shouldNotBe null
    val revived = database.getPosition(destination)!!
    revived.cardState.reps shouldBe 0
  }

  @Test
  fun aPulledTagTombstoneDeletesAPositionLeftWithoutMoves() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))

    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))

    database.getPosition(destination) shouldBe null
    database.getPosition(origin) shouldBe null
  }

  @Test
  fun aPulledManualHoldTombstoneDeletesAPositionLeftWithoutMoves() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER))

    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))

    database.getPosition(destination) shouldBe null
    database.getPosition(origin) shouldBe null
  }

  @Test
  fun aNodeTombstonePulledBeforeTheTagTombstoneLeavesNoOrphan() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))
    applier.applyNode(node(destination, deleted = true, seq = 2L))

    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))

    database.getPosition(destination) shouldBe null
  }

  @Test
  fun aPositionWithAnotherLiveMoveIsNotPruned() = runTest {
    val (database, applier) = withBothNodes()
    val third = AFTER_E4_E5_NF3_NC6
    applier.applyNode(node(third))
    applier.applyHold(
      edge(marking = MoveMarking.TO_REMEMBER).copy(destination = third, move = "Nf3"),
    )
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))

    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))

    database.getPosition(origin) shouldNotBe null
    database.getPosition(destination) shouldBe null
  }

  @Test
  fun theStartPositionIsNeverPruned() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))
    val start = PositionKey.START_POSITION
    applier.applyNode(node(start))
    applier.applyNode(node(destination))
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER).copy(origin = start))

    applier.applyTag(
      tag("a", marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L).copy(origin = start),
    )

    database.getPosition(PositionKey.START_POSITION) shouldNotBe null
  }

  @Test
  fun aPulledNodeTombstoneKeepsAPositionAManualHoldStillReaches() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER))
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER))
    applier.applyTag(tag("a", marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))

    applier.applyNode(node(destination, deleted = true, seq = 2L))

    database.getPosition(destination) shouldNotBe null
    database.getPosition(destination)!!.cardState.reps shouldBe 0
    database.move() shouldNotBe null
  }

  @Test
  fun aPulledTombstoneOfAnUnknownPositionIsStoredDeleted() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))

    applier.applyNode(node(destination, deleted = true))

    database.getPositionIncludingDeleted(destination)!!.isDeleted shouldBe true
  }

  @Test
  fun aPulledNodeTombstoneWithNoMoveLeftStaysDeleted() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER))
    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER, deleted = true, seq = 2L))

    applier.applyNode(node(destination, deleted = true, seq = 3L))

    database.getPosition(destination) shouldBe null
    database.move() shouldBe null
  }

  @Test
  fun aHoldPulledBeforeItsPositionsCreatesTheMoveWhenThePositionsArrive() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))

    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER))
    applier.applyNode(node(origin))
    applier.applyNode(node(destination))

    database.move()!!.marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun aDeletedPositionStaysDeletedWhenTheOtherEndpointOfItsHoldArrives() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val applier = testSyncApplier(database, CoroutineScope(Dispatchers.Unconfined))
    applier.applyNode(node(origin))
    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER))

    testTreeStore(database).deleteNode(origin)
    applier.applyNode(node(destination))

    database.getPosition(origin) shouldBe null
  }

  @Test
  fun aPulledTagLeavesTheHoldStampAsItIs() = runTest {
    val (database, applier) = withBothNodes()
    applier.applyHold(edge(marking = MoveMarking.TO_REMEMBER, seq = 5L))

    applier.applyTag(tag("r", marking = MoveMarking.TO_COUNTER))

    val hold = database.getHoldIncludingDeleted(origin, destination)!!
    hold.deviceSeq shouldBe DeviceSeq(5L)
    hold.updatedAt shouldBe now
  }
}
