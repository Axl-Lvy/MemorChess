package proj.memorchess.axl.test_util

import kotlin.time.Duration.Companion.seconds
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey

/** Default page size used when draining the whole store one bounded page at a time in tests. */
private const val DRAIN_PAGE_SIZE = 256

/**
 * Reads every live node through the bounded [getNodesPage] read, in key order. Test-only: the
 * production code never loads the whole store.
 */
internal suspend fun drainAllNodes(database: DatabaseQueryManager): List<DataNode> {
  val nodes = mutableListOf<DataNode>()
  var cursor: PositionKey? = null
  do {
    val page = database.getNodesPage(cursor, DRAIN_PAGE_SIZE)
    nodes.addAll(page.nodes)
    cursor = page.nextCursor
  } while (cursor != null)
  return nodes
}

/** Returns the string-resource description of the navigation button [buttonName]. */
fun getNavigationButtonDescription(buttonName: String): String {
  return "$buttonName button"
}

/** Returns the string-resource description of the tile [tileName]. */
fun getTileDescription(tileName: String): String {
  return "Tile $tileName"
}

/** Returns the string-resource description of the next-move button for [move]. */
fun getNextMoveDescription(move: String): String {
  return "Play $move"
}

/** Returns the string-resource description of the piece [piece]. */
fun getPieceDescription(piece: String): String {
  return "Piece $piece"
}

val TEST_TIMEOUT = 10.seconds

/** Safety ceiling for an asynchronous board load to settle; generous so slow hosts don't flake. */
val BOARD_LOAD_TIMEOUT = 30.seconds
