package proj.memorchess.axl.server.db

import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.TagMarking

/** The `move_marking` Postgres enum label of this marking. */
internal fun MoveMarking.sqlLabel(): String =
  when (this) {
    MoveMarking.TO_REMEMBER -> "to_remember"
    MoveMarking.TO_COUNTER -> "to_counter"
  }

/** The [MoveMarking] of a `move_marking` label; throws [IllegalArgumentException] on any other. */
internal fun moveMarkingOfSqlLabel(label: String): MoveMarking =
  MoveMarking.entries.firstOrNull { it.sqlLabel() == label }
    ?: throw IllegalArgumentException("Unknown move marking label: $label")

/** The `move_marking` label of a tag marking, or `null` for a membership only tag. */
internal fun TagMarking.sqlLabelOrNull(): String? =
  when (this) {
    is MoveMarking -> sqlLabel()
    TagMarking.MembershipOnly -> null
  }

/** The [TagMarking] of a nullable `move_marking` label: `null` is a membership only tag. */
internal fun tagMarkingOfSqlLabel(label: String?): TagMarking =
  label?.let(::moveMarkingOfSqlLabel) ?: TagMarking.MembershipOnly
