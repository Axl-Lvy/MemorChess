package proj.memorchess.axl.core.graph

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TaggedEdge
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3

/** Which moves and positions [HolderCleanup] plans to delete once holds are gone. */
class TestHolderCleanup {

  private val start = PositionKey.START_POSITION
  private val posA = AFTER_E4
  private val posB = AFTER_E4_E5
  private val posC = AFTER_E4_E5_NF3

  private val e4 = TaggedEdge(start, posB, "e4")
  private val d4 = TaggedEdge(start, posA, "d4")
  private val nf3 = TaggedEdge(posA, posB, "Nf3")
  private val e5 = TaggedEdge(posB, posC, "e5")

  private fun TaggedEdge.installed(marking: MoveMarking, fromDepth: Int) =
    InstalledMove(origin, move, destination, marking, fromDepth)

  @Test
  fun aMoveOnlyTheRepertoireHoldsIsDeleted() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))
    val tag = database.getTags(start, posB).single()
    database.insertTag(tag.copy(isDeleted = true, deviceSeq = DeviceSeq(tag.deviceSeq.value + 1)))

    val plan = HolderCleanup(database).plan(listOf(e4))

    plan.moves.map { it.move } shouldBe listOf("e4")
    plan.positions shouldBe listOf(posB)
  }

  @Test
  fun aManuallyHeldMoveIsKept() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(start, "e4", posB, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))

    val plan = HolderCleanup(database).plan(listOf(e4), HoldOverlay("x", setOf(e4), emptySet()))

    plan shouldBe CleanupPlan(emptyList(), emptyList())
  }

  @Test
  fun aMoveAnotherInstallHoldsIsKeptWithItsMarking() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))
    store.install("y", listOf(e4.installed(MoveMarking.TO_COUNTER, 0)))

    val plan = HolderCleanup(database).plan(listOf(e4), HoldOverlay("x", setOf(e4), emptySet()))

    plan.moves shouldBe emptyList()
    plan.positions shouldBe emptyList()
    plan.remarked.map { it.move to it.marking } shouldBe listOf("e4" to MoveMarking.TO_COUNTER)
  }

  @Test
  fun theCascadeDeletesEveryHolderBeyondAnOrphanedPosition() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install(
      "x",
      listOf(e4.installed(MoveMarking.TO_REMEMBER, 0), e5.installed(MoveMarking.TO_REMEMBER, 1)),
    )
    store.addMove(posB, "e5", posC, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)

    val plan =
      HolderCleanup(database).plan(listOf(e4, e5), HoldOverlay("x", setOf(e4, e5), emptySet()))

    plan.moves.map { it.move } shouldBe listOf("e4", "e5")
    plan.positions shouldBe listOf(posB, posC)
  }

  @Test
  fun aPositionStillReachedByAnotherMoveIsKept() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install(
      "x",
      listOf(e4.installed(MoveMarking.TO_REMEMBER, 0), e5.installed(MoveMarking.TO_REMEMBER, 1)),
    )
    store.install(
      "y",
      listOf(d4.installed(MoveMarking.TO_REMEMBER, 0), nf3.installed(MoveMarking.TO_REMEMBER, 1)),
    )

    val plan = HolderCleanup(database).plan(listOf(e4), HoldOverlay("x", setOf(e4), emptySet()))

    plan.moves.map { it.move } shouldBe listOf("e4")
    plan.positions shouldBe emptyList()
  }

  @Test
  fun anAddedMoveKeepsItsDestinationAlive() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install(
      "x",
      listOf(e4.installed(MoveMarking.TO_REMEMBER, 0), e5.installed(MoveMarking.TO_REMEMBER, 1)),
    )

    val plan =
      HolderCleanup(database).plan(listOf(e4), HoldOverlay("x", setOf(e4), setOf(d4, nf3, e5)))

    plan.moves.map { it.move } shouldBe listOf("e4")
    plan.positions shouldBe emptyList()
  }

  @Test
  fun theStartPositionIsNeverDeleted() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))

    val plan = HolderCleanup(database).plan(listOf(e4), HoldOverlay("x", setOf(e4), emptySet()))

    plan.positions shouldBe listOf(posB)
  }

  @Test
  fun anEmptyCandidateListPlansNothing() = runTest {
    val plan = HolderCleanup(TestDatabases.empty()).plan(emptyList())

    plan shouldBe CleanupPlan(emptyList(), emptyList())
  }

  @Test
  fun aCandidateWithNoLiveStoredMoveIsSkipped() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))
    store.deleteMove(start, "e4")
    val unknownOrigin = TaggedEdge(posC, posA, "Kf2")
    val unknownMove = TaggedEdge(start, posA, "d4")

    val plan = HolderCleanup(database).plan(listOf(e4, unknownOrigin, unknownMove))

    plan shouldBe CleanupPlan(emptyList(), emptyList())
  }

  @Test
  fun aCandidateNamingAnotherDestinationIsSkipped() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))

    val plan =
      HolderCleanup(database)
        .plan(listOf(TaggedEdge(start, posA, "e4")), HoldOverlay("x", setOf(e4), emptySet()))

    plan shouldBe CleanupPlan(emptyList(), emptyList())
  }
}
