package proj.memorchess.axl.core.data

import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/** The install that made a write and that install's write counter at the time. */
data class WriteStamp(val originDevice: DeviceId, val deviceSeq: DeviceSeq)
