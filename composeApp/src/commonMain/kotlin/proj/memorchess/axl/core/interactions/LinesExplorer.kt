package proj.memorchess.axl.core.interactions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.time.Instant
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.toast_deleted
import memorchess.composeapp.generated.resources.toast_no_next_move
import memorchess.composeapp.generated.resources.toast_no_previous_move
import memorchess.composeapp.generated.resources.toast_saved
import org.koin.core.component.inject
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.PruneImpact
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.graph.Edge
import proj.memorchess.axl.core.graph.NavigationHistory
import proj.memorchess.axl.core.graph.Node
import proj.memorchess.axl.core.graph.NodeState
import proj.memorchess.axl.core.graph.RepertoireTagStore
import proj.memorchess.axl.core.graph.TreeStore
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.scheduling.SchedulingAlgorithm

/**
 * Free exploration of stored openings backed by a [TreeStore].
 *
 * [state] starts at [NodeState.UNSAVED] and is filled by [initState]. It stays unscoped even in a
 * scoped session; only [getNextMoves] is narrowed.
 *
 * Saving holds the whole line manually, so moves brought in by an installed repertoire become the
 * user's own.
 *
 * @param repertoireScope When not `null`, narrows [getNextMoves] to this repertoire and tags the
 *   new moves of a saved line with it.
 */
