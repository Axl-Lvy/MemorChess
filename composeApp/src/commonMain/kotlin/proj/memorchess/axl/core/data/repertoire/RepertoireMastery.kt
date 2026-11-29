package proj.memorchess.axl.core.data.repertoire

import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.RepertoireMasterySnapshot
import proj.memorchess.axl.core.graph.RepertoireTagStore

/** A repertoire's "N of M positions solid" mastery, for the resume card. */
internal data class RepertoireMastery(
  val repertoireName: String,
  val solidCount: Int,
  val totalCount: Int,
) {

  /** Percentage of solid positions, rounded. */
  val solidPercent: Int
    get() = if (totalCount == 0) 0 else (solidCount * 100 + totalCount / 2) / totalCount
}

/** Mastery of the most recently trained repertoire, or `null` if none has been trained. */
internal suspend fun mostRecentRepertoireMastery(tagStore: RepertoireTagStore): RepertoireMastery? {
  val repertoires = tagStore.repertoires()
  if (repertoires.isEmpty()) return null
  val snapshots = tagStore.masterySnapshots()
  val (repertoire, snapshot) =
    repertoires
      .mapNotNull { repertoire -> snapshots[repertoire.id]?.let { repertoire to it } }
      .filter { (_, snapshot) -> snapshot.lastReview != null }
      .sortedWith(
        compareByDescending<Pair<DataRepertoire, RepertoireMasterySnapshot>> {
            it.second.lastReview
          }
          .thenBy { it.first.name },
      )
      .firstOrNull() ?: return null
  return RepertoireMastery(
    repertoireName = repertoire.name,
    solidCount = snapshot.solidCount,
    totalCount = snapshot.totalCount,
  )
}
