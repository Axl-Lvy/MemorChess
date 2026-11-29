package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.DataMove

/**
 * The incoming and outgoing moves of one position as stored at the database seam. The runtime graph
 * uses [Node] and [Edge].
 *
 * @property previousMoves Incoming moves, keyed by move.
 * @property nextMoves Outgoing moves, keyed by move.
 */
data class PreviousAndNextMoves(
  val previousMoves: Map<String, DataMove> = emptyMap(),
  val nextMoves: Map<String, DataMove> = emptyMap(),
) {

  /** Creates an instance from collections of moves, keyed by their move. */
  constructor(
    previousMoves: Collection<DataMove>,
    nextMoves: Collection<DataMove>,
  ) : this(previousMoves.associateBy { it.move }, nextMoves.associateBy { it.move })

  /** A copy without the deleted moves. */
  fun filterNotDeleted(): PreviousAndNextMoves =
    PreviousAndNextMoves(
      previousMoves.values.filter { !it.isDeleted },
      nextMoves.values.filter { !it.isDeleted },
    )
}
