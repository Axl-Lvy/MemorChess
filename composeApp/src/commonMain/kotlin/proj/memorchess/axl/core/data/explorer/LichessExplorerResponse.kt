package proj.memorchess.axl.core.data.explorer

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response of the Lichess Opening Explorer API for one position.
 *
 * @property moves Moves played from the position, sorted by total games descending.
 * @property opening Opening metadata, or `null` when the position is not a known opening.
 */
@Serializable
data class LichessExplorerResponse(
  val white: Long,
  val draws: Long,
  val black: Long,
  val moves: List<LichessExplorerMove>,
  val opening: LichessOpening? = null,
) {
  /** Total number of games stored for this position. */
  val totalGames: Long
    get() = white + draws + black
}

/**
 * One move of a [LichessExplorerResponse].
 *
 * @property san Move in SAN, as [proj.memorchess.axl.core.engine.GameEngine] accepts it.
 * @property averageRating Average rating of the players, or `null` for masters.
 */
@Serializable
data class LichessExplorerMove(
  val uci: String,
  val san: String,
  @SerialName("averageRating") val averageRating: Int? = null,
  val white: Long,
  val draws: Long,
  val black: Long,
) {
  /** Total number of games stored where this move was played. */
  val totalGames: Long
    get() = white + draws + black
}

/** Opening metadata: its [eco] code and display [name]. */
@Serializable data class LichessOpening(val eco: String, val name: String)
