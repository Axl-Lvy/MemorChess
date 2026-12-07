package proj.memorchess.axl.test_util

import kotlin.time.Instant
import proj.memorchess.axl.core.data.DataEdgeRepertoireTag
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.DirtyKey
import proj.memorchess.axl.core.data.OutboxEntry
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.PruneImpact
import proj.memorchess.axl.core.data.RepertoireMasterySnapshot
import proj.memorchess.axl.core.data.SchedulingCounts
import proj.memorchess.axl.core.data.ScopedSchedulingCounts
import proj.memorchess.axl.core.data.TaggedEdge
import proj.memorchess.axl.core.graph.TrainingEntry
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * [DatabaseQueryManager] decorator that counts [getPosition] calls per position, for cache hit and
 * miss assertions. Other operations delegate unchanged.
 */
class CountingDatabaseQueryManager(private val delegate: DatabaseQueryManager) :
  DatabaseQueryManager {

  /** Number of [getPosition] calls received per position key. */
  val getPositionCalls: MutableMap<PositionKey, Int> = mutableMapOf()

  /** Total number of [getPosition] calls across every key. */
  val totalGetPositionCalls: Int
    get() = getPositionCalls.values.sum()

  override suspend fun getPosition(positionKey: PositionKey): DataNode? {
    getPositionCalls[positionKey] = (getPositionCalls[positionKey] ?: 0) + 1
    return delegate.getPosition(positionKey)
  }

  override suspend fun getNodesPage(cursor: PositionKey?, limit: Int) =
    delegate.getNodesPage(cursor, limit)

  override suspend fun deletePosition(
    position: PositionKey,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) = delegate.deletePosition(position, originDevice, deviceSeq, updatedAt)

  override suspend fun deleteMove(
    origin: PositionKey,
    move: String,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) = delegate.deleteMove(origin, move, originDevice, deviceSeq, updatedAt)

  override suspend fun eraseAll() = delegate.eraseAll()

  override suspend fun insertNodes(vararg positions: DataNode) = delegate.insertNodes(*positions)

  override suspend fun nextReadyLearningCard(
    now: Instant,
    repertoireId: String?,
    lastReviewedSince: Instant?,
  ): TrainingEntry? = delegate.nextReadyLearningCard(now, repertoireId, lastReviewedSince)

  override suspend fun nextPendingLearningCard(
    now: Instant,
    repertoireId: String?,
    lastReviewedSince: Instant?,
  ): TrainingEntry? = delegate.nextPendingLearningCard(now, repertoireId, lastReviewedSince)

  override suspend fun nextDueReviewCard(
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? = delegate.nextDueReviewCard(dayEndExclusive, repertoireId)

  override suspend fun nextDueNewCard(
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? = delegate.nextDueNewCard(dayEndExclusive, repertoireId)

  override suspend fun getSchedulingCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
  ): SchedulingCounts = delegate.getSchedulingCounts(dayStart, dayEndExclusive)

  override suspend fun getScopedCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
    repertoireId: String,
  ): ScopedSchedulingCounts = delegate.getScopedCounts(dayStart, dayEndExclusive, repertoireId)

  override suspend fun findEligibleAmong(
    keys: List<PositionKey>,
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? = delegate.findEligibleAmong(keys, dayEndExclusive, repertoireId)

  override suspend fun pruneImpact(key: PositionKey, cap: Int): PruneImpact =
    delegate.pruneImpact(key, cap)

  override suspend fun markDirty(key: DirtyKey, deviceSeq: DeviceSeq) =
    delegate.markDirty(key, deviceSeq)

  override suspend fun markAllLiveDirty(deviceSeq: DeviceSeq) = delegate.markAllLiveDirty(deviceSeq)

  override suspend fun getOutbox(): List<OutboxEntry> = delegate.getOutbox()

  override suspend fun clearDirty(entries: Collection<OutboxEntry>) = delegate.clearDirty(entries)

  override suspend fun getPositionIncludingDeleted(positionKey: PositionKey): DataNode? =
    delegate.getPositionIncludingDeleted(positionKey)

  override suspend fun applyRemoteNode(node: DataNode) = delegate.applyRemoteNode(node)

  override suspend fun writeDerivedMove(move: DataMove) = delegate.writeDerivedMove(move)

  override suspend fun removeDerivedMove(origin: PositionKey, destination: PositionKey) =
    delegate.removeDerivedMove(origin, destination)

  override suspend fun getRepertoire(id: String): DataRepertoire? = delegate.getRepertoire(id)

  override suspend fun getRepertoireIncludingDeleted(id: String): DataRepertoire? =
    delegate.getRepertoireIncludingDeleted(id)

  override suspend fun getRepertoires(): List<DataRepertoire> = delegate.getRepertoires()

  override suspend fun insertRepertoire(repertoire: DataRepertoire) =
    delegate.insertRepertoire(repertoire)

  override suspend fun applyRemoteRepertoire(repertoire: DataRepertoire) =
    delegate.applyRemoteRepertoire(repertoire)

  override suspend fun getTags(
    origin: PositionKey,
    destination: PositionKey,
  ): List<DataEdgeRepertoireTag> = delegate.getTags(origin, destination)

  override suspend fun getTagsTouching(position: PositionKey): List<DataEdgeRepertoireTag> =
    delegate.getTagsTouching(position)

  override suspend fun getTagIncludingDeleted(
    origin: PositionKey,
    destination: PositionKey,
    repertoireId: String,
  ): DataEdgeRepertoireTag? = delegate.getTagIncludingDeleted(origin, destination, repertoireId)

  override suspend fun insertTag(tag: DataEdgeRepertoireTag) = delegate.insertTag(tag)

  override suspend fun applyRemoteTag(tag: DataEdgeRepertoireTag) = delegate.applyRemoteTag(tag)

  override suspend fun getHold(origin: PositionKey, destination: PositionKey) =
    delegate.getHold(origin, destination)

  override suspend fun getHoldIncludingDeleted(origin: PositionKey, destination: PositionKey) =
    delegate.getHoldIncludingDeleted(origin, destination)

  override suspend fun getHoldsTouching(position: PositionKey) = delegate.getHoldsTouching(position)

  override suspend fun insertHold(hold: DataManualHold) = delegate.insertHold(hold)

  override suspend fun applyRemoteHold(hold: DataManualHold) = delegate.applyRemoteHold(hold)

  override suspend fun edgesTaggedWith(repertoireId: String): List<TaggedEdge> =
    delegate.edgesTaggedWith(repertoireId)

  override suspend fun replaceTrainableRepertoires(
    positionKey: PositionKey,
    repertoireIds: Set<String>,
    lastReview: Instant?,
  ) = delegate.replaceTrainableRepertoires(positionKey, repertoireIds, lastReview)

  override suspend fun getRepertoireMasterySnapshots(
    repertoireIds: List<String>,
  ): Map<String, RepertoireMasterySnapshot> = delegate.getRepertoireMasterySnapshots(repertoireIds)
}
