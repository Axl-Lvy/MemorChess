package proj.memorchess.axl.core.graph

import kotlin.time.Instant
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.WriteStamp
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceIdentity

/**
 * The user's manual holds, one stamped row per edge, kept apart from the derived move rows.
 *
 * @param deviceIdentity Stamps every hold this device writes.
 */
class ManualHoldStore(
  private val database: DatabaseQueryManager,
  private val deviceIdentity: DeviceIdentity,
) {

  /** The live manual hold on the edge from [origin] to [destination], or `null`. */
  suspend fun hold(origin: PositionKey, destination: PositionKey): DataManualHold? =
    database.getHold(origin, destination)

  /** The live manual holds on the edges arriving at [position], keyed by their origin. */
  suspend fun holdsInto(position: PositionKey): Map<PositionKey, DataManualHold> =
    database
      .getHoldsTouching(position)
      .filter { it.destination == position }
      .associateBy { it.origin }

  /** Writes a fresh manual hold at [marking] and queues it for push. Returns its stamp. */
  suspend fun write(
    origin: PositionKey,
    destination: PositionKey,
    move: String,
    marking: MoveMarking,
    updatedAt: Instant = DateUtil.now(),
  ): WriteStamp {
    val stamp = deviceIdentity.nextStamp()
    database.insertHold(
      DataManualHold(
        origin = origin,
        destination = destination,
        move = move,
        marking = marking,
        updatedAt = updatedAt,
        originDevice = stamp.originDevice,
        deviceSeq = stamp.deviceSeq,
      ),
    )
    return stamp
  }
}
