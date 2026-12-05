package proj.memorchess.axl.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlin.time.Instant
import proj.memorchess.axl.core.scheduling.CardPhase

private val IN_SESSION_PHASE_NAMES = listOf(CardPhase.LEARNING.name, CardPhase.RELEARNING.name)

/** DAO for [NodeEntity], [MoveEntity] (linked by [NodeWithMoves]) and [ManualHoldEntity]. */
@Dao
interface NodeEntityDao {

  /** Inserts nodes with their moves, queuing each node's outbox entry in the same transaction. */
  @Transaction
  suspend fun insertNodeAndMoves(nodes: Collection<NodeWithMoves>) {
    nodes.forEach {
      insertNode(it.node)
      insertMoves(it.nextMoves + it.previousMoves)
      markNodePending(it.node.positionKey, it.node.deviceSeq)
    }
  }

  /** Queues [positionKey] for push, keeping the higher `deviceSeq` on a repeat mark. */
  @Query(
    "INSERT INTO PendingNodeEntity (positionKey, deviceSeq) VALUES (:positionKey, :deviceSeq) " +
      "ON CONFLICT(positionKey) DO UPDATE SET deviceSeq = MAX(deviceSeq, excluded.deviceSeq)",
  )
  suspend fun markNodePending(positionKey: ByteArray, deviceSeq: Long)

  /** Queues the move [origin] to [destination] for push, keeping the higher `deviceSeq`. */
  @Query(
    "INSERT INTO PendingMoveEntity (origin, destination, deviceSeq) " +
      "VALUES (:origin, :destination, :deviceSeq) " +
      "ON CONFLICT(origin, destination) DO UPDATE SET deviceSeq = MAX(deviceSeq, excluded.deviceSeq)",
  )
  suspend fun markMovePending(origin: ByteArray, destination: ByteArray, deviceSeq: Long)

  /** Inserts or replaces a manual hold row. */
  @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertHold(item: ManualHoldEntity)

  /** Inserts a manual hold, queuing its edge for push in the same transaction. */
  @Transaction
  suspend fun insertHoldAndMarkDirty(item: ManualHoldEntity) {
    insertHold(item)
    markMovePending(item.origin, item.destination, item.deviceSeq)
  }

  /** The manual hold on [origin] to [destination], tombstones included. */
  @Query("SELECT * FROM ManualHoldEntity WHERE origin = :origin AND destination = :destination")
  suspend fun getHoldIncludingDeleted(origin: ByteArray, destination: ByteArray): ManualHoldEntity?

  /** Every live manual hold on an edge from or to [position]. */
  @Query(
    "SELECT * FROM ManualHoldEntity WHERE isDeleted IS FALSE " +
      "AND (origin = :position OR destination = :position)",
  )
  suspend fun getHoldsTouching(position: ByteArray): List<ManualHoldEntity>

  /** Hard wipes every manual hold row. */
  @Query("DELETE FROM ManualHoldEntity") suspend fun eraseAllHolds()

  /** Inserts a node, replacing any existing row with the same key. */
  @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertNode(item: NodeEntity)

  /** Inserts moves, replacing any existing row with the same key. */
  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertMoves(items: Collection<MoveEntity>)

  /** Soft deletes a move, stamping its sync fields. */
  @Query(
    "UPDATE MoveEntity SET isDeleted = TRUE, ownIsGood = NULL, updatedAt = :updatedAt, originDevice = :originDevice, deviceSeq = :deviceSeq " +
      "WHERE isDeleted IS FALSE AND origin = :origin AND move = :move",
  )
  suspend fun softDeleteMove(
    origin: ByteArray,
    move: String,
    updatedAt: Instant,
    originDevice: String,
    deviceSeq: Long,
  )

  /** Live destination of [origin]/[move], or `null` when missing or already deleted. */
  @Query(
    "SELECT destination FROM MoveEntity WHERE isDeleted = 0 AND origin = :origin AND move = :move LIMIT 1",
  )
  suspend fun liveMoveDestination(origin: ByteArray, move: String): ByteArray?

  /**
   * Soft deletes [origin]/[move] and queues its edge for push. A no-op when the move is missing or
   * already deleted. The destination is read before the flip so the outbox names the edge.
   */
  @Transaction
  suspend fun softDeleteMoveAndMarkDirty(
    origin: ByteArray,
    move: String,
    updatedAt: Instant,
    originDevice: String,
    deviceSeq: Long,
  ) {
    val destination = liveMoveDestination(origin, move) ?: return
    softDeleteMove(origin, move, updatedAt, originDevice, deviceSeq)
    tombstoneHoldAndMarkDirty(origin, destination, move, updatedAt, originDevice, deviceSeq)
  }

