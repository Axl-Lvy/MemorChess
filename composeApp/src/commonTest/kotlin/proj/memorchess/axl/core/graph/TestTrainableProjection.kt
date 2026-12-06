package proj.memorchess.axl.core.graph

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testNodeCache
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_D5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4

/** Unit tests for [TrainableProjection]'s recompute and clear. */
class TestTrainableProjection {

  private val start = PositionKey.START_POSITION
  private val destination = AFTER_E4

  /** Trainable positions counted for `italian-game`. */
  private suspend fun trainableCount(database: DatabaseQueryManager): Int =
    database.getRepertoireMasterySnapshots(listOf("italian-game"))["italian-game"]?.totalCount ?: 0

  /** A persisted graph whose single edge to remember is tagged with `italian-game`. */
  private suspend fun taggedGraph(database: DatabaseQueryManager) {
    val store = testTreeStore(database)
    val tagStore = testRepertoireTagStore(database)
    tagStore.register("italian-game", "Italian Game", RepertoireColor.WHITE)
    store.addMove(
      from = start,
      move = "e4",
      to = destination,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    tagStore.tag(start, destination, "italian-game")
  }

  @Test
  fun recomputeCollectsTheRepertoiresOfLiveTaggedEdgesToRemember() = runTest {
    val database = TestDatabases.empty()
    taggedGraph(database)
    val projection = TrainableProjection(database, testNodeCache(database))
    projection.clear(start)
    trainableCount(database) shouldBe 0

    projection.recompute(start)

    trainableCount(database) shouldBe 1
  }

  @Test
  fun recomputeIsANoOpForAnUnresolvableOrigin() = runTest {
    val database = TestDatabases.empty()
    taggedGraph(database)
    val projection = TrainableProjection(database, testNodeCache(database))

    projection.recompute(AFTER_D4_D5)

    trainableCount(database) shouldBe 1
  }

  @Test
  fun clearEmptiesTheProjectionForAPosition() = runTest {
    val database = TestDatabases.empty()
    taggedGraph(database)
    val projection = TrainableProjection(database, testNodeCache(database))

    projection.clear(start)

    trainableCount(database) shouldBe 0
  }
}
