package proj.memorchess.axl.core.data

/** The stored form of a marking: `true` for [MoveMarking.TO_REMEMBER]. */
internal fun MoveMarking.toStored(): Boolean = this == MoveMarking.TO_REMEMBER

/** The marking a stored `toRemember` flag holds. */
internal fun moveMarkingOf(toRemember: Boolean): MoveMarking =
  if (toRemember) MoveMarking.TO_REMEMBER else MoveMarking.TO_COUNTER

/** The stored form of a tag marking: `null` for [TagMarking.MembershipOnly]. */
internal fun TagMarking.toStored(): Boolean? =
  when (this) {
    is MoveMarking -> toStored()
    TagMarking.MembershipOnly -> null
  }

/** The tag marking a stored nullable `toRemember` flag holds. */
internal fun tagMarkingOf(toRemember: Boolean?): TagMarking =
  toRemember?.let(::moveMarkingOf) ?: TagMarking.MembershipOnly

/** The stored marking of a derived move row, which is never [EdgeMarking.Unclassified]. */
internal fun DataMove.storedMarking(): Boolean {
  val held = marking
  check(held is MoveMarking) { "A stored move must be held, but $this is unclassified" }
  return held.toStored()
}
