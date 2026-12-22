package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking

/**
 * Effective marking of a move from its holders: the user's own marking [ownMarking] wins, otherwise
 * the move is to remember when at least one of [installMarkings] says so, and to counter otherwise.
 * Returns [EdgeMarking.Unclassified] when nothing holds the move.
 *
 * @param ownMarking The user's manual hold, or `null` when the user holds no manual hold.
 */
fun effectiveMarking(
  ownMarking: MoveMarking?,
  installMarkings: Iterable<MoveMarking>,
): EdgeMarking {
  if (ownMarking != null) return ownMarking
  var effective: EdgeMarking = EdgeMarking.Unclassified
  for (marking in installMarkings) {
    if (marking == MoveMarking.TO_REMEMBER) return marking
    effective = marking
  }
  return effective
}
