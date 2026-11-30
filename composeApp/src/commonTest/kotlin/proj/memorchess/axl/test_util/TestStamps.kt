package proj.memorchess.axl.test_util

import proj.memorchess.axl.core.data.WriteStamp
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/** The device that test rows are written by, unless a test needs a second one. */
val TEST_DEVICE: DeviceId = DeviceId("test-device")

/** A stamp from [TEST_DEVICE] at [seq]. */
fun testStamp(seq: Long = 1L): WriteStamp = WriteStamp(TEST_DEVICE, DeviceSeq(seq))
