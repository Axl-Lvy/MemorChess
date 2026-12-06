package proj.memorchess.axl.core.data

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.graph.GraphSerializer
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.testpositions.TestPositions

/**
 * Storage behavior every disk backed [DatabaseQueryManager] owes for position keys. Each backend
 * runs it through a subclass.
 */
abstract class PositionKeyStorageContract {

  /** A manager over an empty store. */
  protected abstract suspend fun freshManager(): DatabaseQueryManager

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private val line = listOf("e4", "d5", "e5", "f5")

  /** Start position then the keys after each move of [line]; the last carries en passant. */
  private val lineKeys: List<PositionKey> = run {
    val engine = GameEngine()
    listOf(engine.toPositionKey()) +
      line.map {
        engine.playSanMove(it)
        engine.toPositionKey()
      }
  }

  /** Real keys off [line], each with a castling, promotion or king move state. */
  private val otherKeys =
    listOf(TestPositions.CASTLED, TestPositions.PROMOTED, TestPositions.KING_MOVED)

  private fun node(key: PositionKey, previous: List<DataMove>, next: List<DataMove>) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(previous, next),
      cardState = CardState(now, null, null, 0.0, 0.0, 0, 0),
      updatedAt = now,
      createdAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private fun lineNodes(): List<DataNode> {
    val moves =
      line.indices.map { i ->
        DataMove(
          lineKeys[i],
          lineKeys[i + 1],
          line[i],
          marking = MoveMarking.TO_REMEMBER,
          createdAt = now,
        )
      }
    return lineKeys.indices.map { i ->
      node(lineKeys[i], listOfNotNull(moves.getOrNull(i - 1)), listOfNotNull(moves.getOrNull(i)))
    }
  }

  private fun otherNodes() = otherKeys.map { node(it, emptyList(), emptyList()) }

  private suspend fun DatabaseQueryManager.drainPages(limit: Int): List<DataNode> {
    val nodes = mutableListOf<DataNode>()
    var cursor: PositionKey? = null
    do {
      val page = getNodesPage(cursor, limit)
      nodes += page.nodes
      cursor = page.nextCursor
    } while (cursor != null)
    return nodes
  }

  @Test
  fun realPositionsWithEdgesRoundTrip() = runTest {
    val db = freshManager()
    val nodes = lineNodes()

    db.insertNodes(*nodes.toTypedArray())

    lineKeys.last().toFen().endsWith(" f6") shouldBe true
    for (node in nodes) db.getPosition(node.positionKey) shouldBe node
  }

  @Test
  fun realPositionTagsRoundTrip() = runTest {
    val db = freshManager()
    val tag =
      DataEdgeRepertoireTag(
        lineKeys[1],
        lineKeys[2],
        "rep",
        "d5",
        marking = MoveMarking.TO_REMEMBER,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    db.insertTag(tag)

    db.getTags(lineKeys[1], lineKeys[2]) shouldBe listOf(tag)
    db.getTagsTouching(lineKeys[2]) shouldBe listOf(tag)
  }

  @Test
  fun pagingCrossesBoundaryInEncodedOrder() = runTest {
    val db = freshManager()
    val nodes = lineNodes() + otherNodes()
    db.insertNodes(*nodes.toTypedArray())

    val paged = db.drainPages(limit = 3).map { it.positionKey }

    paged shouldBe nodes.map { it.positionKey }.sortedWith(PositionKey.ORDER)
  }

  @Test
  fun streamedExportMatchesEagerSerialize() = runTest {
    val db = freshManager()
    val nodes = lineNodes() + otherNodes()
    db.insertNodes(*nodes.toTypedArray())

    val streamed = GraphSerializer.serializeStreaming(3) { c, l -> db.getNodesPage(c, l) }

    streamed shouldBe GraphSerializer.serialize(nodes)
  }

  @Test
  fun outboxRoundTripsRealPositions() = runTest {
    val db = freshManager()
    db.insertNodes(*lineNodes().toTypedArray())
    db.insertTag(
      DataEdgeRepertoireTag(
        lineKeys[1],
        lineKeys[2],
        "rep",
        "d5",
        marking = MoveMarking.TO_REMEMBER,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    db.deletePosition(
      lineKeys.last(),
      originDevice = DeviceId("d"),
      deviceSeq = DeviceSeq(2L),
      updatedAt = now,
    )

    db.getOutbox().map { it.key }.toSet() shouldBe
      lineKeys.map { DirtyKey.NodeKey(it) }.toSet() +
        DirtyKey.TagKey(lineKeys[1], lineKeys[2], "rep") +
        DirtyKey.EdgeKey(lineKeys[3], lineKeys[4])
  }

  /** One key of every kind. */
  private fun everyKind(): List<DirtyKey> =
    listOf(
      DirtyKey.TagKey(lineKeys[1], otherKeys[0], "rep"),
      DirtyKey.NodeKey(otherKeys[1]),
      DirtyKey.EdgeKey(lineKeys[0], lineKeys[1]),
      DirtyKey.SettingKey("appTheme"),
      DirtyKey.RepertoireKey("rep"),
    )

  @Test
  fun outboxRoundTripsEveryKind() = runTest {
    val db = freshManager()
    val keys = everyKind()

    keys.forEach { db.markDirty(it, DeviceSeq(1L)) }

    db.getOutbox().map { it.key } shouldContainExactlyInAnyOrder keys
  }

  @Test
  fun outboxKeepsTheHigherSeqForEveryKind() = runTest {
    val db = freshManager()
    val keys = everyKind()

    keys.forEach { db.markDirty(it, DeviceSeq(2L)) }
    keys.forEach { db.markDirty(it, DeviceSeq(1L)) }

    db.getOutbox() shouldContainExactlyInAnyOrder keys.map { OutboxEntry(it, DeviceSeq(2L)) }
  }

  @Test
  fun outboxListsKindsInSeqOrder() = runTest {
    val db = freshManager()
    val keys = everyKind()

    keys.forEachIndexed { i, key -> db.markDirty(key, DeviceSeq(i + 1L)) }

    db.getOutbox() shouldBe keys.mapIndexed { i, key -> OutboxEntry(key, DeviceSeq(i + 1L)) }
  }

  @Test
  fun clearDirtySparesANewerMarkForEveryKind() = runTest {
    val db = freshManager()
    val keys = everyKind()
    keys.forEach { db.markDirty(it, DeviceSeq(1L)) }
    val read = db.getOutbox()

    keys.forEach { db.markDirty(it, DeviceSeq(2L)) }
    db.clearDirty(read)

    db.getOutbox() shouldContainExactlyInAnyOrder keys.map { OutboxEntry(it, DeviceSeq(2L)) }
  }

  @Test
  fun clearDirtyRemovesEveryKind() = runTest {
    val db = freshManager()
    everyKind().forEach { db.markDirty(it, DeviceSeq(1L)) }

    db.clearDirty(db.getOutbox())

    db.getOutbox() shouldBe emptyList()
  }
}
