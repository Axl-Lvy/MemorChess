package proj.memorchess.axl.core.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * DAO that reads and clears the five pending tables of the sync outbox. The node, move, repertoire,
 * and tag marks live in [NodeEntityDao] and [RepertoireDao], so they share a transaction with the
 * row they name.
 */
@Dao
interface PendingDao {

  /** Queues [settingKey] for push, keeping the higher `deviceSeq` on a repeat mark. */
  @Query(
    "INSERT INTO PendingSettingEntity (settingKey, deviceSeq) VALUES (:settingKey, :deviceSeq) " +
      "ON CONFLICT(settingKey) DO UPDATE SET deviceSeq = MAX(deviceSeq, excluded.deviceSeq)",
  )
  suspend fun markSettingPending(settingKey: String, deviceSeq: Long)

  /** Every node awaiting push. */
  @Query("SELECT * FROM PendingNodeEntity") suspend fun pendingNodes(): List<PendingNodeEntity>

  /** Every move awaiting push. */
  @Query("SELECT * FROM PendingMoveEntity") suspend fun pendingMoves(): List<PendingMoveEntity>

  /** Every repertoire awaiting push. */
  @Query("SELECT * FROM PendingRepertoireEntity")
  suspend fun pendingRepertoires(): List<PendingRepertoireEntity>

  /** Every tag awaiting push. */
  @Query("SELECT * FROM PendingTagEntity") suspend fun pendingTags(): List<PendingTagEntity>

  /** Every setting awaiting push. */
  @Query("SELECT * FROM PendingSettingEntity")
  suspend fun pendingSettings(): List<PendingSettingEntity>

  /** Removes the mark on [positionKey] unless a write newer than [pushedSeq] marked it again. */
  @Query(
    "DELETE FROM PendingNodeEntity WHERE positionKey = :positionKey AND deviceSeq <= :pushedSeq",
  )
  suspend fun clearNode(positionKey: ByteArray, pushedSeq: Long)

  /** Removes the mark on a move unless a write newer than [pushedSeq] marked it again. */
  @Query(
    "DELETE FROM PendingMoveEntity WHERE origin = :origin AND destination = :destination " +
      "AND deviceSeq <= :pushedSeq",
  )
  suspend fun clearMove(origin: ByteArray, destination: ByteArray, pushedSeq: Long)

  /** Removes the mark on [repertoireId] unless a write newer than [pushedSeq] marked it again. */
  @Query(
    "DELETE FROM PendingRepertoireEntity WHERE repertoireId = :repertoireId " +
      "AND deviceSeq <= :pushedSeq",
  )
  suspend fun clearRepertoire(repertoireId: String, pushedSeq: Long)

  /** Removes the mark on a tag unless a write newer than [pushedSeq] marked it again. */
  @Query(
    "DELETE FROM PendingTagEntity WHERE origin = :origin AND destination = :destination " +
      "AND repertoireId = :repertoireId AND deviceSeq <= :pushedSeq",
  )
  suspend fun clearTag(
    origin: ByteArray,
    destination: ByteArray,
    repertoireId: String,
    pushedSeq: Long,
  )

  /** Removes the mark on [settingKey] unless a write newer than [pushedSeq] marked it again. */
  @Query(
    "DELETE FROM PendingSettingEntity WHERE settingKey = :settingKey AND deviceSeq <= :pushedSeq",
  )
  suspend fun clearSetting(settingKey: String, pushedSeq: Long)

  /** Clears every pushed entry in [entries] in one transaction, sparing newer marks. */
  @Transaction
  suspend fun clearPushed(entries: Collection<OutboxEntry>) {
    for (entry in entries) {
      val seq = entry.deviceSeq.value
      when (val key = entry.key) {
        is DirtyKey.NodeKey -> clearNode(PositionKeyCodec.encode(key.positionKey), seq)
        is DirtyKey.EdgeKey ->
          clearMove(
            PositionKeyCodec.encode(key.origin),
            PositionKeyCodec.encode(key.destination),
            seq,
          )
        is DirtyKey.RepertoireKey -> clearRepertoire(key.repertoireId, seq)
        is DirtyKey.TagKey ->
          clearTag(
            PositionKeyCodec.encode(key.origin),
            PositionKeyCodec.encode(key.destination),
            key.repertoireId,
            seq,
          )
        is DirtyKey.SettingKey -> clearSetting(key.key, seq)
      }
    }
  }

  /** Hard wipes the pending nodes. */
  @Query("DELETE FROM PendingNodeEntity") suspend fun eraseNodes()

  /** Hard wipes the pending moves. */
  @Query("DELETE FROM PendingMoveEntity") suspend fun eraseMoves()

  /** Hard wipes the pending repertoires. */
  @Query("DELETE FROM PendingRepertoireEntity") suspend fun eraseRepertoires()

  /** Hard wipes the pending tags. */
  @Query("DELETE FROM PendingTagEntity") suspend fun eraseTags()

  /** Hard wipes the pending settings. */
  @Query("DELETE FROM PendingSettingEntity") suspend fun eraseSettings()

  /** Hard wipes every pending table. */
  @Transaction
  suspend fun eraseAll() {
    eraseNodes()
    eraseMoves()
    eraseRepertoires()
    eraseTags()
    eraseSettings()
  }
}
