package proj.memorchess.axl.core.graph

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.NodesPage
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.WriteStamp
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testStamp
import proj.memorchess.axl.testpositions.TestPositions
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.START

class TestGraphSerializer {

  private val startPos = START
  private val posAfterE4 = AFTER_E4
  private val posAfterD4 = AFTER_D4
  private val posAfterE4E5 = AFTER_E4_E5

  private val instant1 = Instant.parse("2026-01-01T00:00:00Z")
  private val instant2 = Instant.parse("2026-01-02T10:30:00Z")
  private val instant3 = Instant.parse("2026-01-05T00:00:00Z")

  private fun cardState(due: Instant, lastReview: Instant? = null): CardState =
    CardState(
      dueDate = due,
      lastReview = lastReview,
      firstReview = lastReview,
      stability = 0.0,
      difficulty = 0.0,
      reps = 0,
      lapses = 0,
    )

  @Test
  fun emptyGraphRoundTrip() {
    val result =
      GraphSerializer.parse(GraphSerializer.serialize(emptyList())).toDataNodes { testStamp() }

    result shouldHaveSize 0
  }

  @Test
  fun singleNodeNoEdges() {
    val state = cardState(instant3, instant1)
    val node =
      DataNode(
        positionKey = startPos,
        previousAndNextMoves = PreviousAndNextMoves(),
        cardState = state,
        depth = 0,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    val result =
      GraphSerializer.parse(GraphSerializer.serialize(listOf(node))).toDataNodes { testStamp() }

    result shouldHaveSize 1
    result[0].positionKey shouldBe startPos
    result[0].depth shouldBe 0
    result[0].cardState shouldBe state
    result[0].previousAndNextMoves.nextMoves.size shouldBe 0
    result[0].previousAndNextMoves.previousMoves.size shouldBe 0
  }

  @Test
  fun toDataNodesStampsEveryNodeFromTheStampSource() {
    val move = DataMove(startPos, posAfterE4, "e4", isGood = true)
    val nodes =
      listOf(
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(move)),
          cardState = cardState(instant1, instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = DeviceId("file-device"),
          deviceSeq = DeviceSeq(500L),
        ),
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(move), emptyList()),
          cardState = cardState(instant3, instant1),
          depth = 1,
          updatedAt = instant2,
          originDevice = DeviceId("file-device"),
          deviceSeq = DeviceSeq(501L),
        ),
      )
    var issued = 0L
    val issuedStamps = mutableListOf<WriteStamp>()

    val result =
      GraphSerializer.parse(GraphSerializer.serialize(nodes)).toDataNodes {
        WriteStamp(TEST_DEVICE, DeviceSeq(++issued)).also { issuedStamps += it }
      }

    result.map { it.originDevice }.toSet() shouldBe setOf(TEST_DEVICE)
    val nodeSeqs = result.map { it.deviceSeq }
    nodeSeqs.toSet() shouldHaveSize 2
    issuedStamps.map { it.deviceSeq }.containsAll(nodeSeqs) shouldBe true
  }

  @Test
  fun holdsGivesAnEdgeOneHoldWithAFreshStamp() {
    val move = DataMove(startPos, posAfterE4, "e4", isGood = true)
    val nodes =
      listOf(
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(move)),
          cardState = cardState(instant1, instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(move), emptyList()),
          cardState = cardState(instant3, instant1),
          depth = 1,
          updatedAt = instant2,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )
    var issued = 0L
    val issuedStamps = mutableListOf<WriteStamp>()

    val holds =
      GraphSerializer.parse(GraphSerializer.serialize(nodes)).holds {
        WriteStamp(TEST_DEVICE, DeviceSeq(++issued)).also { issuedStamps += it }
      }

    val hold = holds.single()
    issuedStamps shouldBe listOf(WriteStamp(hold.originDevice, hold.deviceSeq))
    hold.isGood shouldBe true
    hold.isDeleted shouldBe false
  }

  @Test
  fun twoNodesWithOneEdge() {
    val move = DataMove(startPos, posAfterE4, "e4", isGood = true)
    val startNode =
      DataNode(
        positionKey = startPos,
        previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(move)),
        cardState = cardState(instant1, instant1),
        depth = 0,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    val e4Node =
      DataNode(
        positionKey = posAfterE4,
        previousAndNextMoves = PreviousAndNextMoves(listOf(move), emptyList()),
        cardState = cardState(instant3, instant1),
        depth = 1,
        updatedAt = instant2,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    val result =
      GraphSerializer.parse(GraphSerializer.serialize(listOf(startNode, e4Node))).toDataNodes {
        testStamp()
      }

    result shouldHaveSize 2
    val resultStart = result.first { it.positionKey == startPos }
    val resultE4 = result.first { it.positionKey == posAfterE4 }
    resultStart.previousAndNextMoves.nextMoves.size shouldBe 1
    resultStart.previousAndNextMoves.nextMoves["e4"]!!.destination shouldBe posAfterE4
    resultE4.previousAndNextMoves.previousMoves.size shouldBe 1
    resultE4.previousAndNextMoves.previousMoves["e4"]!!.origin shouldBe startPos
  }

  @Test
  fun isGoodVariationsRoundTrip() {
    val goodMove = DataMove(startPos, posAfterE4, "e4", isGood = true)
    val badMove = DataMove(startPos, posAfterD4, "d4", isGood = false)
    val unknownMove = DataMove(startPos, posAfterE4E5, "Nf3", isGood = null)
    val startNode =
      DataNode(
        positionKey = startPos,
        previousAndNextMoves =
          PreviousAndNextMoves(emptyList(), listOf(goodMove, badMove, unknownMove)),
        cardState = cardState(instant1),
        depth = 0,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    val nodes =
      listOf(
        startNode,
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(goodMove), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterD4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(badMove), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4E5,
          previousAndNextMoves = PreviousAndNextMoves(listOf(unknownMove), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )

    val result = GraphSerializer.parse(GraphSerializer.serialize(nodes)).toDataNodes { testStamp() }

    val resultStart = result.first { it.positionKey == startPos }
    resultStart.previousAndNextMoves.nextMoves["e4"]!!.isGood shouldBe true
    resultStart.previousAndNextMoves.nextMoves["d4"]!!.isGood shouldBe false
    resultStart.previousAndNextMoves.nextMoves["Nf3"]!!.isGood shouldBe null
  }

  @Test
  fun determinismDifferentInsertionOrders() {
    val move = DataMove(startPos, posAfterE4, "e4", isGood = true)
    val nodeA =
      DataNode(
        positionKey = startPos,
        previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(move)),
        cardState = cardState(instant1),
        depth = 0,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    val nodeB =
      DataNode(
        positionKey = posAfterE4,
        previousAndNextMoves = PreviousAndNextMoves(listOf(move), emptyList()),
        cardState = cardState(instant1),
        depth = 1,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    val output1 = GraphSerializer.serialize(listOf(nodeA, nodeB))
    val output2 = GraphSerializer.serialize(listOf(nodeB, nodeA))

    output1 shouldBe output2
  }

  @Test
  fun deletedNodesExcluded() {
    val node =
      DataNode(
        positionKey = startPos,
        previousAndNextMoves = PreviousAndNextMoves(),
        cardState = cardState(instant1),
        depth = 0,
        updatedAt = instant1,
        isDeleted = true,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    val serialized = GraphSerializer.serialize(listOf(node))
    val result = GraphSerializer.parse(serialized).toDataNodes { testStamp() }

    result shouldHaveSize 0
  }

  @Test
  fun deletedMovesExcluded() {
    val deletedMove =
      DataMove(
        startPos,
        posAfterE4,
        "e4",
        isGood = true,
        isDeleted = true,
      )
    val nodes =
      listOf(
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(deletedMove)),
          cardState = cardState(instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(deletedMove), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )

    val result = GraphSerializer.parse(GraphSerializer.serialize(nodes)).toDataNodes { testStamp() }

    val resultStart = result.first { it.positionKey == startPos }
    resultStart.previousAndNextMoves.nextMoves.size shouldBe 0
  }

  @Test
  fun complexGraphWithBranchingAndConvergence() {
    val moveE4 = DataMove(startPos, posAfterE4, "e4", isGood = true)
    val moveD4 = DataMove(startPos, posAfterD4, "d4", isGood = true)
    val moveE5 =
      DataMove(
        posAfterE4,
        posAfterE4E5,
        "e5",
        isGood = true,
      )
    val nodes =
      listOf(
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(moveE4, moveD4)),
          cardState = cardState(instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(moveE4), listOf(moveE5)),
          cardState = cardState(instant3, instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterD4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(moveD4), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4E5,
          previousAndNextMoves = PreviousAndNextMoves(listOf(moveE5), emptyList()),
          cardState = cardState(instant3, instant1),
          depth = 2,
          updatedAt = instant2,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )

    val result = GraphSerializer.parse(GraphSerializer.serialize(nodes)).toDataNodes { testStamp() }

    result shouldHaveSize 4
    val resultStart = result.first { it.positionKey == startPos }
    resultStart.previousAndNextMoves.nextMoves.size shouldBe 2
    val resultE4 = result.first { it.positionKey == posAfterE4 }
    resultE4.previousAndNextMoves.previousMoves.size shouldBe 1
    resultE4.previousAndNextMoves.nextMoves.size shouldBe 1
    val resultE4E5 = result.first { it.positionKey == posAfterE4E5 }
    resultE4E5.depth shouldBe 2
  }

  @Test
  fun cardStateAndDepthSurviveRoundTrip() {
    // Non-default phase and step so the round trip would catch a dropped column: a card mid
    // relearning must not silently reset to NEW/0 on export then import.
    val state =
      CardState(
        dueDate = instant3,
        lastReview = instant2,
        firstReview = instant1,
        stability = 12.5,
        difficulty = 6.25,
        reps = 4,
        lapses = 1,
        phase = CardPhase.RELEARNING,
        step = 1,
      )
    val node =
      DataNode(
        positionKey = startPos,
        previousAndNextMoves = PreviousAndNextMoves(),
        cardState = state,
        depth = 7,
        updatedAt = instant2,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    val result =
      GraphSerializer.parse(GraphSerializer.serialize(listOf(node))).toDataNodes { testStamp() }

    result[0].cardState shouldBe state
    result[0].depth shouldBe 7
    result[0].updatedAt shouldBe instant2
  }

  @Test
  fun nullFirstReviewSurvivesRoundTrip() {
    // A brand new card has a null firstReview; the round trip must keep it null rather than
    // inventing a date.
    val state = cardState(instant3, lastReview = null)
    val node =
      DataNode(
        positionKey = startPos,
        previousAndNextMoves = PreviousAndNextMoves(),
        cardState = state,
        depth = 0,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    val result =
      GraphSerializer.parse(GraphSerializer.serialize(listOf(node))).toDataNodes { testStamp() }

    result[0].cardState.firstReview shouldBe null
    result[0].cardState shouldBe state
  }

  @Test
  fun everyCardPhaseSurvivesRoundTrip() {
    for (phase in CardPhase.entries) {
      val state =
        CardState(
          dueDate = instant3,
          lastReview = instant2,
          firstReview = instant1,
          stability = 1.0,
          difficulty = 5.0,
          reps = 1,
          lapses = 0,
          phase = phase,
          step = 0,
        )
      val node =
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(),
          cardState = state,
          depth = 0,
          updatedAt = instant2,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        )

      val result =
        GraphSerializer.parse(GraphSerializer.serialize(listOf(node))).toDataNodes { testStamp() }

      result[0].cardState.phase shouldBe phase
    }
  }

  @Test
  fun edgeCreatedAtSurvivesRoundTrip() {
    // DataMove equality ignores timestamps, so the round trip is asserted on the field itself.
    val move =
      DataMove(
        startPos,
        posAfterE4,
        "e4",
        isGood = true,
        createdAt = instant1,
      )
    val nodes =
      listOf(
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(move)),
          cardState = cardState(instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(move), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )

    val result = GraphSerializer.parse(GraphSerializer.serialize(nodes)).toDataNodes { testStamp() }

    val resultStart = result.first { it.positionKey == startPos }
    resultStart.previousAndNextMoves.nextMoves["e4"]!!.createdAt shouldBe instant1
  }

  @Test
  fun invalidInputThrows() {
    shouldThrow<IllegalArgumentException> { GraphSerializer.parse("garbage") }
  }

  @Test
  fun missingBlankLineSeparatorThrows() {
    shouldThrow<IllegalArgumentException> { GraphSerializer.parse("single section only") }
  }

  @Test
  fun nodeLineWithWrongColumnCountThrows() {
    val input = versioned("1\tpos\t0\n\n")
    shouldThrow<IllegalArgumentException> { GraphSerializer.parse(input) }
  }

  @Test
  fun edgeLineWithWrongColumnCountThrows() {
    val input = versioned("${validNodeLine(1, startPos)}\n\n1\t2")
    shouldThrow<Exception> { GraphSerializer.parse(input) }
  }

  @Test
  fun edgeReferencingUnknownNodeThrows() {
    val input =
      versioned(
        "${validNodeLine(1, startPos)}\n\n" +
          "1\t99\te4\t+\t2026-01-01T00:00:00Z\t2026-01-01T00:00:00Z",
      )
    shouldThrow<IllegalArgumentException> { GraphSerializer.parse(input) }
  }

  @Test
  fun invalidIsGoodValueThrows() {
    val input =
      versioned(
        "${validNodeLine(1, startPos)}\n${validNodeLine(2, posAfterE4)}\n\n" +
          "1\t2\te4\tX\t2026-01-01T00:00:00Z\t2026-01-01T00:00:00Z",
      )
    shouldThrow<IllegalArgumentException> { GraphSerializer.parse(input) }
  }

  @Test
  fun serializedFileStartsWithItsVersion() {
    GraphSerializer.serialize(complexGraphNodes).lineSequence().first() shouldBe
      "memorchess-graph 2"
  }

  @Test
  fun fileWithoutAVersionIsRefused() {
    val oldFormatText = "${nodeLine(1, startPos.toFen())}\n\n"

    shouldThrow<IllegalArgumentException> { GraphSerializer.parse(oldFormatText) }
  }

  @Test
  fun fileWithAnotherVersionIsRefused() {
    val text = "memorchess-graph 3\n${validNodeLine(1, startPos)}\n\n"

    shouldThrow<IllegalArgumentException> { GraphSerializer.parse(text) }
  }

  @Test
  fun nodeKeyIsBase64() {
    val firstNodeLine = GraphSerializer.serialize(listOf(startNode())).lines()[1]

    firstNodeLine.split("\t")[1] shouldBe START.toBase64()
  }

  @Test
  fun corruptKeyIsRefused() {
    val input = versioned("${nodeLine(1, "%%%")}\n\n")

    shouldThrow<IllegalArgumentException> { GraphSerializer.parse(input) }.message shouldBe
      "'%%%' is not a valid position key"
  }

  @Test
  fun fenKeyIsRefused() {
    val input = versioned("${nodeLine(1, startPos.toFen())}\n\n")

    shouldThrow<IllegalArgumentException> { GraphSerializer.parse(input) }
  }

  private fun startNode(): DataNode =
    DataNode(
      positionKey = startPos,
      previousAndNextMoves = PreviousAndNextMoves(),
      cardState = cardState(instant1),
      depth = 0,
      updatedAt = instant1,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private fun versioned(body: String): String = "memorchess-graph 2\n$body"

  private fun validNodeLine(index: Int, positionKey: PositionKey): String =
    nodeLine(index, positionKey.toBase64())

  private fun nodeLine(index: Int, keyText: String): String =
    "$index\t$keyText\t0\t2026-01-01T00:00:00Z\tnull\t0.0\t0.0\t0\t0\tNEW\t0\t" +
      "2026-01-01T00:00:00Z\tnull"

  @Test
  fun emptyStringThrows() {
    shouldThrow<IllegalArgumentException> { GraphSerializer.parse("") }
  }

  /** A [DatabaseQueryManager.getNodesPage] stand-in over in-memory nodes, with the same cursor. */
  private fun pagedProducer(
    nodes: List<DataNode>,
  ): suspend (cursor: PositionKey?, limit: Int) -> NodesPage {
    val sorted =
      nodes.filter { !it.isDeleted }.sortedWith(compareBy(PositionKey.ORDER) { it.positionKey })
    return { cursor, limit ->
      val page =
        sorted
          .filter { cursor == null || PositionKey.ORDER.compare(it.positionKey, cursor) > 0 }
          .take(limit)
      val nextCursor = if (page.size == limit) page.last().positionKey else null
      NodesPage(page, nextCursor)
    }
  }

  private val complexGraphNodes: List<DataNode>
    get() {
      val moveE4 = DataMove(startPos, posAfterE4, "e4", isGood = true)
      val moveD4 = DataMove(startPos, posAfterD4, "d4", isGood = true)
      val moveE5 =
        DataMove(
          posAfterE4,
          posAfterE4E5,
          "e5",
          isGood = true,
        )
      return listOf(
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(moveE4, moveD4)),
          cardState = cardState(instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(moveE4), listOf(moveE5)),
          cardState = cardState(instant3, instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterD4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(moveD4), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4E5,
          previousAndNextMoves = PreviousAndNextMoves(listOf(moveE5), emptyList()),
          cardState = cardState(instant3, instant1),
          depth = 2,
          updatedAt = instant2,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )
    }

  @Test
  fun eagerSerializeOrdersNodesByEncodedKey() {
    val nodes = complexGraphNodes
    val byText = nodes.map { it.positionKey }.sortedBy { it.toFen() }
    val byEncoding = nodes.map { it.positionKey }.sortedWith(PositionKey.ORDER)
    (byText == byEncoding) shouldBe false

    val serialized = GraphSerializer.serialize(nodes)

    val keysInFile =
      serialized.substringBefore("\n\n").lines().drop(1).map {
        PositionKey.fromBase64OrNull(it.split("\t")[1])!!
      }
    keysInFile shouldBe byEncoding
  }

  @Test
  fun streamedExportIsByteIdenticalToEagerSerialize() = runTest {
    val nodes = complexGraphNodes
    val expected = GraphSerializer.serialize(nodes)

    // Page sizes: a split store, a single page, an exact divisor with a trailing empty page, and
    // a limit above the store size.
    for (pageSize in listOf(1, 2, nodes.size, nodes.size + 5)) {
      val streamed =
        GraphSerializer.serializeStreaming(pageSize, pageProducer = pagedProducer(nodes))
      streamed shouldBe expected
    }
  }

  @Test
  fun streamingMatchesFullSerializationAcrossPages() = runTest {
    val nodes =
      TestPositions.distinct(250).map {
        DataNode(
          positionKey = it,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), emptyList()),
          cardState = cardState(instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        )
      }
    val database = TestDatabases.empty()
    database.insertNodes(*nodes.toTypedArray())

    val streamed =
      GraphSerializer.serializeStreaming(7) { cursor, limit ->
        database.getNodesPage(cursor, limit)
      }

    streamed shouldBe GraphSerializer.serialize(nodes)
  }

  @Test
  fun streamedExportRoundTripsThroughDeserialize() = runTest {
    val nodes = complexGraphNodes

    val streamed = GraphSerializer.serializeStreaming(2, pageProducer = pagedProducer(nodes))
    val result = GraphSerializer.parse(streamed).toDataNodes { testStamp() }

    result shouldHaveSize 4
    val resultStart = result.first { it.positionKey == startPos }
    resultStart.previousAndNextMoves.nextMoves.size shouldBe 2
  }

  @Test
  fun streamedExportOfEmptyStoreIsByteIdentical() = runTest {
    val expected = GraphSerializer.serialize(emptyList())

    val streamed = GraphSerializer.serializeStreaming(3, pageProducer = pagedProducer(emptyList()))

    streamed shouldBe expected
  }

  @Test
  fun streamedExportExcludesDeletedNodesAndMoves() = runTest {
    val deletedMove =
      DataMove(
        startPos,
        posAfterE4,
        "e4",
        isGood = true,
        isDeleted = true,
      )
    val nodes =
      listOf(
        DataNode(
          positionKey = startPos,
          previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(deletedMove)),
          cardState = cardState(instant1),
          depth = 0,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
        DataNode(
          positionKey = posAfterE4,
          previousAndNextMoves = PreviousAndNextMoves(listOf(deletedMove), emptyList()),
          cardState = cardState(instant1),
          depth = 1,
          updatedAt = instant1,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )
    val expected = GraphSerializer.serialize(nodes)

    val streamed = GraphSerializer.serializeStreaming(1, pageProducer = pagedProducer(nodes))

    streamed shouldBe expected
  }

  @Test
  fun streamedExportRejectsNonPositivePageSize() = runTest {
    shouldThrow<IllegalArgumentException> {
      GraphSerializer.serializeStreaming(0, pageProducer = pagedProducer(complexGraphNodes))
    }
  }

  private fun e4Graph(): List<DataNode> {
    val e4 = DataMove(startPos, posAfterE4, "e4", isGood = true, createdAt = instant1)
    return listOf(
      DataNode(
        positionKey = startPos,
        previousAndNextMoves = PreviousAndNextMoves(emptyList(), listOf(e4)),
        cardState = cardState(instant3),
        depth = 0,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        positionKey = posAfterE4,
        previousAndNextMoves = PreviousAndNextMoves(listOf(e4), emptyList()),
        cardState = cardState(instant3),
        depth = 1,
        updatedAt = instant1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
  }

  @Test
  fun anExportedHeldEdgeCarriesTheHoldsUpdatedAt() = runTest {
    val hold =
      DataManualHold(startPos, posAfterE4, "e4", true, false, instant2, TEST_DEVICE, DeviceSeq(3L))

    val text =
      GraphSerializer.serializeStreaming(10, holdOf = { _, _ -> hold }) { _, _ ->
        NodesPage(e4Graph(), null)
      }

    GraphSerializer.parse(text).holds { testStamp() }.single().updatedAt shouldBe instant2
  }

  @Test
  fun anExportedUnheldEdgeCarriesItsCreatedAt() = runTest {
    val text = GraphSerializer.serializeStreaming(10) { _, _ -> NodesPage(e4Graph(), null) }

    GraphSerializer.parse(text).holds { testStamp() }.single().updatedAt shouldBe instant1
  }
}
