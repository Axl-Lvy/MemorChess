package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TaggedEdge

/**
 * Plans which moves and positions to delete once holds are removed: every candidate move left with
 * no holder, then, from each non start position left with no incoming move, every outgoing move
 * whatever holds it, recursively, with the position. Reads storage only.
 *
 * @param database The persistence backend the holders and moves are read from.
 */
class HolderCleanup(private val database: DatabaseQueryManager) {

  /** Plans the deletions for [candidates], reading holders as stored with [overlay] applied. */
  suspend fun plan(candidates: Collection<TaggedEdge>, overlay: HoldOverlay? = null): CleanupPlan =
    Planning(overlay).run(candidates)

  /** The state of one [plan] call. */
  private inner class Planning(private val overlay: HoldOverlay?) {
    private val nodes = mutableMapOf<PositionKey, DataNode?>()
    private val deleted = linkedMapOf<TaggedEdge, DataMove>()
    private val positions = linkedSetOf<PositionKey>()
    private val remarked = mutableListOf<DataMove>()
    private val orphanCandidates = ArrayDeque<PositionKey>()

    suspend fun run(candidates: Collection<TaggedEdge>): CleanupPlan {
      for (candidate in candidates) consider(candidate)
      while (orphanCandidates.isNotEmpty()) cutOffIfOrphaned(orphanCandidates.removeFirst())
      return CleanupPlan(deleted.values.toList(), positions.toList(), remarked)
    }

    /** Deletes [candidate] when nothing holds it, otherwise re-derives its marking. */
    private suspend fun consider(candidate: TaggedEdge) {
      if (candidate in deleted || overlay?.added?.contains(candidate) == true) return
      val stored = storedMove(candidate) ?: return
      val own = database.getHold(candidate.origin, candidate.destination)?.marking
      val effective = effectiveMarking(own, markings(candidate))
      when (effective) {
        EdgeMarking.Unclassified -> delete(candidate, stored)
        stored.marking -> Unit
        else -> remarked += stored.copy(marking = effective)
      }
    }

    /** Deletes [position] and every move leaving it when no move reaches it any more. */
    private suspend fun cutOffIfOrphaned(position: PositionKey) {
      if (position == PositionKey.START_POSITION || position in positions) return
      val node = nodeOf(position)?.takeIf { !it.isDeleted } ?: return
      val reached =
        node.previousAndNextMoves.previousMoves.values.any { it.edge() !in deleted } ||
          overlay?.reaches(position) == true
      if (reached) return
      positions += position
      for (move in node.previousAndNextMoves.nextMoves.values) {
        if (move.edge() !in deleted) delete(move.edge(), move)
      }
    }

    private fun delete(edge: TaggedEdge, move: DataMove) {
      deleted[edge] = move
      orphanCandidates += move.destination
    }

    private suspend fun storedMove(edge: TaggedEdge): DataMove? {
      val origin = nodeOf(edge.origin) ?: return null
      val move = origin.previousAndNextMoves.nextMoves[edge.move] ?: return null
      return move.takeIf { it.destination == edge.destination }
    }

    /** The install markings of [edge]'s live tags, with [overlay]'s dropped tags left out. */
    private suspend fun markings(edge: TaggedEdge): List<MoveMarking> =
      database
        .getTags(edge.origin, edge.destination)
        .filter { overlay?.drops(it.repertoireId, edge) != true }
        .map { it.marking }
        .filterIsInstance<MoveMarking>()

    private suspend fun nodeOf(key: PositionKey): DataNode? =
      nodes.getOrPut(key) { database.getPositionIncludingDeleted(key) }
  }

  private fun DataMove.edge() = TaggedEdge(origin, destination, move)
}

/**
 * Simulated holds of [repertoireId]: [dropped] ones are removed, [added] ones are created and also
 * count as live incoming moves of their destinations.
 */
data class HoldOverlay(
  val repertoireId: String,
  val dropped: Set<TaggedEdge>,
  val added: Set<TaggedEdge>,
) {

  /** Whether the overlay removes [repertoireId]'s hold on [edge]. */
  fun drops(repertoireId: String, edge: TaggedEdge): Boolean =
    repertoireId == this.repertoireId && edge in dropped

  /** Whether an added move reaches [position]. */
  fun reaches(position: PositionKey): Boolean = added.any { it.destination == position }
}

/**
 * What a cleanup deletes ([moves], [positions], in deletion order) and re-marks: [remarked] are
 * candidates something still holds, carrying their re-derived marking.
 */
data class CleanupPlan(
  val moves: List<DataMove>,
  val positions: List<PositionKey>,
  val remarked: List<DataMove> = emptyList(),
)
