package proj.memorchess.axl.core.sync

import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.date.DateUtil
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

  /** Applies a pulled node if it wins [resolve], then invalidates it so it reloads. */
  suspend fun applyNode(remote: NodeSyncRow): ResolutionSource {
    val local = database.getPositionIncludingDeleted(PositionKey(remote.positionKey))
    val resolution = resolve(local?.toNodeSyncRow(), remote)
    if (resolution.source == ResolutionSource.REMOTE) {
      val dataNode =
        remote.toDataNode(
          existingMoves = local?.previousAndNextMoves ?: PreviousAndNextMoves(),
          existingDepth = local?.depth ?: Int.MAX_VALUE,
          existingHasGoodOutgoing = local?.hasGoodOutgoing ?: false,
          existingCreatedAt = local?.createdAt ?: remote.updatedAt,
        )
      database.applyRemoteNode(dataNode)
      cache.invalidate(dataNode.positionKey)
      settleDepth(dataNode.positionKey)
      rederiveHoldersAround(dataNode)
    }
    return resolution.source
  }

  /**
   * Applies a pulled manual hold if it wins [resolve], then re-derives the move's holders. A move
   * this device never held manually counts as absent.
   */
  suspend fun applyMove(remote: EdgeSyncRow): ResolutionSource {
    val originKey = PositionKey(remote.origin)
    val destinationKey = PositionKey(remote.destination)
    val stored = storedMove(originKey, destinationKey)
    val resolution = resolve(stored?.toEdgeSyncRow(), remote)
    if (resolution.source == ResolutionSource.REMOTE) {
      val pulled = remote.toDataMove()
      database.applyRemoteMove(
        stored?.copy(
          ownIsGood = pulled.ownIsGood,
          isDeleted = pulled.isDeleted,
          updatedAt = pulled.updatedAt,
          originDevice = pulled.originDevice,
          deviceSeq = pulled.deviceSeq,
        ) ?: pulled,
      )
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
    val originKey = PositionKey(remote.origin)
    val destinationKey = PositionKey(remote.destination)
    val local = database.getTagIncludingDeleted(originKey, destinationKey, remote.repertoireId)
    val resolution = resolve(local?.toEdgeRepertoireTagSyncRow(), remote)
    if (resolution.source == ResolutionSource.REMOTE) {
      database.applyRemoteTag(remote.toDataEdgeRepertoireTag())
      recomputeHolders(originKey, destinationKey, remote.move)
    }
    return resolution.source
  }

  /**
   * Re-derives the moves touching the just applied [node]: those its marked tags hold, and, for a
   * tombstone, its live moves, so a position a holder still reaches comes back.
   */
  private suspend fun rederiveHoldersAround(node: DataNode) {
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

  /**
   * Re-derives a move's marking and existence from its holders, without an outbox entry, keeping
   * the manual hold's stamps. A move with no stored row is created when it has a holder and both
   * endpoints exist.
   */
  private suspend fun recomputeHolders(
    origin: PositionKey,
    destination: PositionKey,
    move: String,
  ) {
    val stored = storedMove(origin, destination)
    val effective =
      effectiveMarking(
        stored?.ownIsGood,
        database.getTags(origin, destination).mapNotNull { it.isGood },
      )
    val updated =
      when {
        stored != null && effective == null -> stored.copy(isDeleted = true)
        stored != null -> stored.copy(isGood = effective, isDeleted = false)
        effective == null -> null
        database.getPositionIncludingDeleted(destination) == null -> null
        database.getPositionIncludingDeleted(origin) == null -> null
        else ->
          DataMove(
            origin = origin,
            destination = destination,
            move = move,
            isGood = effective,
            createdAt = DateUtil.now(),
            updatedAt = DateUtil.now(),
          )
      }
    if (updated != null && !updated.isDeleted) {
      reviveIfDeleted(origin)
      reviveIfDeleted(destination)
    }
    if (updated != null && updated != stored) database.applyRemoteMove(updated)
    if (updated?.isDeleted == false) settleDepth(destination)
    if (stored?.isDeleted == false && updated?.isDeleted == true) {
      pruneIfOrphaned(origin)
      pruneIfOrphaned(destination)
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

  /** Revives the deleted position [position] with a fresh review state. */
  private suspend fun reviveIfDeleted(position: PositionKey) {
    val node = database.getPositionIncludingDeleted(position) ?: return
    if (!node.isDeleted) return
    database.applyRemoteNode(node.copy(isDeleted = false, cardState = CardStateFactory.new()))
  }

  /**
   * Lowers [position]'s depth to one more than its shallowest live parent, propagating downward.
   * Depth never travels, so a pulled position learns it only from the moves that reach it.
   */
  private suspend fun settleDepth(position: PositionKey) {
    val pending = ArrayDeque(listOf(position))
    while (pending.isNotEmpty()) {
      val node = database.getPosition(pending.removeFirst()) ?: continue
      val derived = derivedDepth(node) ?: continue
      if (derived >= node.depth) continue
      database.applyRemoteNode(node.copy(depth = derived))
      cache.invalidate(node.positionKey)
      pending +=
        node.previousAndNextMoves.nextMoves.values.filter { !it.isDeleted }.map { it.destination }
    }
  }

  /** The depth [node]'s live parents give it, or `null` when none is reachable from the start. */
  private suspend fun derivedDepth(node: DataNode): Int? {
    if (node.positionKey == PositionKey.START_POSITION) return 0
    return node.previousAndNextMoves.previousMoves.values
      .filter { !it.isDeleted }
      .mapNotNull {
        database.getPosition(it.origin)?.depth?.takeIf { depth -> depth != Int.MAX_VALUE }
      }
      .minOrNull()
      ?.plus(1)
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
