package proj.memorchess.axl.core.data

/** The role of a held move: a move to play from memory, or a move to answer. */
enum class MoveMarking : EdgeMarking, TagMarking {
  /** A move training asks the player to play. */
  TO_REMEMBER,
  /** A move the player sees and must learn to answer. */
  TO_COUNTER,
}

/** Effective marking of an edge: a [MoveMarking], or [Unclassified]. */
sealed interface EdgeMarking {
  /** An exploration move that nothing holds. */
  data object Unclassified : EdgeMarking
}

/** A repertoire tag's marking: a [MoveMarking], or [MembershipOnly]. */
sealed interface TagMarking {
  /** A tag that records membership and holds nothing. */
  data object MembershipOnly : TagMarking
}