open class LinesExplorer(
  position: PositionKey? = null,
  protected val treeStore: TreeStore,
  protected val tagStore: RepertoireTagStore,
  private val repertoireScope: String? = null,
) : InteractionsManager(if (position == null) GameEngine() else GameEngine(position)) {

  private val startPosition = position ?: PositionKey.START_POSITION

  protected val navigation = NavigationHistory(startPosition)

  private val scheduler: SchedulingAlgorithm by inject()

  /** Moves this scoped session created, tagged with [repertoireScope] once a save holds them. */
  private val newMoves = mutableSetOf<Pair<PositionKey, PositionKey>>()

  var state by mutableStateOf(NodeState.UNSAVED)
    protected set

  /**
   * Seeds the starting position and computes the initial [state]. Called once on load, not from
   * `init`: the store's cache is shared across screens, so a load of the start may already be in
   * flight and an unguarded write would let its finalization drop the seeded node.
   */
  suspend fun initState() {
    // ensurePosition only lowers, so a known start keeps its stored depth.
    if (treeStore.node(startPosition) == null) treeStore.ensurePosition(startPosition, 0)
    state = treeStore.computeState(startPosition, arrivedFrom = null)
  }

  /** Walks one move back, or to the parent of the current position at the root. */
  suspend fun back() {
    val popped = navigation.back()
    if (popped == null) {
      val previousEdge = treeStore.node(navigation.current)?.incoming?.values?.firstOrNull()
      if (previousEdge == null) {
        toastRenderer.info(Res.string.toast_no_previous_move)
        return
      }
      navigation.reset(previousEdge.from)
      engine = engineAtCurrentPosition()
    } else {
      engine = engineAtCurrentPosition()
    }
    state = treeStore.computeState(navigation.current, navigation.arrivedVia?.from)
    callCallBacks(false)
  }

  /** A fresh engine at the current position that remembers the move which reached it. */
  protected fun engineAtCurrentPosition(): GameEngine {
    val arrival = navigation.arrivedVia ?: return GameEngine(navigation.current)
    return GameEngine.afterMove(arrival.from, arrival.move)
  }

  /** Walk one move forward through the forward history stack. */
  suspend fun forward() {
    val popped = navigation.forward()
    if (popped == null) {
      toastRenderer.info(Res.string.toast_no_next_move)
      return
    }
    val (edge, _) = popped
    engine.playSanMove(edge.move)
    state = treeStore.computeState(navigation.current, navigation.arrivedVia?.from)
    callCallBacks(false)
  }

  /** Walks back to the session's starting position; does nothing when already there. */
  suspend fun first() {
    if (navigation.backToRoot()) afterJump()
  }

  /** Replays the whole forward history; does nothing when there is none. */
  suspend fun last() {
    if (navigation.forwardToEnd()) afterJump()
  }

  private suspend fun afterJump() {
    engine = engineAtCurrentPosition()
    state = treeStore.computeState(navigation.current, navigation.arrivedVia?.from)
    callCallBacks(false)
  }

  /**
   * Outgoing moves at the current position sorted by SAN, narrowed by [repertoireScope]. Any held
   * [Edge.marking] passes, so a known trap the repertoire teaches to counter still shows.
   */
  suspend fun getNextMoves(): List<Continuation> {
    val node = treeStore.node(navigation.current) ?: return emptyList()
    val classified = node.outgoing.values.filter { it.marking != EdgeMarking.Unclassified }
    val scoped =
      repertoireScope?.let { scope ->
        classified.filter { scope in tagStore.tagsFor(it.from, it.to) }
      } ?: classified
    val now = DateUtil.now()
    return scoped
      .sortedBy { it.move }
      .map { edge -> Continuation(edge.move, reviewCard(node, edge)?.let { review(it, now) }) }
  }

  /**
   * The card that trains [edge]: the origin's own for a move to remember, else the destination's.
   */
  private suspend fun reviewCard(origin: Node, edge: Edge): CardState? {
    if (edge.marking == MoveMarking.TO_REMEMBER) return origin.cardState
    val destination = treeStore.node(edge.to) ?: return null
    val trainable = destination.outgoing.values.any { it.marking == MoveMarking.TO_REMEMBER }
    return if (trainable) destination.cardState else null
  }

  private fun review(card: CardState, now: Instant) =
    ContinuationReview(scheduler.retrievability(card, now), card.dueDate)

  /** SAN moves played from the root position to [navigation.current], in playing order. */
  fun playedMoves(): List<String> = navigation.getBackPath().map { it.second.move }

  /** Plies played from the root position to [navigation.current]. */
  val depth: Int
    get() = navigation.depth

  /** Resets the explorer to the initial chess position. */
  suspend fun reset() {
    val resetPosition = PositionKey.START_POSITION
    treeStore.ensurePosition(resetPosition, 0)
    navigation.reset(resetPosition)
    state = treeStore.computeState(resetPosition, arrivedFrom = null)
    super.reset(resetPosition)
  }

  override suspend fun afterPlayMove(move: String) {
    val origin = navigation.current
    val destination = engine.toPositionKey()
    val originDepth = treeStore.getDepth(origin)
    // Replaying a known move writes nothing, so an installed move does not become a manual hold.
    val edge =
      treeStore.node(origin)?.outgoing?.get(move)
        ?: treeStore
          .addMove(
            from = origin,
            move = move,
            to = destination,
            marking = EdgeMarking.Unclassified,
            fromDepth = originDepth,
          )
          .also { if (repertoireScope != null) newMoves += origin to destination }
    navigation.push(edge, destination)
    state = treeStore.computeState(navigation.current, navigation.arrivedVia?.from)
    callCallBacks()
  }

  /**
   * Holds the current line manually. Walking back, the move reaching the current position and every
   * second move before it are to remember; the others keep the marking the user sees, or turn to
   * counter when unclassified. Off line moves into a line position turn to remember only when the
   * user already holds them. A scoped session then tags the new moves of the saved line.
   */
  suspend fun save() {
    val path = navigation.getBackPath()
    val root = path.firstOrNull()?.first ?: navigation.current
    holdLineAbove(root)
    val reached = listOf(root) + path.map { it.second.to }
    val pathEdges = path.map { it.second.from to it.second.to }.toSet()
    for ((index, position) in reached.withIndex()) {
      val fromCurrent = reached.lastIndex - index
      val mode =
        if (fromCurrent % 2 == 0) ClassifyMode.TO_REMEMBER
        else ClassifyMode.TO_COUNTER_IF_UNCLASSIFIED
      classifyIncoming(position, mode, pathEdges)
    }
    if (repertoireScope != null) {
      for (edge in path.map { it.second }) {
        if (newMoves.remove(edge.from to edge.to)) tagStore.tag(edge.from, edge.to, repertoireScope)
      }
    }

    state = treeStore.computeState(navigation.current, navigation.arrivedVia?.from)
    toastRenderer.info(Res.string.toast_saved)
  }

  /** Holds the line above [root] so the saved line stays connected to the starting position. */
  private suspend fun holdLineAbove(root: PositionKey) {
    var position = root
    val visited = mutableSetOf<PositionKey>()
    while (position != PositionKey.START_POSITION && visited.add(position)) {
      val incoming =
        treeStore.node(position)?.incoming?.values?.filter {
          it.marking != EdgeMarking.Unclassified
        }
      if (incoming.isNullOrEmpty()) return
      val holds = treeStore.manualHoldsInto(position)
      if (incoming.any { it.from in holds }) return
      val parent = incoming.minBy { treeStore.getDepth(it.from) }
      treeStore.addMove(
        parent.from,
        parent.move,
        parent.to,
        parent.marking,
        treeStore.getDepth(parent.from),
      )
      position = parent.from
    }
  }

  /** Deletes the current position's children and the position itself. */
  suspend fun delete() {
    val current = navigation.current
    val node = treeStore.node(current)
    if (node != null) {
      for (edge in node.outgoing.values.toList()) {
        cascadeDeleteFromPrevious(edge.to, edge)
      }
    }
    treeStore.deleteNode(current)
    navigation.clearForward()
    state = treeStore.computeState(navigation.current, navigation.arrivedVia?.from)
    toastRenderer.info(Res.string.toast_deleted)
    callCallBacks()
  }

  /**
   * Deletes the subtree at [position] when its last incoming edge is removed. Positions that other
   * parents still reach are kept. Each visited node is resolved through the store, so a paged out
   * descendant is loaded before it is walked.
   */
  private suspend fun cascadeDeleteFromPrevious(position: PositionKey, viaEdge: Edge) {
    treeStore.deleteMove(viaEdge.from, viaEdge.move)
    val node = treeStore.node(position)
    if (node != null && node.incoming.isEmpty()) {
      for (edge in node.outgoing.values.toList()) {
        cascadeDeleteFromPrevious(edge.to, edge)
      }
      treeStore.deleteNode(position)
    }
  }

  /** Measures what [delete] would remove from the current position, bounded by the backend cap. */
  suspend fun calculatePruneImpact(): PruneImpact = treeStore.pruneImpact(navigation.current)

  private enum class ClassifyMode {
    /** Mark every incoming edge to remember. */
    TO_REMEMBER,
    /** Mark currently unclassified incoming edges to counter. */
    TO_COUNTER_IF_UNCLASSIFIED,
  }

  /** Holds the move into [position] that lies on the saved line, marked according to [mode]. */
  private suspend fun classifyIncoming(
    position: PositionKey,
    mode: ClassifyMode,
    pathEdges: Set<Pair<PositionKey, PositionKey>>,
  ) {
    val incoming = treeStore.node(position)?.incoming?.values?.toList().orEmpty()
    val holds = treeStore.manualHoldsInto(position)
    for (edge in incoming) {
      val own = holds[edge.from]?.marking
      val onPath = (edge.from to edge.to) in pathEdges
      if (!onPath && own == null) continue
      val newMarking =
        when (mode) {
          ClassifyMode.TO_REMEMBER -> MoveMarking.TO_REMEMBER
          ClassifyMode.TO_COUNTER_IF_UNCLASSIFIED ->
            own ?: edge.marking as? MoveMarking ?: MoveMarking.TO_COUNTER
        }
      if (own == newMarking) continue
      treeStore.addMove(
        from = edge.from,
        move = edge.move,
        to = edge.to,
        marking = newMarking,
        fromDepth = treeStore.getDepth(edge.from),
      )
    }
  }
}
