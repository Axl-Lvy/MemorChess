package proj.memorchess.axl.core.data

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5

/** Round-trips the FSRS [CardState] through the Room entity mapping, including the step. */
class TestNodeWithMovesMapping {

  private val due = Instant.parse("2026-05-20T10:00:00Z")

  private fun roundTrip(card: CardState): CardState {
    val dataNode =
      DataNode(
        AFTER_E4,
        PreviousAndNextMoves(),
        card,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    return NodeWithMoves.convertToEntity(dataNode).toStoredNode().cardState
  }

  @Test
  fun relearningStateSurvivesTheRoundTrip() {
    val card =
      CardState(
        dueDate = due,
        lastReview = due,
        firstReview = due,
        stability = 3.5,
        difficulty = 6.0,
        reps = 4,
        lapses = 2,
        phase = CardPhase.RELEARNING,
        step = 1,
      )
    roundTrip(card) shouldBe card
  }

  @Test
  fun moveCreatedAtSurvivesTheRoundTrip() {
    val createdAt = Instant.parse("2026-05-01T08:00:00Z")
    val move =
      DataMove(
        origin = AFTER_E4,
        destination = AFTER_E4_E5,
        move = "e4",
        isGood = true,
        createdAt = createdAt,
        updatedAt = due,
        holdStamp = null,
      )
    val roundTripped = MoveEntity.convertToEntity(move).toStoredMove()
    roundTripped.createdAt shouldBe createdAt
    roundTripped.updatedAt shouldBe due
  }

  @Test
  fun everyPhaseRoundTripsToItself() {
    for (phase in CardPhase.entries) {
      val card =
        CardState(
          dueDate = due,
          lastReview = due,
          firstReview = due,
          stability = 1.0,
          difficulty = 5.0,
          reps = 1,
          lapses = 0,
          phase = phase,
          step = 0,
        )
      roundTrip(card).phase shouldBe phase
    }
  }

  private val defaultCard =
    CardState(
      dueDate = due,
      lastReview = due,
      firstReview = due,
      stability = 1.0,
      difficulty = 5.0,
      reps = 1,
      lapses = 0,
      phase = CardPhase.NEW,
      step = 0,
    )

  private fun move(isGood: Boolean, isDeleted: Boolean = false) =
    DataMove(
      origin = AFTER_E4,
      destination = AFTER_E4_E5,
      move = "e4",
      isGood = isGood,
      isDeleted = isDeleted,
      holdStamp = null,
    )

  private fun hasGoodOutgoingAfterConversion(nextMoves: List<DataMove>): Boolean {
    val dataNode =
      DataNode(
        AFTER_E4,
        PreviousAndNextMoves(previousMoves = emptyList(), nextMoves = nextMoves),
        defaultCard,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    return NodeWithMoves.convertToEntity(dataNode).node.hasGoodOutgoing
  }

  /**
   * Regression: [GraphSerializer] leaves hasGoodOutgoing at its default, so the entity mapping must
   * derive it from the moves it holds.
   */
  @Test
  fun aGoodNonDeletedNextMoveMakesTheFlagTrueEvenWhenTheCallerOmittedIt() {
    hasGoodOutgoingAfterConversion(listOf(move(isGood = true))) shouldBe true
  }

  @Test
  fun noNextMovesMakesTheFlagFalse() {
    hasGoodOutgoingAfterConversion(emptyList()) shouldBe false
  }

  @Test
  fun aBadNextMoveAloneMakesTheFlagFalse() {
    hasGoodOutgoingAfterConversion(listOf(move(isGood = false))) shouldBe false
  }

  @Test
  fun aGoodButDeletedNextMoveMakesTheFlagFalse() {
    hasGoodOutgoingAfterConversion(listOf(move(isGood = true, isDeleted = true))) shouldBe false
  }

  @Test
  fun aMixOfDeletedGoodAndLiveGoodMovesMakesTheFlagTrue() {
    hasGoodOutgoingAfterConversion(
      listOf(move(isGood = true, isDeleted = true), move(isGood = false)),
    ) shouldBe false
    hasGoodOutgoingAfterConversion(
      listOf(move(isGood = true, isDeleted = true), move(isGood = true)),
    ) shouldBe true
  }

  @Test
  fun aCallerSuppliedTrueFlagIsIgnoredWhenNoMoveSupportsIt() {
    val dataNode =
      DataNode(
        AFTER_E4,
        PreviousAndNextMoves(),
        defaultCard,
        hasGoodOutgoing = true,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    NodeWithMoves.convertToEntity(dataNode).node.hasGoodOutgoing shouldBe false
  }
}
