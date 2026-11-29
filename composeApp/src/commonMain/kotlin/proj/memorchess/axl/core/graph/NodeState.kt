package proj.memorchess.axl.core.graph

/** The state of a node as seen from the path the user arrived by. */
enum class NodeState(
  private val saved: Boolean,
  private val good: Boolean,
  private val previousMoveKnown: Boolean,
) {
  /** The root position. */
  FIRST(true, true, true),
  /** Not stored. */
  UNKNOWN(false, false, false),
  /** Stored as good, reached by a stored move. */
  SAVED_GOOD(true, true, true),
  /** Stored as bad, reached by a stored move. */
  SAVED_BAD(true, false, true),
  /** Stored as good, but reached by a move that is not stored. */
  SAVED_GOOD_BUT_UNKNOWN_MOVE(true, true, false),
  /** Stored as bad, but reached by a move that is not stored. */
  SAVED_BAD_BUT_UNKNOWN_MOVE(true, false, false),
  /** Reached by both good and bad moves, so it should be removed. */
  BAD_STATE(true, false, true),
}
