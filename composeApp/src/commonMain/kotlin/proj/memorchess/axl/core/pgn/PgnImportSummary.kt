package proj.memorchess.axl.core.pgn

/**
 * Outcome of a successful PGN import.
 *
 * @property movesAdded Moves inserted into the opening graph.
 * @property movesAlreadyPresent Moves that were already held and were left untouched.
 */
data class PgnImportSummary(val movesAdded: Int, val movesAlreadyPresent: Int)
