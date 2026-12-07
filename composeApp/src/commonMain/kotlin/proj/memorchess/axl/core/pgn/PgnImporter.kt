package proj.memorchess.axl.core.pgn

import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.IllegalMoveException
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.core.graph.MoveInsertion
import proj.memorchess.axl.core.graph.RepertoireTagStore
import proj.memorchess.axl.core.graph.TreeStore

/**
 * Merges parsed PGN games into the user's opening graph.
 *
 * Validates the whole input before writing, so an illegal move leaves the graph unchanged. Moves
 * played by the `perspective` side are marked to remember and the opponent's replies to counter. A
 * `null` perspective marks every move to remember, which suits two sided content such as a study.
 *
 * Moves already held with the same marking are skipped, so re-importing is a no op.
 *
 * @property treeStore Mutation chokepoint of the opening graph that receives the imported moves.
 * @property tagStore Registry and tags the imported moves are tagged through.
 */
class PgnImporter(
  private val treeStore: TreeStore,
  private val tagStore: RepertoireTagStore,
) {

  /**
   * Imports [games] into the opening graph and returns how many moves were added or already
   * present.
   *
   * @param repertoireId When not `null`, every planned move is tagged with this repertoire, even
   *   one already present.
   * @param onProgress Reports planning progress as each game is replayed. The last slice is
   *   reserved for the lookups, write and tagging, so `1f` only means the whole import has
   *   completed.
   * @throws PgnImportException if a move is illegal or conflicts with [repertoireId]'s color.
   */
  suspend fun import(
    games: List<PgnGame>,
    perspective: Player? = null,
    repertoireId: String? = null,
    onProgress: (Float) -> Unit = {},
  ): PgnImportSummary {
    if (repertoireId != null) checkPerspectiveCompatible(repertoireId, perspective)
    val plannedMoves = planMoves(games, perspective, onProgress)
    val (alreadyPresent, movesToInsert) = plannedMoves.partition { isAlreadyPresent(it) }
    treeStore.addMoves(movesToInsert)
    if (repertoireId != null) {
      for (move in plannedMoves) tagStore.tag(move.from, move.to, repertoireId)
    }
    onProgress(1f)
    return PgnImportSummary(
      movesAdded = movesToInsert.size,
      movesAlreadyPresent = alreadyPresent.size,
    )
  }

  /** Rejects an import whose [perspective] conflicts with [repertoireId]'s registered color. */
  private suspend fun checkPerspectiveCompatible(repertoireId: String, perspective: Player?) {
    val existing = tagStore.repertoires().firstOrNull { it.id == repertoireId } ?: return
    val existingColor = existing.color ?: return
    val incomingColor = perspective?.toRepertoireColor() ?: return
    if (existingColor != incomingColor) {
      throw PgnImportException(
        "Repertoire '$repertoireId' is registered as $existingColor, cannot extend it with a " +
          "$incomingColor import",
      )
    }
  }

  /**
   * How many of [games]' moves the user already holds, computed without writing anything.
   *
   * @throws PgnImportException if a move is illegal.
   */
  suspend fun preview(games: List<PgnGame>, perspective: Player? = null): PgnImportPreview {
    val plannedMoves = planMoves(games, perspective)
    val movesInCommon = plannedMoves.count { isAlreadyPresent(it) }
    return PgnImportPreview(totalMoves = plannedMoves.size, movesInCommon = movesInCommon)
  }

  /**
   * Whether the user already holds [move] manually with the same marking. A move only an installed
   * repertoire holds is not present: the import gives it a manual hold.
   */
  private suspend fun isAlreadyPresent(move: MoveInsertion): Boolean {
    val existingEdge = treeStore.node(move.from)?.outgoing?.get(move.move)
    return existingEdge != null && treeStore.manualHold(move.from, move.to)?.marking == move.marking
  }

  /**
   * Replays every variation of [games] and returns the distinct moves in discovery order.
   *
   * @throws PgnImportException on the first illegal move.
   */
  private fun planMoves(
    games: List<PgnGame>,
    perspective: Player?,
    onProgress: (Float) -> Unit = {},
  ): List<MoveInsertion> {
    val plannedMoves = mutableListOf<MoveInsertion>()
    val seenMoves = mutableSetOf<Pair<PositionKey, String>>()
    val rootKey = GameEngine().toPositionKey()
    if (games.isEmpty()) {
      return plannedMoves
    }
    for ((gameIndex, game) in games.withIndex()) {
      for (firstMove in game.moves) {
        walk(rootKey, firstMove, gameIndex, emptyList(), perspective, plannedMoves, seenMoves)
      }
      onProgress((gameIndex + 1).toFloat() / (games.size + 1))
    }
    return plannedMoves
  }

  /**
   * Validates [moveNode] from [fromKey], records it, and recurses into its continuations. [path]
   * holds the moves played before [moveNode], so its size is the depth of [moveNode].
   */
  private fun walk(
    fromKey: PositionKey,
    moveNode: PgnMoveNode,
    gameIndex: Int,
    path: List<String>,
    perspective: Player?,
    plannedMoves: MutableList<MoveInsertion>,
    seenMoves: MutableSet<Pair<PositionKey, String>>,
  ) {
    val depth = path.size
    val engine = GameEngine(fromKey)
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
    val toKey = engine.toPositionKey()
    if (seenMoves.add(fromKey to san)) {
      plannedMoves +=
        MoveInsertion(
          from = fromKey,
          move = san,
          to = toKey,
          marking =
            if (perspective == null || mover == perspective) MoveMarking.TO_REMEMBER
            else MoveMarking.TO_COUNTER,
          fromDepth = depth,
        )
    }
    for (child in moveNode.children) {
      walk(toKey, child, gameIndex, path + san, perspective, plannedMoves, seenMoves)
    }
  }

  /** Builds the exception reported for an illegal move found during validation. */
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

private fun Player.toRepertoireColor(): RepertoireColor =
  when (this) {
    Player.WHITE -> RepertoireColor.WHITE
    Player.BLACK -> RepertoireColor.BLACK
  }
