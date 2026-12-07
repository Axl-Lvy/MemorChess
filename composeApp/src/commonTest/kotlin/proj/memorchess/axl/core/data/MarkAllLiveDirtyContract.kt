package proj.memorchess.axl.core.data

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.START

/**
 * How every [DatabaseQueryManager] queues its whole live state for push. Each backend runs it
 * through a subclass.
 */
abstract class MarkAllLiveDirtyContract {

  /** A manager over an empty store. */
  protected abstract suspend fun freshManager(): DatabaseQueryManager

  private val now = Instant.fromEpochSeconds(1_000)

  private fun node(key: PositionKey, isDeleted: Boolean = false) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(emptyList(), emptyList()),
      cardState = CardState(now, null, null, 0.0, 0.0, 0, 0),
      isDeleted = isDeleted,
      updatedAt = now,
      createdAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private fun hold(destination: PositionKey, move: String, isDeleted: Boolean = false) =
    DataManualHold(
      origin = START,
      destination = destination,
      move = move,
      marking = MoveMarking.TO_REMEMBER,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private fun repertoire(id: String, isDeleted: Boolean = false) =
    DataRepertoire(
      id = id,
      name = id,
      color = null,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private fun tag(destination: PositionKey, move: String, isDeleted: Boolean = false) =
    DataEdgeRepertoireTag(
      origin = START,
      destination = destination,
      repertoireId = "italian",
      move = move,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  /** Writes one live and one deleted row of every synced kind, with an empty outbox. */
  private suspend fun DatabaseQueryManager.storeLiveAndDeletedRows() {
    applyRemoteNode(node(START))
    applyRemoteNode(node(AFTER_E4))
    applyRemoteNode(node(AFTER_D4, isDeleted = true))
    applyRemoteHold(hold(AFTER_E4, "e4"))
    applyRemoteHold(hold(AFTER_D4, "d4", isDeleted = true))
    applyRemoteRepertoire(repertoire("italian"))
    applyRemoteRepertoire(repertoire("london", isDeleted = true))
    applyRemoteTag(tag(AFTER_E4, "e4"))
    applyRemoteTag(tag(AFTER_C4, "c4", isDeleted = true))
  }

  @Test
  fun `markAllLiveDirty queues every live row kind and no tombstone`() = runTest {
    val manager = freshManager()
    manager.storeLiveAndDeletedRows()

    manager.markAllLiveDirty(DeviceSeq(9L))

    manager.getOutbox() shouldContainExactlyInAnyOrder
      listOf(
        OutboxEntry(DirtyKey.NodeKey(START), DeviceSeq(9L)),
        OutboxEntry(DirtyKey.NodeKey(AFTER_E4), DeviceSeq(9L)),
        OutboxEntry(DirtyKey.EdgeKey(START, AFTER_E4), DeviceSeq(9L)),
        OutboxEntry(DirtyKey.RepertoireKey("italian"), DeviceSeq(9L)),
        OutboxEntry(DirtyKey.TagKey(START, AFTER_E4, "italian"), DeviceSeq(9L)),
      )
  }

  @Test
  fun `markAllLiveDirty keeps the higher stored device seq`() = runTest {
    val manager = freshManager()
    manager.applyRemoteNode(node(START))
    manager.applyRemoteNode(node(AFTER_E4))
    manager.markDirty(DirtyKey.NodeKey(START), DeviceSeq(50L))

    manager.markAllLiveDirty(DeviceSeq(5L))

    manager.getOutbox() shouldContainExactlyInAnyOrder
      listOf(
        OutboxEntry(DirtyKey.NodeKey(START), DeviceSeq(50L)),
        OutboxEntry(DirtyKey.NodeKey(AFTER_E4), DeviceSeq(5L)),
      )
  }

  @Test
  fun `markAllLiveDirty on an empty store queues nothing`() = runTest {
    val manager = freshManager()

    manager.markAllLiveDirty(DeviceSeq(1L))

    manager.getOutbox() shouldContainExactlyInAnyOrder emptyList()
  }
}
