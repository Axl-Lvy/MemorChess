package proj.memorchess.axl.core.data

/**
 * What a recursive delete from one position would remove.
 *
 * @property positions Positions removed, including the starting one. Capped by the walk's limit.
 * @property reviewedPositions How many of [positions] have been reviewed.
 */
data class PruneImpact(val positions: Int, val reviewedPositions: Int) {
  companion object {
    /** Impact of a delete that removes nothing. */
    val NONE: PruneImpact = PruneImpact(positions = 0, reviewedPositions = 0)
  }
}
