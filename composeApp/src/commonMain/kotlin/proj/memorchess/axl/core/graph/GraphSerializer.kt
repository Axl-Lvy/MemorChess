package proj.memorchess.axl.core.graph

import kotlin.time.Instant
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.NodesPage
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.WriteStamp
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState

/**
 * Serializes an opening graph to a deterministic, tab separated text format and back. The format is
 * a version line, then a node section and an edge section separated by a blank line.
 */
object GraphSerializer {

  private const val VERSION_LINE = "memorchess-graph 2"
  private const val TAB = "\t"
  private const val SECTION_SEPARATOR = "\n\n"
  private const val TO_REMEMBER_SYMBOL = "+"
  private const val TO_COUNTER_SYMBOL = "-"
  private const val UNCLASSIFIED_SYMBOL = "?"
  private const val NULL_TOKEN = "null"
  private const val NODE_FIELD_COUNT = 13
  private const val EDGE_FIELD_COUNT = 6

  /**
   * Serializes the live [nodes] to text. An edge records the `updatedAt` of the manual hold
   * [holdOf] gives for it, else its `createdAt`.
   */
  fun serialize(
    nodes: List<DataNode>,
    holdOf: (origin: PositionKey, destination: PositionKey) -> DataManualHold? = { _, _ -> null },
  ): String {
    val liveNodes = nodes.filter { !it.isDeleted }
    val sorted = liveNodes.sortedWith(compareBy(PositionKey.ORDER) { it.positionKey })
    val indexByKey = buildMap { sorted.forEachIndexed { i, node -> put(node.positionKey, i + 1) } }

    val nodeLines = sorted.mapIndexed { i, node -> nodeLine(i + 1, node) }

    val edges = buildList {
      for (node in sorted) {
        addEdgesOf(node, indexByKey[node.positionKey]!!, indexByKey) {
          holdOf(it.origin, it.destination)?.updatedAt ?: it.createdAt
        }
      }
    }
    val edgeLines = sortEdges(edges).map { it.toLine() }

    return VERSION_LINE +
      "\n" +
      nodeLines.joinToString("\n") +
      SECTION_SEPARATOR +
      edgeLines.joinToString("\n")
  }

  /**
   * Same output as [serialize], but reads the graph page by page so it never holds every row at
   * once. The output is byte identical because [PositionKey.ORDER] matches [serialize]'s sort, so
   * the page counter assigns the same indices.
   *
   * @param pageSize Maximum rows per page. Must be strictly positive.
   * @param holdOf The manual hold of an edge, as in [serialize].
   * @param pageProducer Bounded page source, typically
   *   [proj.memorchess.axl.core.data.DatabaseQueryManager.getNodesPage].
   * @throws IllegalArgumentException when [pageSize] is not strictly positive.
   */
  suspend fun serializeStreaming(
    pageSize: Int,
    holdOf: suspend (origin: PositionKey, destination: PositionKey) -> DataManualHold? = { _, _ ->
      null
    },
    pageProducer: suspend (cursor: PositionKey?, limit: Int) -> NodesPage,
  ): String {
    require(pageSize > 0) { "pageSize must be strictly positive, was $pageSize" }

    val nodeLines = StringBuilder()
    val indexByKey = mutableMapOf<PositionKey, Int>()
    var index = 0
    forEachPage(pageSize, pageProducer) { page ->
      for (node in page.nodes) {
        index += 1
        indexByKey[node.positionKey] = index
        if (nodeLines.isNotEmpty()) nodeLines.append("\n")
        nodeLines.append(nodeLine(index, node))
      }
    }

    val edges = mutableListOf<Edge>()
    forEachPage(pageSize, pageProducer) { page ->
      for (node in page.nodes) {
        val originIdx = indexByKey[node.positionKey] ?: continue
        edges.addEdgesOf(node, originIdx, indexByKey) {
          holdOf(it.origin, it.destination)?.updatedAt ?: it.createdAt
        }
      }
    }
    val edgeLines = sortEdges(edges).joinToString("\n") { it.toLine() }

    return "$VERSION_LINE\n$nodeLines$SECTION_SEPARATOR$edgeLines"
  }

  /** Calls [block] on every page, in order. */
  private suspend inline fun forEachPage(
    pageSize: Int,
    pageProducer: suspend (cursor: PositionKey?, limit: Int) -> NodesPage,
    block: (NodesPage) -> Unit,
  ) {
    var cursor: PositionKey? = null
    do {
      val page = pageProducer(cursor, pageSize)
      block(page)
      cursor = page.nextCursor
    } while (cursor != null)
  }

