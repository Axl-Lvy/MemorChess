package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A [NodeEntity] row awaiting push, with the `deviceSeq` of the write that marked it. */
@Entity(tableName = "PendingNodeEntity")
data class PendingNodeEntity(@PrimaryKey val positionKey: ByteArray, val deviceSeq: Long) {

  /** The outbox entry this row stands for. */
  fun toOutboxEntry(): OutboxEntry =
    OutboxEntry(DirtyKey.NodeKey(PositionKeyCodec.decode(positionKey)), deviceSeq)
}

/** A [MoveEntity] row awaiting push, with the `deviceSeq` of the write that marked it. */
@Entity(tableName = "PendingMoveEntity", primaryKeys = ["origin", "destination"])
data class PendingMoveEntity(
  val origin: ByteArray,
  val destination: ByteArray,
  val deviceSeq: Long,
) {

  /** The outbox entry this row stands for. */
  fun toOutboxEntry(): OutboxEntry =
    OutboxEntry(
      DirtyKey.EdgeKey(PositionKeyCodec.decode(origin), PositionKeyCodec.decode(destination)),
      deviceSeq,
    )
}

/** A [RepertoireEntity] row awaiting push, with the `deviceSeq` of the write that marked it. */
@Entity(tableName = "PendingRepertoireEntity")
data class PendingRepertoireEntity(@PrimaryKey val repertoireId: String, val deviceSeq: Long) {

  /** The outbox entry this row stands for. */
  fun toOutboxEntry(): OutboxEntry = OutboxEntry(DirtyKey.RepertoireKey(repertoireId), deviceSeq)
}

/**
 * An [EdgeRepertoireTagEntity] row awaiting push, with the `deviceSeq` of the write that marked it.
 */
@Entity(tableName = "PendingTagEntity", primaryKeys = ["origin", "destination", "repertoireId"])
data class PendingTagEntity(
  val origin: ByteArray,
  val destination: ByteArray,
  val repertoireId: String,
  val deviceSeq: Long,
) {

  /** The outbox entry this row stands for. */
  fun toOutboxEntry(): OutboxEntry =
    OutboxEntry(
      DirtyKey.TagKey(
        PositionKeyCodec.decode(origin),
        PositionKeyCodec.decode(destination),
        repertoireId,
      ),
      deviceSeq,
    )
}

/** A setting awaiting push, keyed by its config item name, with the `deviceSeq` of its stamp. */
@Entity(tableName = "PendingSettingEntity")
data class PendingSettingEntity(@PrimaryKey val settingKey: String, val deviceSeq: Long) {

  /** The outbox entry this row stands for. */
  fun toOutboxEntry(): OutboxEntry = OutboxEntry(DirtyKey.SettingKey(settingKey), deviceSeq)
}
