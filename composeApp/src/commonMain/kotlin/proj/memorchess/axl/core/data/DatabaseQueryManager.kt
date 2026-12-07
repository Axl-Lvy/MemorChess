package proj.memorchess.axl.core.data

import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.graph.TrainingEntry
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/**
 * Low level persistence seam for the opening tree.
 *
 * Graph units and platform implementations use the node and move surface; the rest of the app goes
 * through [proj.memorchess.axl.core.graph.TreeStore]. [markDirty] is also called directly by
 * [proj.memorchess.axl.core.config.ConfigItem] to queue settings, which have no row to write
 * through.
 */
interface DatabaseQueryManager {

  /** Retrieves a specific position, or `null` when missing or soft deleted. */
  suspend fun getPosition(positionKey: PositionKey): DataNode?

  /**
   * Reads one page of at most [limit] non deleted nodes after [cursor], in [PositionKey.ORDER].
   *
   * Pass `null` as [cursor] for the first page, then the previous [NodesPage.nextCursor]. The
   * cursor is `null` once a partial page is returned, which ends the loop.
   *
   * @throws IllegalArgumentException when [limit] is not strictly positive.
   */
  suspend fun getNodesPage(cursor: PositionKey?, limit: Int): NodesPage

  /**
   * Soft deletes a position and removes its incident moves. The position and the manual hold of
   * every incident edge leave sync tombstones.
   */
  suspend fun deletePosition(
    position: PositionKey,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant = DateUtil.now(),
  )

  /** Removes a move and leaves a manual hold tombstone on its edge for sync. */
  suspend fun deleteMove(
    origin: PositionKey,
    move: String,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant = DateUtil.now(),
  )

  /** Hard wipe of every node, move, manual hold, repertoire, and edge to repertoire tag. */
  suspend fun eraseAll()

  /** Inserts or merges positions, queuing each for the next sync push. */
  suspend fun insertNodes(vararg positions: DataNode)

  /**
   * The earliest learning card due at or before [now], or `null`. Loads no edges.
   *
   * @param repertoireId When not `null`, narrows to this repertoire's trainable positions.
   * @param lastReviewedSince When not `null`, skips cards last reviewed before it.
   */
  suspend fun nextReadyLearningCard(
    now: Instant,
    repertoireId: String? = null,
    lastReviewedSince: Instant? = null,
  ): TrainingEntry?

  /**
   * The earliest learning card due strictly after [now], or `null`.
   *
   * @param repertoireId See [nextReadyLearningCard].
   * @param lastReviewedSince See [nextReadyLearningCard].
   */
  suspend fun nextPendingLearningCard(
    now: Instant,
    repertoireId: String? = null,
    lastReviewedSince: Instant? = null,
  ): TrainingEntry?

  /**
   * The shallowest graduated card due before [dayEndExclusive], or `null`.
   *
   * @param repertoireId See [nextReadyLearningCard].
   */
  suspend fun nextDueReviewCard(
    dayEndExclusive: Instant,
    repertoireId: String? = null,
  ): TrainingEntry?

  /**
   * The shallowest new card due before [dayEndExclusive], or `null`. Ties go to the oldest card.
   *
   * @param repertoireId See [nextReadyLearningCard].
   */
  suspend fun nextDueNewCard(dayEndExclusive: Instant, repertoireId: String? = null): TrainingEntry?

  /** The day's scheduling tallies, see [SchedulingCounts]. */
  suspend fun getSchedulingCounts(dayStart: Instant, dayEndExclusive: Instant): SchedulingCounts

  /**
   * The first card among [keys] that is learning or due before [dayEndExclusive], or `null`.
   *
   * @param repertoireId See [nextReadyLearningCard].
   */
  suspend fun findEligibleAmong(
    keys: List<PositionKey>,
    dayEndExclusive: Instant,
    repertoireId: String? = null,
  ): TrainingEntry?