  /** The text line for [node] at the one based [index]. */
  private fun nodeLine(index: Int, node: DataNode): String {
    val card = node.cardState
    return listOf(
        index,
        node.positionKey.toBase64(),
        node.depth,
        card.dueDate,
        card.lastReview?.toString() ?: NULL_TOKEN,
        card.stability,
        card.difficulty,
        card.reps,
        card.lapses,
        card.phase.name,
        card.step,
        node.updatedAt,
        card.firstReview?.toString() ?: NULL_TOKEN,
      )
      .joinToString(TAB)
  }

  /** Appends the live outgoing edges of [node] whose destinations are serialized. */
  private inline fun MutableList<Edge>.addEdgesOf(
    node: DataNode,
    originIdx: Int,
    indexByKey: Map<PositionKey, Int>,
    updatedAtOf: (DataMove) -> Instant,
  ) {
    for (dataMove in node.previousAndNextMoves.nextMoves.values) {
      val destIdx = indexByKey[dataMove.destination] ?: continue
      add(
        Edge(
          originIdx,
          destIdx,
          dataMove.move,
          dataMove.marking,
          updatedAtOf(dataMove),
          dataMove.createdAt,
        ),
      )
    }
  }

  /** Orders edges by `(originIndex, destIndex, move)` for a deterministic edge section. */
  private fun sortEdges(edges: List<Edge>): List<Edge> =
    edges.sortedWith(compareBy({ it.originIndex }, { it.destIndex }, { it.move }))

  /**
   * Parses text produced by [serialize]. The result holds no stamp yet; persist it through
   * [TreeStore.importGraph], which stamps it.
   *
   * @throws IllegalArgumentException on malformed input.
   */
  fun parse(text: String): ParsedGraph {
    require(text.substringBefore("\n") == VERSION_LINE) {
      "Expected the first line to be '$VERSION_LINE'"
    }
    val sections = text.substringAfter("\n").split(SECTION_SEPARATOR)
    require(sections.size == 2) { "Expected two sections separated by a blank line" }

    val nodeSection = sections[0].trim()
    val edgeSection = sections[1].trim()

    val nodeEntries = parseNodeLines(nodeSection)
    return ParsedGraph(nodeEntries.values.toList(), parseEdgeLines(edgeSection, nodeEntries))
  }

  private fun parseNodeLines(section: String): Map<Int, NodeEntry> {
    if (section.isEmpty()) return emptyMap()
    return buildMap {
      for (line in section.lines()) {
        val parts = line.split(TAB)
        require(parts.size == NODE_FIELD_COUNT) { "Invalid node line: $line" }
        val index = parts[0].toInt()
        val cardState =
          CardState(
            dueDate = Instant.parse(parts[3]),
            lastReview = if (parts[4] == NULL_TOKEN) null else Instant.parse(parts[4]),
            firstReview = if (parts[12] == NULL_TOKEN) null else Instant.parse(parts[12]),
            stability = parts[5].toDouble(),
            difficulty = parts[6].toDouble(),
            reps = parts[7].toInt(),
            lapses = parts[8].toInt(),
            phase = runCatching { CardPhase.valueOf(parts[9]) }.getOrDefault(CardPhase.NEW),
            step = parts[10].toInt(),
          )
        put(
          index,
          NodeEntry(
            positionKey = keyOf(parts[1]),
            depth = parts[2].toInt(),
            cardState = cardState,
            updatedAt = Instant.parse(parts[11]),
          ),
        )
      }
    }
  }

  /** The key [raw] holds, as [PositionKey.toBase64] writes it. */
  private fun keyOf(raw: String): PositionKey =
    requireNotNull(PositionKey.fromBase64OrNull(raw)) { "'$raw' is not a valid position key" }

