package proj.memorchess.axl.core.coach

import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.engine.Fen
import proj.memorchess.axl.core.scheduling.CardPhase

/** How many cards are in each phase, and how many reviewed ones are due. */
@Serializable
data class CoachCardCounts(
  val new: Int,
  val learning: Int,
  val review: Int,
  val relearning: Int,
  val due: Int,
)

/** The cards of one repertoire. A card shared by two repertoires counts in both. */
@Serializable
data class CoachRepertoireProgress(
  val id: String,
  val name: String,
  val color: RepertoireColor?,
  val cards: CoachCardCounts,
)

/**
 * One reviewed card.
 *
 * @property line The numbered moves that lead to the position, empty for the start position and
 *   `null` when no stored move connects it to the start.
 * @property answers The moves to remember, any of which is a correct answer.
 */
@Serializable
data class CoachCard(
  val position: Fen,
  val line: String?,
  val answers: List<String>,
  val repertoires: List<String>,
  val phase: CardPhase,
  val dueDate: Instant,
  val lastReview: Instant,
  val reps: Int,
  val lapses: Int,
  val difficulty: Double,
  val stability: Double,
)

/**
 * Body of `GET /v1/coach/progress`.
 *
 * @property weakest The reviewed cards with the most lapses, then the highest difficulty, first.
 */
@Serializable
data class CoachProgressResponse(
  val serverTime: Instant,
  val cards: CoachCardCounts,
  val repertoires: List<CoachRepertoireProgress>,
  val weakest: List<CoachCard>,
)

/**
 * The stored lines of one repertoire.
 *
 * @property installed Whether it comes from the catalog. No line can be added to such a repertoire.
 * @property lines Numbered moves from the start. Together they cover every move of the repertoire.
 */
@Serializable
data class CoachRepertoireLines(
  val id: String,
  val name: String,
  val color: RepertoireColor?,
  val installed: Boolean,
  val lines: List<String>,
)

/**
 * Body of `GET /v1/coach/lines`.
 *
 * @property untagged Lines covering the moves that belong to no repertoire.
 */
@Serializable
data class CoachLinesResponse(
  val repertoires: List<CoachRepertoireLines>,
  val untagged: List<String>,
)

/** Whether a request to add lines writes them. */
@Serializable
enum class CoachAddMode {
  /** Only report what [SAVE] would do. */
  @SerialName("preview") PREVIEW,

  /** Store the lines. */
  @SerialName("save") SAVE,
}

/** What to do with a new move to remember where the user already answers with another one. */
@Serializable
enum class CoachConflictPolicy {
  /** Report the conflict and store nothing. */
  @SerialName("refuse") REFUSE,

  /** Store the new move beside the other one. Training then accepts either. */
  @SerialName("keep_both") KEEP_BOTH,
}

/**
 * Body of `POST /v1/coach/lines`.
 *
 * @property repertoire Name of the repertoire the moves go to. It is created when it does not
 *   exist.
 * @property side The side the user plays. Its moves are the ones to remember.
 * @property pgn One or more games from the start position, variations included.
 */
@Serializable
data class CoachAddLinesRequest(
  val repertoire: String,
  val side: RepertoireColor,
  val pgn: String,
  val mode: CoachAddMode = CoachAddMode.PREVIEW,
  val onConflict: CoachConflictPolicy = CoachConflictPolicy.REFUSE,
)

/** What a request to add lines did. */
@Serializable
enum class CoachAddOutcome {
  /** Nothing was written, because the request asked for a preview. */
  @SerialName("preview") PREVIEW,

  /** Every move is stored. */
  @SerialName("saved") SAVED,

  /** Nothing was written, because of the reported conflicts. */
  @SerialName("refused") REFUSED,
}

/**
 * A new move to remember in a position the user already answers differently.
 *
 * @property line The numbered moves up to and including the new move.
 * @property otherAnswers The other moves to remember in the same position.
 */
@Serializable data class CoachConflict(val line: String, val otherAnswers: List<String>)

/**
 * Body of the answer to `POST /v1/coach/lines`. Each line ends with the move it stands for.
 *
 * @property added Moves the user did not hold.
 * @property promoted Moves the user held as moves to counter, now moves to remember.
 * @property alreadyKnown How many moves were already held and keep their marking.
 */
@Serializable
data class CoachAddLinesResponse(
  val outcome: CoachAddOutcome,
  val repertoireId: String,
  val added: List<String>,
  val promoted: List<String>,
  val alreadyKnown: Int,
  val conflicts: List<CoachConflict>,
)
