package proj.memorchess.axl.core.pgn

import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireMove
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.IllegalMoveException
import proj.memorchess.axl.core.engine.Player

/**
 * One distinct move of a PGN.
 *
 * @property line The moves from the start position to this move, which comes last.
 */
data class PlannedMove(val move: RepertoireMove, val line: List<String>)

/** Replays PGN games into the distinct moves they describe. */
object PgnMovePlanner {

  /**
   * The distinct moves of every variation of [games], in discovery order, each in its canonical
   * spelling. Moves of the [perspective] side are to remember and the other side's to counter. A
   * `null` perspective marks every move to remember.
   *
   * @param onGameReplayed Reports how many games were replayed so far.
   * @throws IllegalPgnMoveException on the first illegal move.
   */
  fun plan(
    games: List<PgnGame>,
    perspective: Player?,
    onGameReplayed: (Int) -> Unit = {},
  ): List<PlannedMove> {
    val planned = LinkedHashMap<Pair<PositionKey, String>, PlannedMove>()
    for ((gameIndex, game) in games.withIndex()) {
      for (firstMove in game.moves) {
        walk(PositionKey.START_POSITION, firstMove, gameIndex, emptyList(), perspective, planned)
      }
      onGameReplayed(gameIndex + 1)
    }
    return planned.values.toList()
  }

  /** Validates [moveNode] from [from], records it, and recurses. [path] holds the moves before. */
  private fun walk(
    from: PositionKey,
    moveNode: PgnMoveNode,
    gameIndex: Int,
    path: List<String>,
    perspective: Player?,
    planned: MutableMap<Pair<PositionKey, String>, PlannedMove>,
  ) {
    val engine = GameEngine(from)
    val mover = engine.playerTurn
    // The board's own spelling, so an over-disambiguated PGN move matches the stored one.
    val san =
      try {
        engine.playSanMove(moveNode.san)
      } catch (e: IllegalMoveException) {
        throw illegalMove(path + moveNode.san, gameIndex, e)
      } catch (e: IllegalArgumentException) {
        // The chess library reports some illegal SAN moves this way.
        throw illegalMove(path + moveNode.san, gameIndex, e)
      }
    val to = engine.toPositionKey()
    val line = path + san
    if (from to san !in planned) {
      val marking =
        if (perspective == null || mover == perspective) MoveMarking.TO_REMEMBER
        else MoveMarking.TO_COUNTER
      planned[from to san] = PlannedMove(RepertoireMove(from, san, to, marking), line)
    }
    for (child in moveNode.children) {
      walk(to, child, gameIndex, line, perspective, planned)
    }
  }

  private fun illegalMove(
    line: List<String>,
    gameIndex: Int,
    cause: Throwable,
  ): IllegalPgnMoveException =
    IllegalPgnMoveException(
      san = line.last(),
      ply = line.size,
      game = gameIndex + 1,
      line = line,
      cause = cause,
    )
}
