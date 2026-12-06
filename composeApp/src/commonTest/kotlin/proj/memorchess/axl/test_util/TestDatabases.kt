package proj.memorchess.axl.test_util

import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * Factories for [InMemoryDatabaseQueryManager] prefilled with common openings, seeded through the
 * public API.
 */
object TestDatabases {

  /** An empty database. */
  fun empty(): InMemoryDatabaseQueryManager = InMemoryDatabaseQueryManager()

  /** A database with the Vienna opening. */
  suspend fun vienna(): InMemoryDatabaseQueryManager = fromMoves(getVienna())

  /** A database with the London opening. */
  suspend fun london(): InMemoryDatabaseQueryManager = fromMoves(getLondon())

  /** A database with the Scandinavian opening. */
  suspend fun scandinavian(): InMemoryDatabaseQueryManager = fromMoves(getScandinavian())

  /** Converts a list of SAN moves into the chain of [DataNode]s for that line, in play order. */
  fun convertStringMovesToNodes(moves: List<String>): List<DataNode> {
    val nodes = mutableListOf<DataNode>()
    val engine = GameEngine()
    var previousMove: DataMove? = null
    for ((depth, move) in moves.withIndex()) {
      val currentPosition = engine.toPositionKey()
      engine.playSanMove(move)
      val dataMove =
        DataMove(
          currentPosition,
          engine.toPositionKey(),
          move,
          MoveMarking.TO_REMEMBER,
        )
      val node =
        DataNode(
          currentPosition,
          PreviousAndNextMoves(previousMove?.let { listOf(it) } ?: listOf(), listOf(dataMove)),
          CardStateFactory.new(),
          depth,
          hasMoveToRemember = true,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        )
      previousMove = dataMove
      nodes.add(node)
    }
    return nodes
  }

  /** Stores the line [moves] in [database], with a manual hold on every move. */
  suspend fun seedLine(database: DatabaseQueryManager, moves: List<String>) {
    val nodes = convertStringMovesToNodes(moves)
    database.insertNodes(*nodes.toTypedArray())
    for (move in nodes.flatMap { it.previousAndNextMoves.nextMoves.values }) {
      database.applyRemoteHold(
        DataManualHold(
          origin = move.origin,
          destination = move.destination,
          move = move.move,
          marking = MoveMarking.TO_REMEMBER,
          updatedAt = move.createdAt,
          originDevice = TEST_DEVICE,
          deviceSeq = DeviceSeq(1L),
        ),
      )
    }
  }

  /** Merges databases into one, unioning the moves of positions they share and their holds. */
  suspend fun merge(vararg databases: InMemoryDatabaseQueryManager): InMemoryDatabaseQueryManager {
    val mergedNodes = mutableMapOf<PositionKey, DataNode>()
    for (database in databases) {
      for (node in drainAllNodes(database)) {
        val storedNode = mergedNodes[node.positionKey]
        if (storedNode == null) {
          mergedNodes[node.positionKey] = node
        } else {
          val newMoves = storedNode.previousAndNextMoves.nextMoves.values.toMutableSet()
          newMoves.addAll(node.previousAndNextMoves.nextMoves.values)
          val previousMoves = storedNode.previousAndNextMoves.previousMoves.values.toMutableSet()
          newMoves.addAll(node.previousAndNextMoves.previousMoves.values)
          mergedNodes[node.positionKey] =
            DataNode(
              storedNode.positionKey,
              PreviousAndNextMoves(previousMoves, newMoves),
              CardStateFactory.new(),
              hasMoveToRemember = newMoves.any { it.marking == MoveMarking.TO_REMEMBER },
              originDevice = TEST_DEVICE,
              deviceSeq = DeviceSeq(1L),
            )
        }
      }
    }
    val merged = InMemoryDatabaseQueryManager()
    merged.insertNodes(*mergedNodes.values.toTypedArray())
    for (database in databases) {
      for (node in mergedNodes.values) {
        for (hold in database.getHoldsTouching(node.positionKey)) merged.applyRemoteHold(hold)
      }
    }
    return merged
  }

  /** Builds a database holding the single line described by [moves]. */
  private suspend fun fromMoves(moves: List<String>): InMemoryDatabaseQueryManager {
    val database = InMemoryDatabaseQueryManager()
    seedLine(database, moves)
    return database
  }
}
