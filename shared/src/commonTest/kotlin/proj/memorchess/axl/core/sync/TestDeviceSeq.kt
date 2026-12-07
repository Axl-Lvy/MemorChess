package proj.memorchess.axl.core.sync

import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.START

internal class TestDeviceSeq {

  @Test
  fun deviceSeqEncodesAsItsBareNumber() {
    SYNC_JSON.encodeToString(DeviceSeq(42L)) shouldBe "42"
    SYNC_JSON.decodeFromString<DeviceSeq>("9223372036854775807") shouldBe DeviceSeq(Long.MAX_VALUE)
  }

  @Test
  fun deviceSeqOrdersByValue() {
    DeviceSeq.ERASE shouldBeLessThan DeviceSeq(1L)
    DeviceSeq(1L) shouldBeLessThan DeviceSeq(2L)
    DeviceSeq(5L).compareTo(DeviceSeq(5L)) shouldBe 0
  }

  @Test
  fun eraseIsTheZeroSeq() {
    DeviceSeq.ERASE.value shouldBe 0L
  }

  @Test
  fun aSyncRowCarriesItsSeqAsABareJsonNumber() {
    val row =
      EdgeSyncRow(
        origin = START,
        destination = AFTER_E4,
        move = "e4",
        marking = MoveMarking.TO_REMEMBER,
        isDeleted = false,
        updatedAt = Instant.fromEpochMilliseconds(1),
        originDevice = DeviceId("device-a"),
        deviceSeq = DeviceSeq(7L),
      )

    val json = SYNC_JSON.encodeToString(row)

    json shouldContain "\"deviceSeq\":7"
    SYNC_JSON.decodeFromString<EdgeSyncRow>(json) shouldBe row
  }
}
