package proj.memorchess.axl.core.interactions

import org.koin.core.component.inject
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.BoardUtils
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.graph.Edge
import proj.memorchess.axl.core.graph.Node
import proj.memorchess.axl.core.graph.RepertoireTagStore
import proj.memorchess.axl.core.graph.TrainingScheduler
import proj.memorchess.axl.core.graph.TreeStore
import proj.memorchess.axl.core.scheduling.ReviewGrade

/**
 * Drills one position by asking the user to play one of its outgoing moves to remember.
 *
 * @property repertoireScope When not `null`, only moves tagged with this repertoire are accepted.
 * @property callBackOnCorrect Called after each move with the matching [Edge] to remember (or
 *   `null`), the square played to, and the expected square after a wrong attempt.
 */
class SingleMoveTrainer(
  private var node: Node,
  private val repertoireScope: String? = null,
  private val callBackOnCorrect: (Edge?, BoardLocation, BoardLocation?) -> Unit,
) : InteractionsManager(GameEngine(node.positionKey)) {

  private val trainingScheduler: TrainingScheduler by inject()
  private val treeStore: TreeStore by inject()
  private val tagStore: RepertoireTagStore by inject()

  // Set once the card is graded AGAIN, so later attempts do not grade it again.
  private var failed = false
  private var answered = false

  // The move that led into the card's position, or null when the card has no known predecessor.
  private var arrival: Edge? = null

  override suspend fun afterPlayMove(move: String) {
    answered = true
    // Matched by resulting position, so differently spelled SAN for the same move still matches.
    val playedPosition = engine.toPositionKey()
    val matchingEdge =
      node.outgoing.values.firstOrNull {
        it.to == playedPosition && it.marking == MoveMarking.TO_REMEMBER && isInScope(it)
      }
    val isCorrect = matchingEdge != null

    // The engine has already advanced past this move.
    val mover = engine.playerTurn.opponent
    val playedSquare = BoardUtils.destinationSquare(move, mover)
    val correctSquare =
      if (isCorrect) null else expectedEdge()?.let { BoardUtils.destinationSquare(it.move, mover) }

    block()
    // Read before grading suspends, so a concurrent retry() cannot drop the failure.
    val alreadyFailed = failed
    if (!isCorrect) failed = true
    callBackOnCorrect(matchingEdge, playedSquare, correctSquare)
    if (!alreadyFailed) {
      trainingScheduler.grade(
        node.positionKey,
        if (isCorrect) ReviewGrade.GOOD else ReviewGrade.AGAIN,
      )
    } else if (isCorrect) {
      trainingScheduler.recordCorrectAnswer()
    }
    callCallBacks()
  }

  /**
   * The origin square of the expected move, or `null` when there is none or it was already
   * answered. Grades the card [ReviewGrade.AGAIN] unless it already failed.
   */
  suspend fun hint(): BoardLocation? = assist()?.let { (from, _) -> from }

  /**
   * The origin and destination squares of the expected move, or `null` when there is none or it was
   * already answered. Grades the card [ReviewGrade.AGAIN] unless it already failed.
   */
  suspend fun reveal(): Pair<BoardLocation, BoardLocation>? = assist()

  private suspend fun assist(): Pair<BoardLocation, BoardLocation>? {
    if (answered) return null
    val edge = expectedEdge() ?: return null
    // A move may have landed while the scope lookup suspended.
    if (answered) return null
    val start = GameEngine(node.positionKey)
    val squares =
      Pair(
        start.originSquare(edge.move),
        BoardUtils.destinationSquare(edge.move, start.playerTurn),
      )
    if (!failed) {
      failed = true
      trainingScheduler.grade(node.positionKey, ReviewGrade.AGAIN)
    }
    return squares
  }

  /** Puts the position back on the board for another attempt, keeping the card failed. */
  fun retry() {
    engine = engineAtCard()
    answered = false
    unblock()
    callCallBacks()
  }

  private fun engineAtCard(): GameEngine =
    arrival?.let { GameEngine.afterMove(it.from, it.move) } ?: GameEngine(node.positionKey)

  private suspend fun expectedEdge(): Edge? =
    node.outgoing.values.firstOrNull { it.marking == MoveMarking.TO_REMEMBER && isInScope(it) }

  private suspend fun isInScope(edge: Edge) =
    repertoireScope == null || repertoireScope in tagStore.tagsFor(edge.from, edge.to)

  /**
   * Switches to drilling [newNode], unless it is the position already shown. When [arrivedFrom] is
   * the position the player just left, the move from it into [newNode] shows as the last move.
   */
  fun updateNode(newNode: Node, arrivedFrom: PositionKey? = null) {
    if (newNode.positionKey != node.positionKey || newNode.positionKey != engine.toPositionKey()) {
      node = newNode
      arrival = arrivedFrom?.let { from -> newNode.incoming.values.firstOrNull { it.from == from } }
      engine = engineAtCard()
      failed = false
      answered = false
      unblock()
      callCallBacks()
    }
  }
}
