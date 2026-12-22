package proj.memorchess.axl.server.dataapi

import kotlin.time.Instant
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.dataapi.CardCounts
import proj.memorchess.axl.core.dataapi.LinesResponse
import proj.memorchess.axl.core.dataapi.ProgressResponse
import proj.memorchess.axl.core.dataapi.RepertoireLines
import proj.memorchess.axl.core.dataapi.RepertoireProgress
import proj.memorchess.axl.core.dataapi.ReviewedCard
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.pgn.formatMoveText
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.sync.NodeSyncRow
import proj.memorchess.axl.server.sync.UserRows

/** A live position with at least one move to remember. */
private class Card(
  val node: NodeSyncRow,
  val answers: List<StoredMove>,
  val inRepertoires: Set<String>,
) {
  // An unknown name comes from a newer app, and reads as a new card there too.
  val phase: CardPhase = CardPhase.entries.firstOrNull { it.name == node.phase } ?: CardPhase.NEW
}

/** How the training of these rows stands at [now], with the [hardestLimit] hardest cards. */
internal fun UserRows.progress(now: Instant, hardestLimit: Int): ProgressResponse {
  val graph = StoredGraph(this)
  val cards = nodes.filter { !it.isDeleted }.mapNotNull { graph.cardOf(it) }
  return ProgressResponse(
    serverTime = now,
    cards = cards.counts(now),
    repertoires =
      liveRepertoires().map { repertoire ->
        RepertoireProgress(
          id = repertoire.id,
          name = repertoire.name,
          color = repertoire.color,
          cards = cards.filter { repertoire.id in it.inRepertoires }.counts(now),
        )
      },
    hardest = hardest(cards, hardestLimit).mapNotNull { it.toReviewedCard(graph) },
  )
}

/** The lines these rows store, repertoire by repertoire. */
internal fun UserRows.lines(): LinesResponse {
  val graph = StoredGraph(this)
  val repertoires = liveRepertoires()
  val ids = repertoires.mapTo(HashSet()) { it.id }
  val repertoiresOf =
    graph.moves.values.associateWith { move ->
      graph.tags[move.ends].orEmpty().map { it.repertoireId }.filter { it in ids }
    }
  fun linesOf(moves: Collection<StoredMove>) =
    graph.linesCovering(moves).map { it.toMoveText() }.sorted()
  return LinesResponse(
    repertoires =
      repertoires.map { repertoire ->
        RepertoireLines(
          id = repertoire.id,
          name = repertoire.name,
          color = repertoire.color,
          installed = repertoire.installedVersion != null,
          lines = linesOf(repertoiresOf.filterValues { repertoire.id in it }.keys),
        )
      },
    untagged = linesOf(repertoiresOf.filterValues { it.isEmpty() }.keys),
  )
}

private fun UserRows.liveRepertoires() = repertoires.filter { !it.isDeleted }.sortedBy { it.id }

private fun StoredGraph.cardOf(node: NodeSyncRow): Card? {
  val answers =
    answersAt(node.positionKey).ifEmpty {
      return null
    }
  val repertoires =
    answers.flatMapTo(sortedSetOf()) { answer ->
      tags[answer.ends].orEmpty().map { it.repertoireId }
    }
  return Card(node, answers, repertoires)
}

private fun List<Card>.counts(now: Instant): CardCounts {
  val byPhase = groupingBy { it.phase }.eachCount()
  return CardCounts(
    new = byPhase[CardPhase.NEW] ?: 0,
    learning = byPhase[CardPhase.LEARNING] ?: 0,
    review = byPhase[CardPhase.REVIEW] ?: 0,
    relearning = byPhase[CardPhase.RELEARNING] ?: 0,
    due = count { it.phase != CardPhase.NEW && it.node.dueDate <= now },
  )
}

private fun hardest(cards: List<Card>, limit: Int): List<Card> =
  cards
    .filter { it.node.lastReview != null }
    .sortedWith(
      compareByDescending<Card> { it.node.lapses }
        .thenByDescending { it.node.difficulty }
        .thenBy(PositionKey.ORDER) { it.node.positionKey },
    )
    .take(limit)

private fun Card.toReviewedCard(graph: StoredGraph): ReviewedCard? =
  node.lastReview?.let { lastReview ->
    ReviewedCard(
      position = GameEngine(node.positionKey).toFen(),
      line = graph.lineTo(node.positionKey)?.toMoveText(),
      answers = answers.map { it.san }.sorted(),
      repertoires = inRepertoires.toList(),
      phase = phase,
      dueDate = node.dueDate,
      lastReview = lastReview,
      reps = node.reps,
      lapses = node.lapses,
      difficulty = node.difficulty,
      stability = node.stability,
    )
  }

private fun List<StoredMove>.toMoveText(): String = formatMoveText(map { it.san })
