package proj.memorchess.axl.core.sync

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.data.DataEdgeRepertoireTag
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.START

class TestSyncRowMappers {

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  @Test
  fun dataNodeRoundTripsThroughNodeSyncRow() {
    val node =
      DataNode(
        positionKey = START,
        previousAndNextMoves = PreviousAndNextMoves(),
        cardState =
          CardState(
            dueDate = now,
            lastReview = now,
            firstReview = now,
            stability = 1.5,
            difficulty = 3.2,
            reps = 4,
            lapses = 1,
            phase = CardPhase.REVIEW,
            step = 2,
          ),
        depth = 7,
        updatedAt = now,
        isDeleted = false,
        hasMoveToRemember = true,
        createdAt = now,
        originDevice = DeviceId("device-1"),
        deviceSeq = DeviceSeq(9L),
      )

    val row = node.toNodeSyncRow()
    val roundTripped =
      row.toDataNode(
        existingMoves = node.previousAndNextMoves,
        existingDepth = node.depth,
        existingHasMoveToRemember = node.hasMoveToRemember,
        existingCreatedAt = node.createdAt,
      )

    // DataNode.equals() ignores depth, hasMoveToRemember, createdAt, originDevice, deviceSeq and
    // updatedAt, so a plain equality check would miss a dropped column. Check them explicitly.
    roundTripped shouldBe node
    roundTripped.depth shouldBe node.depth
    roundTripped.hasMoveToRemember shouldBe node.hasMoveToRemember
    roundTripped.createdAt shouldBe node.createdAt
    roundTripped.originDevice shouldBe node.originDevice
    roundTripped.deviceSeq shouldBe node.deviceSeq
    roundTripped.updatedAt shouldBe node.updatedAt
    roundTripped.cardState shouldBe node.cardState
    row.positionKey shouldBe START
    row.phase shouldBe "REVIEW"
  }

  @Test
  fun tagMoveAndMarkingSurviveBothDirections() {
    val tag =
      DataEdgeRepertoireTag(
        AFTER_E4,
        AFTER_E4_E5,
        repertoireId = "london",
        move = "d4",
        marking = MoveMarking.TO_REMEMBER,
        updatedAt = now,
        originDevice = DeviceId("device-1"),
        deviceSeq = DeviceSeq(2L),
      )

    tag.toEdgeRepertoireTagSyncRow().toDataEdgeRepertoireTag() shouldBe tag
  }

  @Test
  fun repertoireInstalledVersionSurvivesBothDirections() {
    val repertoire =
      DataRepertoire(
        id = "london",
        name = "London",
        color = null,
        installedVersion = 2,
        updatedAt = now,
        originDevice = DeviceId("device-1"),
        deviceSeq = DeviceSeq(2L),
      )

    repertoire.toRepertoireSyncRow().toDataRepertoire() shouldBe repertoire
  }

  @Test
  fun unrecognizedPhaseFallsBackToNew() {
    val row =
      NodeSyncRow(
        positionKey = AFTER_D4,
        dueDate = now,
        lastReview = null,
        firstReview = null,
        stability = 0.0,
        difficulty = 0.0,
        reps = 0,
        lapses = 0,
        phase = "NOT_A_REAL_PHASE",
        step = 0,
        isDeleted = false,
        updatedAt = now,
        originDevice = DeviceId("d"),
        deviceSeq = DeviceSeq(1L),
      )

    val node =
      row.toDataNode(
        PreviousAndNextMoves(),
        existingDepth = 0,
        existingHasMoveToRemember = false,
        existingCreatedAt = now,
      )

    node.cardState.phase shouldBe CardPhase.NEW
  }

  private fun hold(isDeleted: Boolean = false, marking: MoveMarking = MoveMarking.TO_REMEMBER) =
    DataManualHold(
      origin = AFTER_E4,
      destination = AFTER_E4_E5,
      move = "e5",
      marking = marking,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(3L),
    )

  @Test
  fun aHoldMapsToAnEdgeRowWithItsStamp() {
    val row = hold(marking = MoveMarking.TO_COUNTER).toEdgeSyncRow()

    row shouldBe
      EdgeSyncRow(
        AFTER_E4,
        AFTER_E4_E5,
        "e5",
        MoveMarking.TO_COUNTER,
        false,
        now,
        TEST_DEVICE,
        DeviceSeq(3L),
      )
  }

  @Test
  fun aHoldTombstoneMapsToADeletedEdgeRow() {
    val row = hold(isDeleted = true, marking = MoveMarking.TO_COUNTER).toEdgeSyncRow()

    row.isDeleted shouldBe true
    row.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun aPulledEdgeRowRebuildsTheHold() {
    val row =
      EdgeSyncRow(
        AFTER_E4,
        AFTER_E4_E5,
        "e5",
        MoveMarking.TO_REMEMBER,
        false,
        now,
        TEST_DEVICE,
        DeviceSeq(3L),
      )

    row.toDataManualHold() shouldBe hold()
  }
}
