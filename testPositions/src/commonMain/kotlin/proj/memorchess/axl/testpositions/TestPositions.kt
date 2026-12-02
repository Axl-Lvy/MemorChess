package proj.memorchess.axl.testpositions

import io.github.alluhemanth.chess.core.ChessGame
import io.github.alluhemanth.chess.core.move.Move
import io.github.alluhemanth.chess.core.piece.PieceType
import kotlin.concurrent.atomics.AtomicInt
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.GameEngine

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
    require(count <= DISTINCT_LIMIT) { "distinct serves at most $DISTINCT_LIMIT positions" }
    return distinctWalk.take(count)
  }

  /**
   * [count] positions that no earlier call in this process returned. Each has at most five pawns
   * on each side's starting rank, so none equals a [distinct] or named position.
   */
  fun unused(count: Int): List<PositionKey> {
    val start = unusedCursor.fetchAndAdd(count)
    return unusedWalk.take(start + count).drop(start)
  }

  // Every position within three plies of the start keeps six pawns on each starting rank.
  private const val DISTINCT_LIMIT = 5_000
  private val distinctWalk = BreadthFirstWalk(START)
  private val unusedWalk = BreadthFirstWalk(after("a3", "a6", "b3", "b6", "c3", "c6"))
  private val unusedCursor = AtomicInt(0)
}

/** Positions in breadth-first order from [root], computed on demand. */
private class BreadthFirstWalk(root: PositionKey) {
  private val seen = LinkedHashSet<PositionKey>().apply { add(root) }
  private val order = mutableListOf(root)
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
    val fen = fullFen(parent)
    val game = ChessGame().apply { loadFen(fen) }
    val moves =
      game
        .getLegalMoves()
        .filter { it.promotionPieceType == null || it.promotionPieceType == PieceType.QUEEN }
        .sortedWith(MOVE_ORDER)
    for (move in moves) {
      game.loadFen(fen)
      check(game.makeMove(move))
      val child = checkNotNull(PositionKey.parseOrNull(game.getFen()))
      if (seen.add(child)) order += child
    }
  }

  private fun fullFen(key: PositionKey): String =
    when (key.value.split(" ").size) {
      3 -> "${key.value} - 0 1"
      else -> "${key.value} 0 1"
    }

  private companion object {
    val MOVE_ORDER =
      compareBy<Move>(
        { it.from.rank.value },
        { it.from.file.value },
        { it.to.rank.value },
        { it.to.file.value },
      )
  }
}
