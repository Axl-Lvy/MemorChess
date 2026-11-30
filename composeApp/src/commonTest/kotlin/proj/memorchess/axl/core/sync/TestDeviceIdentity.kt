package proj.memorchess.axl.core.sync

import io.kotest.matchers.longs.shouldBeExactly
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.test_util.TestSettings

class TestDeviceIdentity {

  @kotlin.test.Test
  fun `ephemeral instances have distinct origin devices`() {
    val a = DeviceIdentity.ephemeral()
    val b = DeviceIdentity.ephemeral()

    a.originDevice shouldNotBe b.originDevice
  }

  @kotlin.test.Test
  fun `nextStamp carries this device and a fresh seq`() = runTest {
    val identity = DeviceIdentity.ephemeral()

    val first = identity.nextStamp()
    val second = identity.nextStamp()

    first.originDevice shouldBe identity.originDevice
    second.originDevice shouldBe identity.originDevice
    second.deviceSeq.value shouldBeGreaterThan first.deviceSeq.value
  }

  @kotlin.test.Test
  fun `the first allocated sequence is exactly one and never zero`() = runTest {
    val identity = DeviceIdentity.ephemeral()

    val first = identity.nextDeviceSeq()

    first.value shouldBeExactly 1L
  }

  @kotlin.test.Test
  fun `nextDeviceSeq strictly increases`() = runTest {
    val identity = DeviceIdentity.ephemeral()

    val first = identity.nextDeviceSeq()
    val second = identity.nextDeviceSeq()
    val third = identity.nextDeviceSeq()

    first.value shouldBeExactly 1L
    second.value shouldBeExactly 2L
    third.value shouldBeExactly 3L
  }

  @kotlin.test.Test
  fun `persisted origin device survives a fresh instance over the same settings`() {
    val settings = TestSettings()
    val first = DeviceIdentity.persisted(settings)
    val originDevice = first.originDevice

    val second = DeviceIdentity.persisted(settings)

    second.originDevice shouldBe originDevice
  }

  @kotlin.test.Test
  fun `a persisted origin device that is not a canonical UUID is replaced and persisted`() {
    val settings = TestSettings()
    settings.putString("sync.originDevice", "not-a-uuid")

    val replaced = DeviceIdentity.persisted(settings).originDevice

    DeviceId.parseOrNull(replaced.value) shouldBe replaced
    DeviceIdentity.persisted(settings).originDevice shouldBe replaced
  }

  @kotlin.test.Test
  fun `a fresh instance over the same settings never reuses a number already handed out`() =
    runTest {
      val settings = TestSettings()
      val first = DeviceIdentity.persisted(settings)
      first.nextDeviceSeq()
      val lastAllocated = first.nextDeviceSeq()

      val second = DeviceIdentity.persisted(settings)

      // Only block boundaries persist, so a fresh instance resumes above every handed-out number.
      second.nextDeviceSeq().value shouldBeGreaterThan lastAllocated.value
    }

  @kotlin.test.Test
  fun `the reservation boundary is persisted before the first number in a block is handed out`() =
    runTest {
      val settings = TestSettings()
      val identity = DeviceIdentity.persisted(settings)

      identity.nextDeviceSeq()

      // The durable boundary sits above the last number handed out, so blocks are reserved.
      settings.getLong("sync.deviceSeq", 0L) shouldBeGreaterThan 1L
    }

  @kotlin.test.Test
  fun `ephemeral deviceSeq is never persisted`() = runTest {
    val settings = TestSettings()

    DeviceIdentity.ephemeral().nextDeviceSeq()

    settings.size shouldBe 0
  }

  @kotlin.test.Test
  fun `a large prior sequence continues strictly increasing after a restart`() = runTest {
    val settings = TestSettings()
    settings.putLong("sync.deviceSeq", 1_000_000_000_000L)
    val identity = DeviceIdentity.persisted(settings)

    val next = identity.nextDeviceSeq()

    next.value shouldBeExactly 1_000_000_000_001L
  }
}
