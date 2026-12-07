package proj.memorchess.axl.core.graph

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.START

/**
 * Unit tests for [Prefetcher]'s fan out policy. An [UnconfinedTestDispatcher] scope makes each warm
 * run to completion inside [Prefetcher.warmNeighbors], so the loads it fired are observable as soon
 * as it returns.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TestPrefetcher {

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private fun edge(from: PositionKey, san: String, to: PositionKey) =
    Edge(
      from = from,
      move = san,
      to = to,
      marking = MoveMarking.TO_REMEMBER,
      createdAt = now,
    )

  private fun emptyRow(positionKey: PositionKey) =
    DataNode(
      positionKey,
      PreviousAndNextMoves(),
      CardStateFactory.new(),
      0,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  @Test
  fun everyDistinctNeighborIsWarmedExactlyOnce() = runTest {
    val requested = mutableListOf<PositionKey>()
    val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
    val cache =
      NodeCache(
        { positionKey ->
          requested += positionKey
          emptyRow(positionKey)
        },
        scope,
      )
    val self = START
    val child = AFTER_E4
    val parent = AFTER_D4
    val node =
      Node(
        positionKey = self,
        outgoing = mapOf("e4" to edge(self, "e4", child), "d4" to edge(self, "d4", child)),
        incoming = mapOf("c4" to edge(parent, "c4", self)),
        depth = 1,
      )

    Prefetcher(cache, scope).warmNeighbors(node)

    // child appears on two outgoing edges but is warmed once, and the node itself is never warmed.
    requested.map { it.toFen() }.sorted() shouldBe listOf(child.toFen(), parent.toFen()).sorted()
  }

  @Test
  fun theNodeItselfIsExcluded() = runTest {
    val requested = mutableListOf<PositionKey>()
    val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
    val cache =
      NodeCache(
        { positionKey ->
          requested += positionKey
          emptyRow(positionKey)
        },
        scope,
      )
    val self = START
    val node = Node(positionKey = self, outgoing = mapOf("e4" to edge(self, "e4", self)), depth = 0)

    Prefetcher(cache, scope).warmNeighbors(node)

    requested shouldBe emptyList()
  }

  @Test
  fun prefetchNeverRecurses() = runTest {
    val requested = mutableListOf<PositionKey>()
    val self = START
    val child = AFTER_E4
    val grandchild = AFTER_E4_E5
    val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
    val cache =
      NodeCache(
        { positionKey ->
          requested += positionKey
          if (positionKey == child) {
            DataNode(
              child,
              PreviousAndNextMoves(
                emptyList(),
                listOf(DataMove(child, grandchild, "e5", marking = MoveMarking.TO_REMEMBER)),
              ),
              CardStateFactory.new(),
              1,
              originDevice = TEST_DEVICE,
              deviceSeq = DeviceSeq(1L),
            )
          } else {
            emptyRow(positionKey)
          }
        },
        scope,
      )
    val node =
      Node(positionKey = self, outgoing = mapOf("e4" to edge(self, "e4", child)), depth = 0)

    Prefetcher(cache, scope).warmNeighbors(node)

    // One ply only: the child was warmed, its own child was not.
    requested shouldBe listOf(child)
  }
}
