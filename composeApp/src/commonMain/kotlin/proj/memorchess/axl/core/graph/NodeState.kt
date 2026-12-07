package proj.memorchess.axl.core.graph

/** The state of a node as seen from the path the player arrived by. */
enum class NodeState {
  /** The root position: no incoming edge. */
  FIRST,
  /** No incoming edge is held: the position is not saved, or only exploration moves reach it. */
  UNSAVED,
  /** Every held incoming edge is to remember, and the player arrived by one of them. */
  SAVED_TO_REMEMBER,
  /** Every held incoming edge is to counter, and the player arrived by one of them. */
  SAVED_TO_COUNTER,
  /** Every held incoming edge is to remember, but the arrival is unmarked or unknown. */
  SAVED_TO_REMEMBER_ARRIVAL_UNMARKED,
  /** Every held incoming edge is to counter, but the arrival is unmarked or unknown. */
  SAVED_TO_COUNTER_ARRIVAL_UNMARKED,
  /**
   * The held incoming edges disagree, or the arrival contradicts them: the position needs fixing.
   */
  CONFLICT,
}