  /**
   * The scheduling tallies for [repertoireId], over the same day window as [getSchedulingCounts].
   */
  suspend fun getScopedCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
    repertoireId: String,
  ): ScopedSchedulingCounts

  /**
   * Measures the positions a recursive delete from [key] would remove, stopping at [cap].
   *
   * Returns [PruneImpact.NONE] when [key] is not stored. Positions that a parent outside the
   * subtree still reaches are not counted, as in `LinesExplorer.delete`.
   */
  suspend fun pruneImpact(key: PositionKey, cap: Int = DESCENDANT_COUNT_CAP): PruneImpact

  /** Queues [key] for the next sync push, keeping the higher of the stored and new [deviceSeq]. */
  suspend fun markDirty(key: DirtyKey, deviceSeq: DeviceSeq)

  /**
   * Queues every live node, manual hold, repertoire and tag at [deviceSeq], keeping a higher stored
   * one. Tombstones and settings are not queued.
   */
  suspend fun markAllLiveDirty(deviceSeq: DeviceSeq)

  /** Every entry currently queued for push, ordered ascending by [OutboxEntry.deviceSeq]. */
  suspend fun getOutbox(): List<OutboxEntry>

  /** Removes pushed [entries] unless they were re-marked since being read. */
  suspend fun clearDirty(entries: Collection<OutboxEntry>)

  /** Reads [positionKey] including tombstones, for [proj.memorchess.axl.core.sync.SyncApplier]. */
  suspend fun getPositionIncludingDeleted(positionKey: PositionKey): DataNode?

  /**
   * Writes [node] as a resolved sync winner, merging its moves like [insertNodes] but without
   * queuing an outbox entry, since echoing a peer's row back would loop. Unconditional: the caller
   * has already resolved the conflict.
   */
  suspend fun applyRemoteNode(node: DataNode)

  /**
   * Writes a derived [move] without queuing an outbox entry, since a move row never syncs. Silently
   * dropped if an endpoint node does not exist yet, so write nodes first.
   */
  suspend fun writeDerivedMove(move: DataMove)

  /** Removes the derived move from [origin] to [destination], without queuing an outbox entry. */
  suspend fun removeDerivedMove(origin: PositionKey, destination: PositionKey)

  /** The live manual hold on the edge from [origin] to [destination], or `null`. */
  suspend fun getHold(origin: PositionKey, destination: PositionKey): DataManualHold?

  /**
   * [getHold] including tombstones, for [proj.memorchess.axl.core.sync.SyncApplier] and the push.
   */
  suspend fun getHoldIncludingDeleted(
    origin: PositionKey,
    destination: PositionKey,
  ): DataManualHold?

  /** Every live manual hold on an edge from or to [position]. */
  suspend fun getHoldsTouching(position: PositionKey): List<DataManualHold>

  /** Inserts or replaces a manual hold, queuing its edge for push in the same transaction. */
  suspend fun insertHold(hold: DataManualHold)

  /** Writes [hold] as a resolved sync winner, without queuing an outbox entry. */
  suspend fun applyRemoteHold(hold: DataManualHold)

  /** Retrieves a repertoire registry row, or `null` when missing or soft deleted. */
  suspend fun getRepertoire(id: String): DataRepertoire?

  /** [getRepertoire] including tombstones, for [proj.memorchess.axl.core.sync.SyncApplier]. */
  suspend fun getRepertoireIncludingDeleted(id: String): DataRepertoire?

  /** Every non deleted repertoire registry row. Unbounded: a user's own registry stays small. */
  suspend fun getRepertoires(): List<DataRepertoire>

  /** Inserts or replaces a repertoire registry row, queuing its own outbox entry. */
  suspend fun insertRepertoire(repertoire: DataRepertoire)

  /** Writes [repertoire] as a resolved sync winner, without queuing an outbox entry. */
  suspend fun applyRemoteRepertoire(repertoire: DataRepertoire)

  /** Every live tag on the edge from [origin] to [destination], across every repertoire. */
  suspend fun getTags(origin: PositionKey, destination: PositionKey): List<DataEdgeRepertoireTag>

  /** Every live tag on a move from or to [position], across every repertoire. */
  suspend fun getTagsTouching(position: PositionKey): List<DataEdgeRepertoireTag>

  /**
   * [getTags] for one triple, including tombstones. For
   * [proj.memorchess.axl.core.sync.SyncApplier].
   */
  suspend fun getTagIncludingDeleted(
    origin: PositionKey,
    destination: PositionKey,
    repertoireId: String,
  ): DataEdgeRepertoireTag?

  /** Inserts or replaces one edge to repertoire tag row, queuing its own outbox entry. */
  suspend fun insertTag(tag: DataEdgeRepertoireTag)

  /** Writes [tag] as a resolved sync winner, without queuing an outbox entry. */
  suspend fun applyRemoteTag(tag: DataEdgeRepertoireTag)

  /** Every live edge tagged with [repertoireId], joined with its move. */
  suspend fun edgesTaggedWith(repertoireId: String): List<TaggedEdge>

  /** Replaces [positionKey]'s trainable membership with [repertoireIds]. Derived, never synced. */
  suspend fun replaceTrainableRepertoires(
    positionKey: PositionKey,
    repertoireIds: Set<String>,
    lastReview: Instant?,
  )

  /** A mastery snapshot per id in [repertoireIds], zero filled when nothing is trainable. */
  suspend fun getRepertoireMasterySnapshots(
    repertoireIds: List<String>,
  ): Map<String, RepertoireMasterySnapshot>
}

/** Default upper bound for [DatabaseQueryManager.pruneImpact]. */
const val DESCENDANT_COUNT_CAP: Int = 500
