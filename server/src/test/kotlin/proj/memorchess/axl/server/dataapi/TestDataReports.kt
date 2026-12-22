package proj.memorchess.axl.server.dataapi

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.dataapi.CardCounts
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.testpositions.TestPositions.after

class TestDataReports {

  private val reviewed = SAMPLE_NOW - 3.days
  private val noCard = CardCounts(new = 0, learning = 0, review = 0, relearning = 0, due = 0)

  @Test
  fun `an account with no row has no card and no line`() {
    val progress = rows().progress(SAMPLE_NOW, 20)
    val lines = rows().lines()

    progress.cards shouldBe noCard
    progress.repertoires.shouldBeEmpty()
    progress.hardest.shouldBeEmpty()
    lines.repertoires.shouldBeEmpty()
    lines.untagged.shouldBeEmpty()
  }

  @Test
  fun `only a live position with a move to remember is a card`() {
    val rows =
      rows(
        nodes =
          listOf(
            node(after()),
            node(after("e4")),
            node(after("e4", "e5")),
            node(after("d4"), isDeleted = true),
          ),
        edges =
          listOf(
            hold("e4"),
            hold("e4", "e5", marking = MoveMarking.TO_COUNTER),
            hold("e4", "e5", "f4", isDeleted = true),
            hold("d4", "d5"),
          ),
      )

    rows.progress(SAMPLE_NOW, 20).cards shouldBe noCard.copy(new = 1)
  }

  @Test
  fun `an installed move is a card and a manual marking wins over it`() {
    val installed = tag("london", "e4", marking = MoveMarking.TO_REMEMBER)

    val byInstall = rows(nodes = listOf(node(after())), tags = listOf(installed))
    val overridden =
      rows(
        nodes = listOf(node(after())),
        edges = listOf(hold("e4", marking = MoveMarking.TO_COUNTER)),
        tags = listOf(installed),
      )

    byInstall.progress(SAMPLE_NOW, 20).cards.new shouldBe 1
    overridden.progress(SAMPLE_NOW, 20).cards.new shouldBe 0
  }

  @Test
  fun `cards are counted by phase and an unknown phase counts as new`() {
    val phases = listOf("NEW", "LEARNING", "REVIEW", "RELEARNING", "FROM_THE_FUTURE")
    val firstMoves = listOf("a3", "b3", "c3", "d3", "e3")
    val later = SAMPLE_NOW + 1.days
    val rows =
      rows(
        nodes =
          firstMoves.zip(phases) { move, phase ->
            node(after(move), phase = phase, dueDate = later)
          },
        edges = firstMoves.map { hold(it, "e5") },
      )

    rows.progress(SAMPLE_NOW, 20).cards shouldBe
      CardCounts(new = 2, learning = 1, review = 1, relearning = 1, due = 0)
  }

  @Test
  fun `a reviewed card is due from its due date on and a new card never is`() {
    val rows =
      rows(
        nodes =
          listOf(
            node(after(), dueDate = SAMPLE_NOW - 1.days),
            node(after("a3"), lastReview = reviewed, dueDate = SAMPLE_NOW - 1.milliseconds),
            node(after("b3"), lastReview = reviewed, dueDate = SAMPLE_NOW),
            node(after("c3"), lastReview = reviewed, dueDate = SAMPLE_NOW + 1.milliseconds),
          ),
        edges = listOf(hold("e4"), hold("a3", "e5"), hold("b3", "e5"), hold("c3", "e5")),
      )

    rows.progress(SAMPLE_NOW, 20).cards.due shouldBe 2
  }

  @Test
  fun `a card counts in each live repertoire that tags its answer`() {
    val rows =
      rows(
        nodes = listOf(node(after()), node(after("e4", "e5"))),
        edges = listOf(hold("e4"), hold("e4", "e5", "f4")),
        repertoires =
          listOf(repertoire("vienna"), repertoire("gambits"), repertoire("old", isDeleted = true)),
        tags =
          listOf(
            tag("vienna", "e4"),
            tag("gambits", "e4"),
            tag("gambits", "e4", "e5", "f4"),
            tag("vienna", "e4", "e5", "f4", isDeleted = true),
            tag("old", "e4"),
          ),
      )

    rows.progress(SAMPLE_NOW, 20).repertoires.map { it.id to it.cards.new } shouldBe
      listOf("gambits" to 2, "vienna" to 1)
  }