  /** Writes a hold tombstone on [origin] to [destination] and queues its edge for push. */
  suspend fun tombstoneHoldAndMarkDirty(
    origin: ByteArray,
    destination: ByteArray,
    move: String,
    updatedAt: Instant,
    originDevice: String,
    deviceSeq: Long,
  ) {
    insertHoldAndMarkDirty(
      ManualHoldEntity(
        origin = origin,
        destination = destination,
        move = move,
        isGood = false,
        isDeleted = true,
        updatedAt = updatedAt,
        originDevice = originDevice,
        deviceSeq = deviceSeq,
      ),
    )
  }

  /** Every live move leaving or reaching [position]. */
  @Query(
    "SELECT * FROM MoveEntity WHERE isDeleted = 0 AND (origin = :position OR destination = :position)",
  )
  suspend fun liveMovesTouching(position: ByteArray): List<MoveEntity>

  /** Soft deletes every move leaving [origin], stamping the sync fields. */
  @Query(
    "UPDATE MoveEntity SET isDeleted = TRUE, ownIsGood = NULL, updatedAt = :updatedAt, originDevice = :originDevice, deviceSeq = :deviceSeq " +
      "WHERE isDeleted IS FALSE AND origin = :origin",
  )
  suspend fun softDeleteMoveFrom(
    origin: ByteArray,
    updatedAt: Instant,
    originDevice: String,
    deviceSeq: Long,
  )

  /** Soft deletes every move arriving at [destination], stamping the sync fields. */
  @Query(
    "UPDATE MoveEntity SET isDeleted = TRUE, ownIsGood = NULL, updatedAt = :updatedAt, originDevice = :originDevice, deviceSeq = :deviceSeq " +
      "WHERE isDeleted IS FALSE AND destination = :destination",
  )
  suspend fun softDeleteMoveTo(
    destination: ByteArray,
    updatedAt: Instant,
    originDevice: String,
    deviceSeq: Long,
  )

  @Transaction
  @Query("SELECT * FROM NodeEntity WHERE positionKey = :positionKey AND isDeleted IS FALSE")
  suspend fun getNode(positionKey: ByteArray): NodeWithMoves?

  /** [getNode] including tombstones, for conflict resolution against pulled sync rows. */
  @Transaction
  @Query("SELECT * FROM NodeEntity WHERE positionKey = :positionKey")
  suspend fun getNodeIncludingDeleted(positionKey: ByteArray): NodeWithMoves?

  /** Soft deletes a node row. Returns 1 when the node was live, 0 otherwise. */
  @Query(
    "UPDATE NodeEntity SET isDeleted = TRUE, updatedAt = :updatedAt, originDevice = :originDevice, deviceSeq = :deviceSeq " +
      "WHERE isDeleted IS FALSE AND positionKey = :positionKey",
  )
  suspend fun softDeleteNode(
    positionKey: ByteArray,
    updatedAt: Instant,
    originDevice: String,
    deviceSeq: Long,
  ): Int

  /**
   * Soft deletes a position and its incident moves, queuing the changes for push. Live incident
   * edges are read before the flips so the outbox names exactly the edges tombstoned here.
   */
  @Transaction
  suspend fun softDeletePositionAndMarkDirty(
    positionKey: ByteArray,
    updatedAt: Instant,
    originDevice: String,
    deviceSeq: Long,
  ) {
    val edges =
      liveMovesTouching(positionKey).map { Triple(it.origin, it.destination, it.move) } +
        getHoldsTouching(positionKey).map { Triple(it.origin, it.destination, it.move) }
    val nodeChanged = softDeleteNode(positionKey, updatedAt, originDevice, deviceSeq) > 0
    softDeleteMoveFrom(positionKey, updatedAt, originDevice, deviceSeq)
    softDeleteMoveTo(positionKey, updatedAt, originDevice, deviceSeq)
    if (nodeChanged) markNodePending(positionKey, deviceSeq)
    for ((origin, destination, move) in
      edges.distinctBy { it.first.toList() to it.second.toList() }) {
      tombstoneHoldAndMarkDirty(origin, destination, move, updatedAt, originDevice, deviceSeq)
    }
  }

  /** Hard wipes every node row. */
  @Query("DELETE FROM NodeEntity") suspend fun eraseAllNodes()

