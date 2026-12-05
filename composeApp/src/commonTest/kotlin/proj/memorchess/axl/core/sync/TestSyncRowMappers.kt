package proj.memorchess.axl.core.sync

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.data.DataEdgeRepertoireTag
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.WriteStamp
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
        hasGoodOutgoing = true,
        createdAt = now,
        originDevice = DeviceId("device-1"),
        deviceSeq = DeviceSeq(9L),
      )

    val row = node.toNodeSyncRow()
    val roundTripped =
      row.toDataNode(
        existingMoves = node.previousAndNextMoves,
        existingDepth = node.depth,
        existingHasGoodOutgoing = node.hasGoodOutgoing,
        existingCreatedAt = node.createdAt,
      )

    // DataNode.equals() ignores depth, hasGoodOutgoing, createdAt, originDevice, deviceSeq and
    // updatedAt, so a plain equality check would miss a dropped column. Check them explicitly.
    roundTripped shouldBe node
    roundTripped.depth shouldBe node.depth
    roundTripped.hasGoodOutgoing shouldBe node.hasGoodOutgoing
    roundTripped.createdAt shouldBe node.createdAt
    roundTripped.originDevice shouldBe node.originDevice
    roundTripped.deviceSeq shouldBe node.deviceSeq
    roundTripped.updatedAt shouldBe node.updatedAt
    roundTripped.cardState shouldBe node.cardState
    row.positionKey shouldBe START
    row.phase shouldBe "REVIEW"
  }

  @Test
  fun dataMoveRoundTripsThroughEdgeSyncRow() {
    val move =
      DataMove(
        origin = AFTER_E4,
        destination = AFTER_E4_E5,
        move = "e4",
        isGood = true,
        ownIsGood = true,
        isDeleted = false,
        updatedAt = now,
        holdStamp = WriteStamp(DeviceId("device-1"), DeviceSeq(3L)),
      )

    val row = move.toEdgeSyncRow()!!
    val roundTripped = row.toDataMove()

    // DataMove.equals() deliberately excludes holdStamp/updatedAt/createdAt.
    roundTripped shouldBe move
    roundTripped.holdStamp shouldBe move.holdStamp
    roundTripped.updatedAt shouldBe move.updatedAt
    row.origin shouldBe AFTER_E4
  }

  @Test
  fun aMoveNeverHeldManuallyHasNoEdgeSyncRow() {
    val move =
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        holdStamp = null,
      )

    move.toEdgeSyncRow() shouldBe null
  }

  @Test
  fun aMoveWithAHoldStampMapsItsStamp() {
    val move =
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        ownIsGood = true,
        holdStamp = WriteStamp(TEST_DEVICE, DeviceSeq(3L)),
      )

    val row = move.toEdgeSyncRow()!!

    row.originDevice shouldBe TEST_DEVICE
    row.deviceSeq shouldBe DeviceSeq(3L)
  }

  @Test
  fun aPulledEdgeRowRebuildsTheHoldStamp() {
    val row =
      EdgeSyncRow(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        isDeleted = false,
        now,
        DeviceId("device-2"),
        DeviceSeq(8L),
      )

    row.toDataMove().holdStamp shouldBe WriteStamp(DeviceId("device-2"), DeviceSeq(8L))
  }

  @Test
  fun anEdgeSyncRowCarriesTheOwnMarkingNotTheEffectiveOne() {
    val move =
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        ownIsGood = false,
        holdStamp = WriteStamp(DeviceId("device-1"), DeviceSeq(3L)),
      )

    val row = move.toEdgeSyncRow()!!

    row.isGood shouldBe false
    row.isDeleted shouldBe false
  }

  @Test
  fun aMoveWhoseManualHoldWasRemovedMapsToATombstone() {
    val move =
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        ownIsGood = null,
        holdStamp = WriteStamp(DeviceId("device-1"), DeviceSeq(3L)),
      )

    move.toEdgeSyncRow()!!.isDeleted shouldBe true
  }

  @Test
  fun aPulledManualHoldBecomesTheOwnMarking() {
    val row =
      EdgeSyncRow(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = false,
        isDeleted = false,
        now,
        DeviceId("device-1"),
        DeviceSeq(3L),
      )

    row.toDataMove().ownIsGood shouldBe false
    row.copy(isDeleted = true).toDataMove().ownIsGood shouldBe null
  }

  @Test
  fun tagMoveAndMarkingSurviveBothDirections() {
    val tag =
      DataEdgeRepertoireTag(
        AFTER_E4,
        AFTER_E4_E5,
        repertoireId = "london",
        move = "d4",
        isGood = true,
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
        existingHasGoodOutgoing = false,
        existingCreatedAt = now,
      )

    node.cardState.phase shouldBe CardPhase.NEW
  }

  private fun hold(isDeleted: Boolean = false, isGood: Boolean = true) =
    DataManualHold(
      origin = AFTER_E4,
      destination = AFTER_E4_E5,
      move = "e5",
      isGood = isGood,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(3L),
    )

  @Test
  fun aHoldMapsToAnEdgeRowWithItsStamp() {
    val row = hold(isGood = false).toEdgeSyncRow()

    row shouldBe
      EdgeSyncRow(AFTER_E4, AFTER_E4_E5, "e5", false, false, now, TEST_DEVICE, DeviceSeq(3L))
  }

  @Test
  fun aHoldTombstoneMapsToADeletedEdgeRow() {
    val row = hold(isDeleted = true, isGood = false).toEdgeSyncRow()

    row.isDeleted shouldBe true
    row.isGood shouldBe false
  }

  @Test
  fun aPulledEdgeRowRebuildsTheHold() {
    val row = EdgeSyncRow(AFTER_E4, AFTER_E4_E5, "e5", true, false, now, TEST_DEVICE, DeviceSeq(3L))

    row.toDataManualHold() shouldBe hold()
  }
}