  @Test
  fun `the hardest cards have the most lapses then the highest difficulty`() {
    val rows =
      rows(
        nodes =
          listOf(
            node(after("a3"), lastReview = reviewed, lapses = 1, difficulty = 9.0),
            node(after("b3"), lastReview = reviewed, lapses = 4, difficulty = 2.0),
            node(after("c3"), lastReview = reviewed, lapses = 4, difficulty = 7.0),
            node(after("d3"), lapses = 9),
          ),
        edges =
          listOf("a3", "b3", "c3", "d3").map { hold(it, "e5") } +
            listOf("a3", "b3", "c3").map { hold(it, marking = MoveMarking.TO_COUNTER) },
      )

    fun hardest(limit: Int) = rows.progress(SAMPLE_NOW, limit).hardest.map { it.line }

    hardest(20) shouldBe listOf("1. c3", "1. b3", "1. a3")
    hardest(2) shouldBe listOf("1. c3", "1. b3")
    hardest(1) shouldBe listOf("1. c3")
  }

  @Test
  fun `a hard card names its position and its line and its answers`() {
    val rows =
      rows(
        nodes = listOf(node(after("e4", "e5"), lastReview = reviewed, phase = "RELEARNING")),
        edges =
          listOf(
            hold("e4"),
            hold("e4", "e5", marking = MoveMarking.TO_COUNTER),
            hold("e4", "e5", "f4"),
            hold("e4", "e5", "Bc4"),
          ),
        tags = listOf(tag("kings-gambit", "e4", "e5", "f4")),
      )

    val card = rows.progress(SAMPLE_NOW, 20).hardest.single()

    card.position.value.substringBefore(' ') shouldBe
      "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR"
    card.line shouldBe "1. e4 e5"
    card.answers shouldBe listOf("Bc4", "f4")
    card.repertoires shouldBe listOf("kings-gambit")
    card.phase shouldBe CardPhase.RELEARNING
    card.lastReview shouldBe reviewed
  }

  @Test
  fun `the start position has an empty line and an unconnected card has none`() {
    val rows =
      rows(
        nodes =
          listOf(
            node(after(), lastReview = reviewed, lapses = 1),
            node(after("d4", "d5"), lastReview = reviewed),
          ),
        edges = listOf(hold("e4"), hold("d4", "d5", "c4")),
      )

    rows.progress(SAMPLE_NOW, 20).hardest.map { it.line } shouldBe listOf("", null)
  }

  @Test
  fun `lines are given per repertoire without the beginnings of longer ones`() {
    val counter = MoveMarking.TO_COUNTER
    val moves =
      listOf(
        listOf("e4"),
        listOf("e4", "e5"),
        listOf("e4", "e5", "f4"),
        listOf("e4", "c5"),
        listOf("e4", "c5", "b4"),
      )
    val rows =
      rows(
        edges =
          moves.map {
            hold(
              *it.toTypedArray(),
              marking = if (it.size % 2 == 0) counter else MoveMarking.TO_REMEMBER,
            )
          },
        repertoires = listOf(repertoire("gambits"), repertoire("catalog", installedVersion = 3)),
        tags = moves.take(3).map { tag("gambits", *it.toTypedArray()) },
      )

    val lines = rows.lines()

    lines.repertoires.map { Triple(it.id, it.installed, it.lines) } shouldBe
      listOf(
        Triple("catalog", true, emptyList()),
        Triple("gambits", false, listOf("1. e4 e5 2. f4")),
      )
    lines.untagged shouldBe listOf("1. e4 c5 2. b4")
  }

  @Test
  fun `a move whose repertoires are all deleted is untagged`() {
    val rows =
      rows(
        edges = listOf(hold("e4")),
        repertoires = listOf(repertoire("old", isDeleted = true)),
        tags = listOf(tag("old", "e4")),
      )

    rows.lines().untagged shouldBe listOf("1. e4")
  }

  @Test
  fun `every move of a transposition is covered`() {
    val rows =
      rows(
        edges =
          listOf(
            hold("Nf3"),
            hold("Nf3", "Nf6"),
            hold("Nf3", "Nf6", "g3"),
            hold("g3"),
            hold("g3", "Nf6"),
            hold("g3", "Nf6", "Nf3"),
            hold("g3", "Nf6", "Nf3", "g6"),
          ),
      )

    val lines = rows.lines().untagged

    lines.size shouldBe 2
    lines.count { it.endsWith("g6") } shouldBe 1
    lines.count { it.startsWith("1. Nf3 Nf6 2. g3") } shouldBe 1
    lines.count { it.startsWith("1. g3 Nf6 2. Nf3") } shouldBe 1
  }
}
