package proj.memorchess.axl.core.util

/**
 * Something with a [displayName] to show in the UI. Not named `name`, to avoid clashing with enums.
 */
interface CanDisplayName {
  val displayName: String
}
