package proj.memorchess.axl.core.data

import kotlin.time.Instant

/**
 * A repertoire's mastery over its trainable positions.
 *
 * @property solidCount Positions whose card has graduated to a review phase.
 * @property totalCount Every trainable position of the repertoire.
 * @property lastReview Latest review among them, or `null` if none was reviewed.
 */
data class RepertoireMasterySnapshot(
  val solidCount: Int,
  val totalCount: Int,
  val lastReview: Instant?,
)
