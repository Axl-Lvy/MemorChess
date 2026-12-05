package proj.memorchess.axl.core.sync

import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.WriteStamp
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.graph.DepthSettler
import proj.memorchess.axl.core.graph.NodeCache
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.graph.TrainableProjection
import proj.memorchess.axl.core.graph.effectiveMarking
import proj.memorchess.axl.core.scheduling.CardStateFactory

/**
 * Applies rows pulled from `/v1/sync` to local storage, resolving each against its local copy.
 *
 * Remote wins are written through the `applyRemote*` path, which queues no outbox entry. Pulled
 * holds and tags re-derive each move's marking and existence from its holders (see
 * [effectiveMarking]).
 *
 * Touched positions are invalidated after the write, so a load already in flight cannot put the pre
 * sync row back. A tag can arrive before its endpoint positions: it is stored without creating its
 * move, and the position's arrival re-derives the moves its tags hold. A move a holder keeps
 * revives a deleted endpoint with a fresh review state, and a non start endpoint left with no live
 * move is deleted, so a position revived ahead of an uninstall's tombstones does not stay behind.
 *
 * @param database The persistence backend.
 * @param cache Cache the applied positions are invalidated in.
 * @param trainable Recomputed after every holder change.
 */
class SyncApplier(
  private val database: DatabaseQueryManager,
  private val cache: NodeCache,
  private val trainable: TrainableProjection,
) {

  private val depths = DepthSettler(database, cache)

  /** Applies a pulled node if it wins [resolve], then invalidates it so it reloads. */
  suspend fun applyNode(remote: NodeSyncRow): ResolutionSource {
    val local = database.getPositionIncludingDeleted(remote.positionKey)
    val resolution = resolve(local?.toNodeSyncRow(), remote)
    if (resolution.source == ResolutionSource.REMOTE) {
      val dataNode =
        remote.toDataNode(
          existingMoves = local?.previousAndNextMoves ?: PreviousAndNextMoves(),
          // A deleted position's depth is stale: its moves were deleted with it.
          existingDepth = local?.takeIf { !it.isDeleted }?.depth ?: Int.MAX_VALUE,
          existingHasGoodOutgoing = local?.hasGoodOutgoing ?: false,
          existingCreatedAt = local?.createdAt ?: remote.updatedAt,
        )
      database.applyRemoteNode(dataNode)
      cache.invalidate(dataNode.positionKey)
      depths.lower(dataNode.positionKey)
      rederiveHoldersAround(dataNode)
    }
    return resolution.source
  }

  /**
   * Applies a pulled manual hold if it wins [resolve] against the stored hold row, then re-derives
   * the move's holders. The hold row needs no endpoint, so a hold pulled before its positions waits
   * for them.
   */
  suspend fun applyHold(remote: EdgeSyncRow): ResolutionSource {
    val originKey = remote.origin
    val destinationKey = remote.destination
    val local = database.getHoldIncludingDeleted(originKey, destinationKey)
    val resolution = resolve(local?.toEdgeSyncRow(), remote)
    if (resolution.source == ResolutionSource.REMOTE) {
      database.applyRemoteHold(remote.toDataManualHold())
      recomputeHolders(originKey, destinationKey, remote.move)
    }
    return resolution.source
  }

  /** Applies a pulled repertoire registry row if it wins [resolve]. */
  suspend fun applyRepertoire(remote: RepertoireSyncRow): ResolutionSource {
    val local = database.getRepertoireIncludingDeleted(remote.id)
    val resolution = resolve(local?.toRepertoireSyncRow(), remote)
    if (resolution.source == ResolutionSource.REMOTE) {
      database.applyRemoteRepertoire(remote.toDataRepertoire())
    }
    return resolution.source
  }

  /**
   * Applies a pulled repertoire tag if it wins [resolve], then re-derives the move's holders,
   * creating the move when the tag is its first holder on this device.
   */
  suspend fun applyTag(remote: EdgeRepertoireTagSyncRow): ResolutionSource {
    val originKey = remote.origin
    val destinationKey = remote.destination
    val local = database.getTagIncludingDeleted(originKey, destinationKey, remote.repertoireId)
    val resolution = resolve(local?.toEdgeRepertoireTagSyncRow(), remote)
    if (resolution.source == ResolutionSource.REMOTE) {
      database.applyRemoteTag(remote.toDataEdgeRepertoireTag())
      recomputeHolders(originKey, destinationKey, remote.move)
    }
    return resolution.source
  }

  /**
   * Re-derives the moves touching the just applied [node]: those its manual holds and marked tags
   * hold, and, for a tombstone, its live moves, so a position a holder still reaches comes back.
   */
  private suspend fun rederiveHoldersAround(node: DataNode) {
    for (hold in database.getHoldsTouching(node.positionKey)) {
      recomputeHolders(hold.origin, hold.destination, hold.move)
    }
    for (tag in database.getTagsTouching(node.positionKey)) {
      if (tag.isGood != null) recomputeHolders(tag.origin, tag.destination, tag.move)
    }
    if (!node.isDeleted) return
    val moves = node.previousAndNextMoves
    for (move in moves.previousMoves.values + moves.nextMoves.values) {
      if (!move.isDeleted) recomputeHolders(move.origin, move.destination, move.move)
    }
  }

  /** Hard wipes every synced row, in the cache and on disk, and the outbox with them. */
  suspend fun eraseAll() {
    database.eraseAll()
    cache.clear()
  }

  /** The stored move from [origin] to [destination], live or deleted, or `null` when unknown. */
  private suspend fun storedMove(origin: PositionKey, destination: PositionKey): DataMove? =
    database
      .getPositionIncludingDeleted(origin)
      ?.previousAndNextMoves
      ?.nextMoves
      ?.values
      ?.firstOrNull { it.destination == destination }

  /** [recomputeHolders] for a move whose stored row the caller has not written yet. */
  private suspend fun recomputeHolders(
    origin: PositionKey,
    destination: PositionKey,
    move: String,
  ) =
    recomputeHolders(
      origin,
      destination,
      move,
      wasLive = storedMove(origin, destination)?.isDeleted == false,
    )

  /**
   * Re-derives a move's marking and existence from its manual hold row and its tags, without an
   * outbox entry. A move with no stored row is created when it has a holder and both endpoints
   * exist.
   *
   * @param wasLive Whether the move was live before the pulled row that triggers this was written.
   */
  private suspend fun recomputeHolders(
    origin: PositionKey,
    destination: PositionKey,
    move: String,
    wasLive: Boolean,
  ) {
    val stored = storedMove(origin, destination)
    val hold = database.getHold(origin, destination)
    val holdStamp = hold?.let { WriteStamp(it.originDevice, it.deviceSeq) }
    val effective =
      effectiveMarking(
        hold?.isGood,
        database.getTags(origin, destination).mapNotNull { it.isGood },
      )
    val updated =
      when {
        stored != null && effective == null ->
          stored.copy(isDeleted = true, ownIsGood = null, holdStamp = holdStamp ?: stored.holdStamp)
        stored != null ->
          stored.copy(
            isGood = effective,
            isDeleted = false,
            ownIsGood = hold?.isGood,
            holdStamp = holdStamp ?: stored.holdStamp,
          )
        effective == null -> null
        database.getPositionIncludingDeleted(destination) == null -> null
        database.getPositionIncludingDeleted(origin) == null -> null
        else ->
          DataMove(
            origin = origin,
            destination = destination,
            move = move,
            isGood = effective,
            ownIsGood = hold?.isGood,
            createdAt = DateUtil.now(),
            updatedAt = DateUtil.now(),
            holdStamp = holdStamp,
          )
      }
    if (updated != null && !updated.isDeleted) {
      reviveIfDeleted(origin)
      reviveIfDeleted(destination)
    }
    if (updated != null && updated != stored) database.applyRemoteMove(updated)
    if (updated?.isDeleted == false) {
      depths.lower(origin)
      depths.lower(destination)
    }
    if (wasLive && updated?.isDeleted == true) {
      pruneIfOrphaned(origin)
      pruneIfOrphaned(destination)
      depths.raise(listOf(destination))
    }
    refreshHasGoodOutgoingIfChanged(origin)
    cache.invalidate(origin)
    cache.invalidate(destination)
    trainable.recompute(origin)
  }

  /** Deletes [position] when it is live, is not the start, and has no live move left. */
  private suspend fun pruneIfOrphaned(position: PositionKey) {
    if (position == PositionKey.START_POSITION) return
    val node = database.getPosition(position) ?: return
    val moves = node.previousAndNextMoves
    if ((moves.previousMoves.values + moves.nextMoves.values).any { !it.isDeleted }) return
    database.applyRemoteNode(node.copy(isDeleted = true))
    trainable.clear(position)
    cache.invalidate(position)
  }

  /**
   * Revives the deleted position [position] with a fresh review state, and with no depth until a
   * live move reaches it.
   */
  private suspend fun reviveIfDeleted(position: PositionKey) {
    val node = database.getPositionIncludingDeleted(position) ?: return
    if (!node.isDeleted) return
    database.applyRemoteNode(
      node.copy(isDeleted = false, cardState = CardStateFactory.new(), depth = Int.MAX_VALUE),
    )
  }

  /** Re-derives and re-persists [origin]'s [DataNode.hasGoodOutgoing] when it changed. */
  private suspend fun refreshHasGoodOutgoingIfChanged(origin: PositionKey) {
    val node = database.getPositionIncludingDeleted(origin) ?: return
    val recomputed =
      node.previousAndNextMoves.nextMoves.values.any { it.isGood == true && !it.isDeleted }
    if (recomputed != node.hasGoodOutgoing) {
      database.applyRemoteNode(node.copy(hasGoodOutgoing = recomputed))
    }
  }
}
