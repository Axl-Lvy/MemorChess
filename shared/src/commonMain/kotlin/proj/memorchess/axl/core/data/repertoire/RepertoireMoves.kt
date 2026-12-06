package proj.memorchess.axl.core.data.repertoire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.MoveMarkingAsBooleanSerializer
import proj.memorchess.axl.core.data.PositionKey

/**
 * One move of a published repertoire.
 *
 * @property from Position the move is played from.
 * @property move The move in canonical standard algebraic notation, without check markers.
 * @property to Position the move leads to.
 * @property marking The author's marking.
 */
@Serializable
data class RepertoireMove(
  val from: PositionKey,
  val move: String,
  val to: PositionKey,
  @SerialName("isGood")
  @Serializable(with = MoveMarkingAsBooleanSerializer::class)
  val marking: MoveMarking,
)

/** Body of `GET /v1/repertoires/{id}/versions/{version}/moves`. */
@Serializable data class RepertoireMoveList(val moves: List<RepertoireMove>)

/**
 * Body of `POST /v1/repertoires`.
 *
 * @property moves Every move of the repertoire, connected to the starting position.
 */
@Serializable
data class PublishRepertoireRequest(
  val id: String,
  val title: String,
  val description: String,
  val side: RepertoireColor,
  val moves: List<RepertoireMove>,
)

/**
 * Shortest ply distance from the starting position to every position these moves reach, the start
 * itself at `0`. Positions no chain of these moves connects to the start are absent.
 */
fun List<RepertoireMove>.depthsFromStart(): Map<PositionKey, Int> {
  if (isEmpty()) return emptyMap()
  val outgoing = groupBy { it.from }
  val start = PositionKey.START_POSITION
  val depths = mutableMapOf(start to 0)
  val pending = ArrayDeque(listOf(start))
  while (pending.isNotEmpty()) {
    val position = pending.removeFirst()
    val next = depths.getValue(position) + 1
    for (move in outgoing[position].orEmpty()) {
      if (move.to !in depths) {
        depths[move.to] = next
        pending += move.to
      }
    }
  }
  return depths
}
