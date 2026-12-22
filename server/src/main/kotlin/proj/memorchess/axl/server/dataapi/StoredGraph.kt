package proj.memorchess.axl.server.dataapi

import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.graph.effectiveMarking
import proj.memorchess.axl.core.sync.EdgeRepertoireTagSyncRow
import proj.memorchess.axl.core.sync.EdgeSyncRow
import proj.memorchess.axl.server.sync.UserRows

/** What identifies a move in the graph: the positions at its two ends. */
internal data class MoveEnds(val from: PositionKey, val to: PositionKey)

/** One move something holds, with its effective marking. */
internal class StoredMove(val ends: MoveEnds, val san: String, val marking: MoveMarking)

/**
 * The live moves of one account, derived from its synced rows by the same holder rule as on a
 * device: a move exists while a manual hold or a marked tag holds it.
 */
internal class StoredGraph(rows: UserRows) {

  /** The live manual holds. */
  val holds: Map<MoveEnds, EdgeSyncRow> =
    rows.edges.filter { !it.isDeleted }.associateBy { MoveEnds(it.origin, it.destination) }

  /** The live tags of each move, membership tags included. */
  val tags: Map<MoveEnds, List<EdgeRepertoireTagSyncRow>> =
    rows.tags.filter { !it.isDeleted }.groupBy { MoveEnds(it.origin, it.destination) }

  /** Every held move. */
  val moves: Map<MoveEnds, StoredMove> = buildMap {
    for (ends in holds.keys + tags.keys) {
      val hold = holds[ends]
      val tagsOfMove = tags[ends].orEmpty()
      val marking =
        effectiveMarking(
          hold?.marking,
          tagsOfMove.map { it.marking }.filterIsInstance<MoveMarking>(),
        )
      if (marking !is MoveMarking) continue
      put(ends, StoredMove(ends, hold?.move ?: tagsOfMove.first().move, marking))
    }
  }

  private val outgoing = moves.values.groupBy { it.ends.from }

  /** For each position the start reaches, the last move of a shortest line to it. */
  private val arrivals: Map<PositionKey, StoredMove> = buildMap {
    val pending = ArrayDeque(listOf(PositionKey.START_POSITION))
    while (pending.isNotEmpty()) {
      for (move in outgoing[pending.removeFirst()].orEmpty()) {
        val to = move.ends.to
        if (to == PositionKey.START_POSITION || to in this) continue
        put(to, move)
        pending += to
      }
    }
  }

  /** The moves to remember in [position]. */
  fun answersAt(position: PositionKey): List<StoredMove> =
    outgoing[position].orEmpty().filter { it.marking == MoveMarking.TO_REMEMBER }

  /** A shortest line to [position], or `null` when no move connects it to the start. */
  fun lineTo(position: PositionKey): List<StoredMove>? {
    val line = ArrayDeque<StoredMove>()
    var current = position
    while (current != PositionKey.START_POSITION) {
      val move = arrivals[current] ?: return null
      line.addFirst(move)
      current = move.ends.from
    }
    return line
  }

  /**
   * Lines from the start that together play every one of [covered], without a line that is the
   * beginning of another. Moves no line from the start reaches are left out.
   */
  fun linesCovering(covered: Collection<StoredMove>): List<List<StoredMove>> {
    val lines = covered.mapNotNull { move -> lineTo(move.ends.from)?.plus(move) }
    val passedThrough = lines.flatMapTo(HashSet()) { line -> line.dropLast(1).map { it.ends } }
    return lines.filter { it.last().ends !in passedThrough }
  }
}
