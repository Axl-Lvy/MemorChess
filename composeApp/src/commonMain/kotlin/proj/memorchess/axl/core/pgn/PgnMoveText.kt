package proj.memorchess.axl.core.pgn

private const val ELLIPSIS = "…"

/**
 * Writes [sans], played from the start position, as numbered move text such as `1. e4 c6 2. d4`.
 *
 * A text longer than [maxLength] is cut after a whole move and ends with an ellipsis.
 */
fun formatMoveText(sans: List<String>, maxLength: Int = Int.MAX_VALUE): String {
  val pieces = sans.mapIndexed { ply, san -> if (ply % 2 == 0) "${ply / 2 + 1}. $san" else san }
  val full = pieces.joinToString(" ")
  if (full.length <= maxLength) return full
  var kept = ""
  for (piece in pieces) {
    val next = if (kept.isEmpty()) piece else "$kept $piece"
    if (next.length + ELLIPSIS.length > maxLength) break
    kept = next
  }
  return kept + ELLIPSIS
}

/** The moves of the mainline of this game, from the first move to the end. */
fun PgnGame.firstLine(): List<String> {
  val line = mutableListOf<String>()
  var node = moves.firstOrNull()
  while (node != null) {
    line += node.san
    node = node.children.firstOrNull()
  }
  return line
}