  /** Hard wipes every move row. */
  @Query("DELETE FROM MoveEntity") suspend fun eraseAllMoves()

  /** First page of non deleted nodes, ordered by position key. */
  @Transaction
  @Query("SELECT * FROM NodeEntity WHERE isDeleted IS FALSE ORDER BY positionKey ASC LIMIT :limit")
  suspend fun getNodesPage(limit: Int): List<NodeWithMoves>

  /** Page of non deleted nodes after [cursor], ordered by position key. */
  @Transaction
  @Query(
    "SELECT * FROM NodeEntity WHERE isDeleted IS FALSE AND positionKey > :cursor " +
      "ORDER BY positionKey ASC LIMIT :limit",
  )
  suspend fun getNodesPageAfter(cursor: ByteArray, limit: Int): List<NodeWithMoves>

  @Query("SELECT MAX(updatedAt) FROM NodeEntity") suspend fun getLastNodeUpdate(): Instant?

  @Query("SELECT MAX(updatedAt) FROM MoveEntity") suspend fun getLastMoveUpdate(): Instant?

  /**
   * Next learning card due on or before [now], earliest first. When [lastReviewedSince] is not
   * `null`, cards last reviewed before it are skipped.
   */
  @Query(
    "SELECT positionKey, dueDate, lastReview, firstReview, stability, difficulty, reps, lapses, phase, step " +
      "FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 " +
      "AND phase IN ('LEARNING', 'RELEARNING') AND dueDate <= :now " +
      "AND (:lastReviewedSince IS NULL OR lastReview >= :lastReviewedSince) " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId)) " +
      "ORDER BY dueDate ASC LIMIT 1",
  )
  suspend fun nextReadyLearningCard(
    now: Instant,
    repertoireId: String? = null,
    lastReviewedSince: Instant? = null,
  ): NodeCardProjection?

  /** Next learning card due after [now], earliest first. See [nextReadyLearningCard]. */
  @Query(
    "SELECT positionKey, dueDate, lastReview, firstReview, stability, difficulty, reps, lapses, phase, step " +
      "FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 " +
      "AND phase IN ('LEARNING', 'RELEARNING') AND dueDate > :now " +
      "AND (:lastReviewedSince IS NULL OR lastReview >= :lastReviewedSince) " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId)) " +
      "ORDER BY dueDate ASC LIMIT 1",
  )
  suspend fun nextPendingLearningCard(
    now: Instant,
    repertoireId: String? = null,
    lastReviewedSince: Instant? = null,
  ): NodeCardProjection?

  /** Next due review card before [dayEndExclusive], shallowest first. */
  @Query(
    "SELECT positionKey, dueDate, lastReview, firstReview, stability, difficulty, reps, lapses, phase, step " +
      "FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 AND phase = 'REVIEW' " +
      "AND dueDate < :dayEndExclusive " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId)) " +
      "ORDER BY depth ASC LIMIT 1",
  )
  suspend fun nextDueReviewCard(
    dayEndExclusive: Instant,
    repertoireId: String? = null,
  ): NodeCardProjection?

  /** Next due new card before [dayEndExclusive], shallowest then oldest first. */
  @Query(
    "SELECT positionKey, dueDate, lastReview, firstReview, stability, difficulty, reps, lapses, phase, step " +
      "FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 AND phase = 'NEW' " +
      "AND dueDate < :dayEndExclusive " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId)) " +
      "ORDER BY depth ASC, createdAt ASC LIMIT 1",
  )
  suspend fun nextDueNewCard(
    dayEndExclusive: Instant,
    repertoireId: String? = null,
  ): NodeCardProjection?

  /** Count of cards first reviewed within the day window. */
  @Query(
    "SELECT COUNT(*) FROM NodeEntity WHERE isDeleted = 0 " +
      "AND firstReview >= :dayStart AND firstReview < :dayEndExclusive",
  )
  suspend fun countIntroducedBetween(dayStart: Instant, dayEndExclusive: Instant): Int

  /** Count of cards last reviewed within the day window. */
  @Query(
    "SELECT COUNT(*) FROM NodeEntity WHERE isDeleted = 0 " +
      "AND lastReview >= :dayStart AND lastReview < :dayEndExclusive",
  )
  suspend fun countTrainedBetween(dayStart: Instant, dayEndExclusive: Instant): Int

  /** Count of trainable graduated cards due before [dayEndExclusive], optionally scoped. */
  @Query(
    "SELECT COUNT(*) FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 " +
      "AND phase = 'REVIEW' AND dueDate < :dayEndExclusive " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId))",
  )
  suspend fun countDueReviews(dayEndExclusive: Instant, repertoireId: String? = null): Int

  /** Count of trainable brand new cards due before [dayEndExclusive], optionally scoped. */
  @Query(
    "SELECT COUNT(*) FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 " +
      "AND phase = 'NEW' AND dueDate < :dayEndExclusive " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId))",
  )
  suspend fun countDueNew(dayEndExclusive: Instant, repertoireId: String? = null): Int

  /** Count of trainable cards currently mid learning, optionally scoped. */
  @Query(
    "SELECT COUNT(*) FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 " +
      "AND phase IN ('LEARNING', 'RELEARNING') " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId))",
  )
  suspend fun countInSession(repertoireId: String? = null): Int

  /**
   * Count of trainable cards in one of the mid learning [phases] last reviewed before [dayStart],
   * optionally scoped.
   */
  @Query(
    "SELECT COUNT(*) FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 " +
      "AND phase IN (:phases) " +
      "AND (lastReview IS NULL OR lastReview < :dayStart) " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId))",
  )
  suspend fun countCarriedOverInSession(
    dayStart: Instant,
    phases: List<String>,
    repertoireId: String? = null,
  ): Int

  /** Computes the day's scheduling tallies in one transaction, unscoped. */
  @Transaction
  suspend fun getSchedulingCounts(dayStart: Instant, dayEndExclusive: Instant): SchedulingCounts =
    SchedulingCounts(
      introducedToday = countIntroducedBetween(dayStart, dayEndExclusive),
      trainedToday = countTrainedBetween(dayStart, dayEndExclusive),
      dueReviews = countDueReviews(dayEndExclusive),
      dueNew = countDueNew(dayEndExclusive),
      inSession = countInSession(),
      carriedOverInSession = countCarriedOverInSession(dayStart, IN_SESSION_PHASE_NAMES),
    )

  /** See [DatabaseQueryManager.getScopedCounts]. */
  @Transaction
  suspend fun getScopedCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
    repertoireId: String,
  ): ScopedSchedulingCounts =
    ScopedSchedulingCounts(
      dueReviews = countDueReviews(dayEndExclusive, repertoireId),
      dueNew = countDueNew(dayEndExclusive, repertoireId),
      inSession = countInSession(repertoireId),
      carriedOverInSession =
        countCarriedOverInSession(dayStart, IN_SESSION_PHASE_NAMES, repertoireId),
    )

  /** Eligible projections among [keys]: learning, or due before [dayEndExclusive]. */
  @Query(
    "SELECT positionKey, dueDate, lastReview, firstReview, stability, difficulty, reps, lapses, phase, step " +
      "FROM NodeEntity WHERE isDeleted = 0 AND hasGoodOutgoing = 1 AND positionKey IN (:keys) " +
      "AND (phase IN ('LEARNING', 'RELEARNING') OR dueDate < :dayEndExclusive) " +
      "AND (:repertoireId IS NULL OR EXISTS(SELECT 1 FROM NodeRepertoireTrainableEntity t " +
      "WHERE t.positionKey = NodeEntity.positionKey AND t.repertoireId = :repertoireId))",
  )
  suspend fun eligibleAmong(
    keys: List<ByteArray>,
    dayEndExclusive: Instant,
    repertoireId: String? = null,
  ): List<NodeCardProjection>

  /** Destinations of every non deleted move leaving [origin]. */
  @Query("SELECT destination FROM MoveEntity WHERE isDeleted = 0 AND origin = :origin")
  suspend fun childrenOf(origin: ByteArray): List<ByteArray>

  /** Number of non deleted moves arriving at [destination]. */
  @Query("SELECT COUNT(*) FROM MoveEntity WHERE isDeleted = 0 AND destination = :destination")
  suspend fun incomingCount(destination: ByteArray): Int

  /** Number of non deleted rows among [positionKeys] that have been reviewed at least once. */
  @Query(
    "SELECT COUNT(*) FROM NodeEntity WHERE isDeleted = 0 AND lastReview IS NOT NULL " +
      "AND positionKey IN (:positionKeys)",
  )
  suspend fun countReviewed(positionKeys: List<ByteArray>): Int

  /** Whether a non deleted node row exists for [positionKey]. */
  @Query(
    "SELECT EXISTS(SELECT 1 FROM NodeEntity WHERE isDeleted = 0 AND positionKey = :positionKey)",
  )
  suspend fun nodeExists(positionKey: ByteArray): Boolean
}