  private fun parseEdgeLines(section: String, nodeEntries: Map<Int, NodeEntry>): List<ParsedEdge> {
    if (section.isEmpty()) return emptyList()
    return section.lines().map { line ->
      val parts = line.split(TAB)
      require(parts.size == EDGE_FIELD_COUNT) { "Invalid edge line: $line" }
      val originIndex = parts[0].toInt()
      val destIndex = parts[1].toInt()
      require(originIndex in nodeEntries && destIndex in nodeEntries) {
        "Edge references unknown node index in: $line"
      }
      ParsedEdge(
        origin = nodeEntries[originIndex]!!.positionKey,
        destination = nodeEntries[destIndex]!!.positionKey,
        move = parts[2],
        marking = parseMarking(parts[3]),
        updatedAt = Instant.parse(parts[4]),
        createdAt = Instant.parse(parts[5]),
      )
    }
  }

  private fun markingToSymbol(marking: EdgeMarking): String =
    when (marking) {
      MoveMarking.TO_REMEMBER -> TO_REMEMBER_SYMBOL
      MoveMarking.TO_COUNTER -> TO_COUNTER_SYMBOL
      EdgeMarking.Unclassified -> UNCLASSIFIED_SYMBOL
    }

  private fun parseMarking(symbol: String): EdgeMarking =
    when (symbol) {
      TO_REMEMBER_SYMBOL -> MoveMarking.TO_REMEMBER
      TO_COUNTER_SYMBOL -> MoveMarking.TO_COUNTER
      UNCLASSIFIED_SYMBOL -> EdgeMarking.Unclassified
      else -> throw IllegalArgumentException("Invalid marking symbol: $symbol")
    }

  private data class Edge(
    val originIndex: Int,
    val destIndex: Int,
    val move: String,
    val marking: EdgeMarking,
    val updatedAt: Instant,
    val createdAt: Instant,
  ) {
    fun toLine(): String =
      listOf(originIndex, destIndex, move, markingToSymbol(marking), updatedAt, createdAt)
        .joinToString(TAB)
  }

  internal data class NodeEntry(
    val positionKey: PositionKey,
    val depth: Int,
    val cardState: CardState,
    val updatedAt: Instant,
  )

  internal data class ParsedEdge(
    val origin: PositionKey,
    val destination: PositionKey,
    val move: String,
    val marking: EdgeMarking,
    val updatedAt: Instant,
    val createdAt: Instant,
  ) {
    /** This edge as a derived move. */
    fun toDataMove(): DataMove = DataMove(origin, destination, move, marking, createdAt = createdAt)

    /** This edge as a manual hold stamped with [stamp]. An unmarked edge holds nothing. */
    fun toDataManualHold(stamp: WriteStamp): DataManualHold =
      DataManualHold(
        origin = origin,
        destination = destination,
        move = move,
        marking = marking as? MoveMarking ?: MoveMarking.TO_COUNTER,
        isDeleted = marking == EdgeMarking.Unclassified,
        updatedAt = updatedAt,
        originDevice = stamp.originDevice,
        deviceSeq = stamp.deviceSeq,
      )
  }
}

/** A file read by [GraphSerializer.parse]: its positions and moves, with no stamp yet. */
class ParsedGraph
internal constructor(
  private val nodes: List<GraphSerializer.NodeEntry>,
  private val edges: List<GraphSerializer.ParsedEdge>,
) {

  /** The graph's positions and moves, taking a fresh [stamp] for each node. */
  fun toDataNodes(stamp: () -> WriteStamp): List<DataNode> {
    val nextMovesByKey = mutableMapOf<PositionKey, MutableList<DataMove>>()
    val prevMovesByKey = mutableMapOf<PositionKey, MutableList<DataMove>>()

    for (edge in edges) {
      val held = edge.toDataMove()
      nextMovesByKey.getOrPut(edge.origin) { mutableListOf() }.add(held)
      prevMovesByKey.getOrPut(edge.destination) { mutableListOf() }.add(held)
    }

    return nodes.map { entry ->
      val key = entry.positionKey
      val nodeStamp = stamp()
      DataNode(
        positionKey = key,
        previousAndNextMoves =
          PreviousAndNextMoves(
            previousMoves = prevMovesByKey[key].orEmpty(),
            nextMoves = nextMovesByKey[key].orEmpty(),
          ),
        cardState = entry.cardState,
        depth = entry.depth,
        updatedAt = entry.updatedAt,
        originDevice = nodeStamp.originDevice,
        deviceSeq = nodeStamp.deviceSeq,
      )
    }
  }

  /** The graph's moves as manual holds, taking a fresh [stamp] for each. */
  fun holds(stamp: () -> WriteStamp): List<DataManualHold> = edges.map {
    it.toDataManualHold(stamp())
  }
}
