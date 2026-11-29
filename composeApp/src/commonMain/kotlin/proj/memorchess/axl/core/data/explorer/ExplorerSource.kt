package proj.memorchess.axl.core.data.explorer

/** Which Lichess Opening Explorer database to query. */
enum class ExplorerSource(internal val path: String) {
  /** Over-the-board master games. Their cached responses never expire. */
  MASTERS("masters"),

  /** Lichess online games. Their cached responses expire. */
  LICHESS("lichess"),
}
