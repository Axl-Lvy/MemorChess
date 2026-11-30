package proj.memorchess.axl.core.data

import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * A key awaiting the next sync push. Repeated edits to one key collapse into a single entry; the
 * pusher reads the current row at push time.
 */
sealed interface DirtyKey {

  /** A dirty position, keyed the same way the node row itself is. */
  data class NodeKey(val positionKey: PositionKey) : DirtyKey

  /**
   * A dirty move, keyed by its endpoints exactly like [DataMove.origin] and [DataMove.destination].
   */
  data class EdgeKey(val origin: PositionKey, val destination: PositionKey) : DirtyKey

  /** A dirty setting, keyed by its [proj.memorchess.axl.core.config.ConfigItem.name]. */
  data class SettingKey(val key: String) : DirtyKey

  /** A dirty repertoire registry row, keyed by its id. */
  data class RepertoireKey(val repertoireId: String) : DirtyKey

  /** A dirty tag, keyed by the edge's endpoints and the repertoire. */
  data class TagKey(
    val origin: PositionKey,
    val destination: PositionKey,
    val repertoireId: String,
  ) : DirtyKey
}

/**
 * An outbox row: a [DirtyKey] with the `deviceSeq` of the write it names. The pairing lets
 * [DatabaseQueryManager.clearDirty] spare a re-mark that landed after the read; `getOutbox` returns
 * entries ascending by [deviceSeq], which is the push order.
 */
data class OutboxEntry(val key: DirtyKey, val deviceSeq: DeviceSeq)
