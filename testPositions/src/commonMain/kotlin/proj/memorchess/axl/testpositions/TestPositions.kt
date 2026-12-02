package proj.memorchess.axl.testpositions

import kotlin.concurrent.atomics.AtomicInt
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.PieceKind

/** Real chess positions for tests, each built by playing legal moves from the start. */
object TestPositions {

  /** The position after playing [sanMoves] from the start. */
  fun after(vararg sanMoves: String): PositionKey {
    val engine = GameEngine()
    sanMoves.forEach { engine.playSanMove(it) }
    return engine.toPositionKey()
  }

  val START: PositionKey = after()
  val AFTER_E4: PositionKey = after("e4")
  val AFTER_E4_E5: PositionKey = after("e4", "e5")
  val AFTER_E4_E5_NF3: PositionKey = after("e4", "e5", "Nf3")
  val AFTER_E4_E5_NF3_NC6: PositionKey = after("e4", "e5", "Nf3", "Nc6")
  val AFTER_E4_C5: PositionKey = after("e4", "c5")
  val AFTER_D4: PositionKey = after("d4")
  val AFTER_D4_D5: PositionKey = after("d4", "d5")
  val AFTER_D4_NF6: PositionKey = after("d4", "Nf6")
  val AFTER_C4: PositionKey = after("c4")
  val AFTER_NF3: PositionKey = after("Nf3")

  private val EN_PASSANT_LINE = listOf("e4", "Nf6", "e5", "d5")
  private val CASTLED_LINE = listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Bc5", "O-O")
  private val KING_MOVED_LINE = listOf("e4", "e5", "Ke2")
  private val PROMOTED_LINE =
    listOf("a4", "b5", "axb5", "a6", "bxa6", "Bb7", "axb7", "Nc6", "bxa8=Q")

  /** White can take en passant on d6. */
  val EN_PASSANT: PositionKey = after(*EN_PASSANT_LINE.toTypedArray())

  /** White has castled kingside. */
  val CASTLED: PositionKey = after(*CASTLED_LINE.toTypedArray())

  /** White's king has moved, so white keeps no castling right. */
  val KING_MOVED: PositionKey = after(*KING_MOVED_LINE.toTypedArray())

  /** White promoted on a8 by taking black's queenside rook. */
  val PROMOTED: PositionKey = after(*PROMOTED_LINE.toTypedArray())

  /** The moves of [EN_PASSANT], [CASTLED], [KING_MOVED] and [PROMOTED], in that order. */
  val DEEP_LINES: List<List<String>> =
    listOf(EN_PASSANT_LINE, CASTLED_LINE, KING_MOVED_LINE, PROMOTED_LINE)

  /** [count] distinct positions, the same list on every call. */
  fun distinct(count: Int): List<PositionKey> {
    require(count <= UNUSED_START) { "distinct serves at most $UNUSED_START positions" }
    return walk.take(count)
  }

  /** [count] positions that no earlier call in this process returned. */
  fun unused(count: Int): List<PositionKey> {
    val start = UNUSED_START + unusedCursor.fetchAndAdd(count)
    return walk.take(start + count).drop(start)
  }

  private const val UNUSED_START = 5_000
  private val unusedCursor = AtomicInt(0)
  private val walk = BreadthFirstWalk()
}

/** Positions in breadth-first order from the start, computed on demand. */
private class BreadthFirstWalk {
  private val seen = LinkedHashSet<PositionKey>().apply { add(PositionKey.START_POSITION) }
  private val order = mutableListOf(PositionKey.START_POSITION)
  private var expanded = 0
  private val busy = AtomicInt(0)

  fun take(count: Int): List<PositionKey> {
    // Server tests call this from several threads; common code has no monitor lock.
    while (!busy.compareAndSet(0, 1)) Unit
    try {
      while (order.size < count) expand(order[expanded++])
      return order.subList(0, count).toList()
    } finally {
      busy.store(0)
    }
  }

  private fun expand(parent: PositionKey) {
    val board = GameEngine(parent)
    for (row in 0..7) for (col in 0..7) {
      val from = BoardLocation(row, col)
      if (board.pieceAt(row, col)?.player != board.playerTurn) continue
      for (to in board.legalDestinations(from).sortedWith(SQUARE_ORDER)) {
        val child = play(parent, from, to)
        if (seen.add(child)) order += child
      }
    }
  }

  private fun play(parent: PositionKey, from: BoardLocation, to: BoardLocation): PositionKey {
    val engine = GameEngine(parent)
    val fromPair = from.row to from.col
    val toPair = to.row to to.col
    if (engine.isPromotionMove(fromPair, toPair)) {
      engine.playCoordinateMoveWithPromotion(fromPair, toPair, PieceKind.QUEEN)
    } else {
      engine.playCoordinateMove(fromPair, toPair)
    }
    return engine.toPositionKey()
  }

  private companion object {
    val SQUARE_ORDER = compareBy<BoardLocation>({ it.row }, { it.col })
  }
}
