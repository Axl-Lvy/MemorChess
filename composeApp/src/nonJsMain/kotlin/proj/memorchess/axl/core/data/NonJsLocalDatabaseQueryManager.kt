package proj.memorchess.axl.core.data

import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil.truncateToSeconds
import proj.memorchess.axl.core.graph.TrainingEntry
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * Room-backed [DatabaseQueryManager] for non-JS platforms. It takes its [CustomDatabase]
 * explicitly, so tests can drive an isolated database through the same public API.
 */
internal class NonJsLocalDatabaseQueryManager(private val database: CustomDatabase) :
  DatabaseQueryManager {

  override suspend fun getPosition(positionKey: PositionKey): DataNode? {
    return database.getNodeEntityDao().getNode(positionKey.toBytes())?.toStoredNode()
  }

  override suspend fun getPositionIncludingDeleted(positionKey: PositionKey): DataNode? =
    database
      .getNodeEntityDao()
      .getNodeIncludingDeleted(positionKey.toBytes())
      ?.toStoredNode(includeDeletedMoves = true)

  override suspend fun applyRemoteNode(node: DataNode) {
    database.getNodeEntityDao().insertNode(NodeWithMoves.convertToEntity(node).node)
  }

  override suspend fun applyRemoteMove(move: DataMove) {
    database.getNodeEntityDao().insertMoves(listOf(MoveEntity.convertToEntity(move)))
  }

  override suspend fun getNodesPage(cursor: PositionKey?, limit: Int): NodesPage {
    require(limit > 0) { "Page limit must be strictly positive, was $limit" }
    val dao = database.getNodeEntityDao()
    val rows =
      if (cursor == null) dao.getNodesPage(limit)
      else dao.getNodesPageAfter(cursor.toBytes(), limit)
    val nodes = rows.map { it.toStoredNode() }
    val nextCursor = if (nodes.size == limit) nodes.last().positionKey else null
    return NodesPage(nodes, nextCursor)
  }

  override suspend fun deletePosition(
    position: PositionKey,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) {
    database
      .getNodeEntityDao()
      .softDeletePositionAndMarkDirty(
        position.toBytes(),
        updatedAt,
        originDevice.value,
        deviceSeq.value,
      )
  }

  override suspend fun deleteMove(
    origin: PositionKey,
    move: String,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) {
    database
      .getNodeEntityDao()
      .softDeleteMoveAndMarkDirty(
        origin.toBytes(),
        move,
        updatedAt,
        originDevice.value,
        deviceSeq.value,
      )
  }

  override suspend fun eraseAll() {
    val dao = database.getNodeEntityDao()
    dao.eraseAllMoves()
    dao.eraseAllHolds()
    dao.eraseAllNodes()
    database.getPendingDao().eraseAll()
    database.getRepertoireDao().eraseAllTrainable()
    database.getRepertoireDao().eraseAllTags()
    database.getRepertoireDao().eraseAllRepertoires()
  }

  override suspend fun insertNodes(vararg positions: DataNode) {
    database
      .getNodeEntityDao()
      .insertNodeAndMoves(positions.map { NodeWithMoves.convertToEntity(it) })
  }

  override suspend fun getLastUpdate(): Instant? {
    val move = database.getNodeEntityDao().getLastMoveUpdate()
    val node = database.getNodeEntityDao().getLastNodeUpdate()
    return (if (move != null && node != null) {
        move.coerceAtLeast(node)
      } else {
        move ?: node
      })
      ?.truncateToSeconds()
  }

  override suspend fun nextReadyLearningCard(
    now: Instant,
    repertoireId: String?,
    lastReviewedSince: Instant?,
  ): TrainingEntry? =
    database
      .getNodeEntityDao()
      .nextReadyLearningCard(now, repertoireId, lastReviewedSince)
      ?.toTrainingEntry()

  override suspend fun nextPendingLearningCard(
    now: Instant,
    repertoireId: String?,
    lastReviewedSince: Instant?,
  ): TrainingEntry? =
    database
      .getNodeEntityDao()
      .nextPendingLearningCard(now, repertoireId, lastReviewedSince)
      ?.toTrainingEntry()

  override suspend fun nextDueReviewCard(
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? =
    database.getNodeEntityDao().nextDueReviewCard(dayEndExclusive, repertoireId)?.toTrainingEntry()

  override suspend fun nextDueNewCard(
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? =
    database.getNodeEntityDao().nextDueNewCard(dayEndExclusive, repertoireId)?.toTrainingEntry()

  override suspend fun getSchedulingCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
  ): SchedulingCounts = database.getNodeEntityDao().getSchedulingCounts(dayStart, dayEndExclusive)

  override suspend fun getScopedCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
    repertoireId: String,
  ): ScopedSchedulingCounts =
    database.getNodeEntityDao().getScopedCounts(dayStart, dayEndExclusive, repertoireId)

  override suspend fun findEligibleAmong(
    keys: List<PositionKey>,
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? {
    if (keys.isEmpty()) return null
    val eligible =
      database
        .getNodeEntityDao()
        .eligibleAmong(keys.map { it.toBytes() }, dayEndExclusive, repertoireId)
        .associateBy { it.positionKey.toPositionKey() }
    // Preserve the caller's candidate order: return the first key that came back eligible.
    return keys.firstNotNullOfOrNull { eligible[it] }?.toTrainingEntry()
  }

  override suspend fun pruneImpact(key: PositionKey, cap: Int): PruneImpact {
    val dao = database.getNodeEntityDao()
    if (!dao.nodeExists(key.toBytes())) return PruneImpact.NONE
    val removed = cappedDescendants(key, cap) { liveSingleParentChildren(it) }
    val reviewed =
      removed.map { it.toBytes() }.chunked(SQLITE_KEY_CHUNK).sumOf { dao.countReviewed(it) }
    return PruneImpact(positions = removed.size, reviewedPositions = reviewed)
  }

  /**
   * Live children of [origin] with at most one live incoming edge, looked up by point queries.
   * Convergent children are excluded.
   */
  private suspend fun liveSingleParentChildren(origin: PositionKey): List<PositionKey> {
    val dao = database.getNodeEntityDao()
    val result = mutableListOf<PositionKey>()
    for (child in dao.childrenOf(origin.toBytes())) {
      if (dao.nodeExists(child) && dao.incomingCount(child) <= 1) {
        result.add(child.toPositionKey())
      }
    }
    return result
  }

  /** Rebuilds a [TrainingEntry] from the lightweight projection, no edges loaded. */
  private fun NodeCardProjection.toTrainingEntry(): TrainingEntry =
    TrainingEntry(
      positionKey.toPositionKey(),
      CardState(
        dueDate = dueDate,
        lastReview = lastReview,
        firstReview = firstReview,
        stability = stability,
        difficulty = difficulty,
        reps = reps,
        lapses = lapses,
        phase = runCatching { CardPhase.valueOf(phase) }.getOrDefault(CardPhase.NEW),
        step = step,
      ),
    )

  override suspend fun markDirty(key: DirtyKey, deviceSeq: DeviceSeq) {
    val seq = deviceSeq.value
    when (key) {
      is DirtyKey.NodeKey ->
        database.getNodeEntityDao().markNodePending(key.positionKey.toBytes(), seq)
      is DirtyKey.EdgeKey ->
        database
          .getNodeEntityDao()
          .markMovePending(key.origin.toBytes(), key.destination.toBytes(), seq)
      is DirtyKey.RepertoireKey ->
        database.getRepertoireDao().markRepertoirePending(key.repertoireId, seq)
      is DirtyKey.TagKey ->
        database
          .getRepertoireDao()
          .markTagPending(
            key.origin.toBytes(),
            key.destination.toBytes(),
            key.repertoireId,
            seq,
          )
      is DirtyKey.SettingKey -> database.getPendingDao().markSettingPending(key.key, seq)
    }
  }

  override suspend fun getOutbox(): List<OutboxEntry> {
    val dao = database.getPendingDao()
    return (dao.pendingNodes().map { it.toOutboxEntry() } +
        dao.pendingMoves().map { it.toOutboxEntry() } +
        dao.pendingRepertoires().map { it.toOutboxEntry() } +
        dao.pendingTags().map { it.toOutboxEntry() } +
        dao.pendingSettings().map { it.toOutboxEntry() })
      .sortedBy { it.deviceSeq }
  }

  override suspend fun clearDirty(entries: Collection<OutboxEntry>) {
    database.getPendingDao().clearPushed(entries)
  }

  override suspend fun getRepertoire(id: String): DataRepertoire? =
    database.getRepertoireDao().getRepertoire(id)?.toDataRepertoire()

  override suspend fun getRepertoireIncludingDeleted(id: String): DataRepertoire? =
    database.getRepertoireDao().getRepertoireIncludingDeleted(id)?.toDataRepertoire()

  override suspend fun getRepertoires(): List<DataRepertoire> =
    database.getRepertoireDao().getRepertoires().map { it.toDataRepertoire() }

  override suspend fun insertRepertoire(repertoire: DataRepertoire) {
    database
      .getRepertoireDao()
      .insertRepertoireAndMarkDirty(RepertoireEntity.convertToEntity(repertoire))
  }

  override suspend fun applyRemoteRepertoire(repertoire: DataRepertoire) {
    database.getRepertoireDao().insertRepertoire(RepertoireEntity.convertToEntity(repertoire))
  }

  override suspend fun getTags(
    origin: PositionKey,
    destination: PositionKey,
  ): List<DataEdgeRepertoireTag> =
    database.getRepertoireDao().getTags(origin.toBytes(), destination.toBytes()).map {
      it.toDataEdgeRepertoireTag()
    }

  override suspend fun getTagsTouching(position: PositionKey): List<DataEdgeRepertoireTag> =
    database.getRepertoireDao().getTagsTouching(position.toBytes()).map {
      it.toDataEdgeRepertoireTag()
    }

  override suspend fun getTagIncludingDeleted(
    origin: PositionKey,
    destination: PositionKey,
    repertoireId: String,
  ): DataEdgeRepertoireTag? =
    database
      .getRepertoireDao()
      .getTagIncludingDeleted(origin.toBytes(), destination.toBytes(), repertoireId)
      ?.toDataEdgeRepertoireTag()

  override suspend fun insertTag(tag: DataEdgeRepertoireTag) {
    database.getRepertoireDao().insertTagAndMarkDirty(EdgeRepertoireTagEntity.convertToEntity(tag))
  }

  override suspend fun applyRemoteTag(tag: DataEdgeRepertoireTag) {
    database.getRepertoireDao().insertTag(EdgeRepertoireTagEntity.convertToEntity(tag))
  }

  override suspend fun getHold(origin: PositionKey, destination: PositionKey): DataManualHold? =
    getHoldIncludingDeleted(origin, destination)?.takeIf { !it.isDeleted }

  override suspend fun getHoldIncludingDeleted(
    origin: PositionKey,
    destination: PositionKey,
  ): DataManualHold? =
    database
      .getNodeEntityDao()
      .getHoldIncludingDeleted(origin.toBytes(), destination.toBytes())
      ?.toDataManualHold()

  override suspend fun getHoldsTouching(position: PositionKey): List<DataManualHold> =
    database.getNodeEntityDao().getHoldsTouching(position.toBytes()).map { it.toDataManualHold() }

  override suspend fun insertHold(hold: DataManualHold) {
    database.getNodeEntityDao().insertHoldAndMarkDirty(ManualHoldEntity.convertToEntity(hold))
  }

  override suspend fun applyRemoteHold(hold: DataManualHold) {
    database.getNodeEntityDao().insertHold(ManualHoldEntity.convertToEntity(hold))
  }

  override suspend fun edgesTaggedWith(repertoireId: String): List<TaggedEdge> =
    database.getRepertoireDao().edgesTaggedWith(repertoireId).map {
      TaggedEdge(it.origin.toPositionKey(), it.destination.toPositionKey(), it.move)
    }

  override suspend fun replaceTrainableRepertoires(
    positionKey: PositionKey,
    repertoireIds: Set<String>,
    lastReview: Instant?,
  ) {
    database
      .getRepertoireDao()
      .replaceTrainable(
        positionKey.toBytes(),
        repertoireIds.map { NodeRepertoireTrainableEntity(positionKey.toBytes(), it, lastReview) },
      )
  }

  override suspend fun getRepertoireMasterySnapshots(
    repertoireIds: List<String>,
  ): Map<String, RepertoireMasterySnapshot> {
    val dao = database.getRepertoireDao()
    return repertoireIds.associateWith { id ->
      RepertoireMasterySnapshot(dao.countSolid(id), dao.countTotal(id), dao.maxLastReview(id))
    }
  }
}

/** Keys bound per `IN` list, under SQLite's oldest bound-variable limit of 999. */
private const val SQLITE_KEY_CHUNK = 500

actual fun getPlatformSpecificLocalDatabase(): DatabaseQueryManager {
  return NonJsLocalDatabaseQueryManager(customDatabase)
}
