package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.scheduling.CardStateFactory

/**
 * Immutable vertex of the [OpeningTree], with its outgoing and incoming edges keyed by move SAN.
 *
 * @property depth Shortest known distance from the root, in plies. No default: a wrong value
 *   silently reorders the new card queue instead of failing loudly.
 */
data class Node(
  val positionKey: PositionKey,
  val outgoing: Map<String, Edge> = emptyMap(),
  val incoming: Map<String, Edge> = emptyMap(),
  val depth: Int,
  val cardState: CardState = CardStateFactory.new(),
) {

  /**
   * This node's [NodeState] when reached from [arrivedFrom], computed from its incoming edges
   * alone. A node with no incoming edges is the root.
   *
   * @param arrivedFrom Origin position the user came from, or `null` when no path is tracked.
   */
  fun computeState(arrivedFrom: PositionKey?): NodeState {
    if (incoming.isEmpty()) return NodeState.FIRST

    var aggregateMarking: MoveMarking? = null
    var arrivalMarking: EdgeMarking = EdgeMarking.Unclassified
    for (edge in incoming.values) {
      val marking = edge.marking
      if (marking is MoveMarking) {
        if (aggregateMarking != null && aggregateMarking != marking) return NodeState.CONFLICT
        aggregateMarking = marking
      }
      if (arrivedFrom != null && arrivedFrom == edge.from) {
        arrivalMarking = marking
      }
    }
    return determineState(aggregateMarking, arrivalMarking)
  }

  private fun determineState(aggregate: MoveMarking?, arrival: EdgeMarking): NodeState =
    when (aggregate) {
      null ->
        when (arrival) {
          EdgeMarking.Unclassified -> NodeState.UNSAVED
          else -> NodeState.CONFLICT
        }
      MoveMarking.TO_REMEMBER ->
        when (arrival) {
          EdgeMarking.Unclassified -> NodeState.SAVED_TO_REMEMBER_ARRIVAL_UNMARKED
          MoveMarking.TO_REMEMBER -> NodeState.SAVED_TO_REMEMBER
          MoveMarking.TO_COUNTER -> NodeState.CONFLICT
        }
      MoveMarking.TO_COUNTER ->
        when (arrival) {
          EdgeMarking.Unclassified -> NodeState.SAVED_TO_COUNTER_ARRIVAL_UNMARKED
          MoveMarking.TO_REMEMBER -> NodeState.CONFLICT
          MoveMarking.TO_COUNTER -> NodeState.SAVED_TO_COUNTER
        }
    }
}
