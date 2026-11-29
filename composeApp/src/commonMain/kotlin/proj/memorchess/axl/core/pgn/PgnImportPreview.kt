package proj.memorchess.axl.core.pgn

/**
 * How much of a repertoire the user already has, computed without writing anything.
 *
 * @property movesInCommon Moves the install would leave untouched.
 * @property movesToDelete Moves an update would delete; `0` for a first install.
 */
data class PgnImportPreview(val totalMoves: Int, val movesInCommon: Int, val movesToDelete: Int = 0)
