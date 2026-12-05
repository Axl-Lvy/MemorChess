@file:OptIn(ExperimentalWasmJsInterop::class)
@file:Suppress("UNCHECKED_CAST_TO_EXTERNAL_INTERFACE")

package proj.memorchess.axl.core.data

import com.juul.indexeddb.Cursor
import com.juul.indexeddb.Database
import com.juul.indexeddb.Key
import com.juul.indexeddb.bound
import com.juul.indexeddb.lowerBound
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.JsArray
import kotlin.js.set
import kotlin.js.toJsNumber
import kotlin.js.toJsString
import kotlin.time.Instant
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.get
import org.khronos.webgl.set
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.date.DateUtil.truncateToSeconds
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.graph.TrainingEntry
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/** JS object stored in the "nodes" object store. */
private external interface JsNodeEntity : JsAny {
  var positionKey: Uint8Array
  var dueDate: Double // epoch seconds
  var lastReview: Double // epoch seconds, 0 means null (brand new card)
  var firstReview: Double // epoch seconds, 0 means null (never reviewed card)
  var stability: Double
  var difficulty: Double
  var reps: Int
  var lapses: Int
  var phase: String // CardPhase name
  var step: Int
  var depth: Int
  var hasGoodOutgoing: Int // 0/1; IndexedDB cannot range-index a JS boolean directly
  var createdAt: Double // epoch seconds (Double avoids Long to BigInt)
  var isDeleted: Boolean
  var updatedAt: Double // epoch seconds (Double avoids Long to BigInt)
  var originDevice: String
  var deviceSeq: Double // avoids Long→BigInt, same reasoning as createdAt/updatedAt
}

/** JS object stored in the "moves" object store. */
private external interface JsMoveEntity : JsAny {
  var origin: Uint8Array
  var destination: Uint8Array
  var move: String
  var isGood: Boolean
  var ownIsGood: Boolean? // null without a manual hold
  var isDeleted: Boolean
  var createdAt: Double // epoch seconds (Double avoids Long→BigInt)
  var updatedAt: Double // epoch seconds (Double avoids Long→BigInt)
  var originDevice: String
  var deviceSeq: Double // avoids Long→BigInt, same reasoning as createdAt/updatedAt
}

/** The `deviceSeq` every pending record carries: the seq of the write that marked its row. */
private external interface JsPending : JsAny {
  var deviceSeq: Double // avoids Long→BigInt
}

/** JS object stored in the "pendingNodes" object store. */
private external interface JsPendingNode : JsPending {
  var positionKey: Uint8Array
}

/** JS object stored in the "pendingMoves" object store. */
private external interface JsPendingMove : JsPending {
  var origin: Uint8Array
  var destination: Uint8Array
}

/** JS object stored in the "pendingRepertoires" object store. */
private external interface JsPendingRepertoire : JsPending {
  var id: String
}

/** JS object stored in the "pendingTags" object store. */
private external interface JsPendingTag : JsPending {
  var origin: Uint8Array
  var destination: Uint8Array
  var repertoireId: String
}

/** JS object stored in the "pendingSettings" object store. */
private external interface JsPendingSetting : JsPending {
  var settingKey: String
}

/** JS object stored in the "repertoires" object store. */
private external interface JsRepertoireEntity : JsAny {
  var id: String
  var name: String
  var color: String? // RepertoireColor name, or null
  var installedVersion: Int? // null for a repertoire the user created
  var isDeleted: Boolean
  var updatedAt: Double // epoch seconds
  var originDevice: String
  var deviceSeq: Double // avoids Long→BigInt
}

/** JS object stored in the "edgeRepertoireTags" object store. */
private external interface JsEdgeRepertoireTagEntity : JsAny {
  var origin: Uint8Array
  var destination: Uint8Array
  var repertoireId: String
  var move: String
  var isGood: Boolean? // null for a membership only tag
  var isDeleted: Boolean
  var updatedAt: Double // epoch seconds
  var originDevice: String
  var deviceSeq: Double // avoids Long→BigInt
}

/** JS object stored in the "manualHolds" object store. */
private external interface JsManualHoldEntity : JsAny {
  var origin: Uint8Array
  var destination: Uint8Array
  var move: String
  var isGood: Boolean
  var isDeleted: Boolean
  var updatedAt: Double // epoch seconds
  var originDevice: String
  var deviceSeq: Double // avoids Long→BigInt
}

/** JS object stored in the "nodeRepertoireTrainable" object store. */
private external interface JsNodeRepertoireTrainableEntity : JsAny {
  var positionKey: Uint8Array
  var repertoireId: String
  var lastReview: Double // epoch seconds; 0 means null, same convention as JsNodeEntity
}

private fun <T : JsAny> emptyObject(): T = js("({})")

/** Converts a [JsArray] returned by IndexedDB `getAll()` to a Kotlin [List]. */
@Suppress("UNCHECKED_CAST")
private fun <T : JsAny> JsArray<*>.toList(): List<T> {
  val result = mutableListOf<T>()
  for (i in 0 until length) {
    val item = this[i] ?: continue
    result.add(item as T)
  }
  return result
}

/** Stores [this] as its [PositionKey.toBytes] bytes, a binary IndexedDB key. */
private fun PositionKey.toJsKey(): Uint8Array {
  val bytes = this.toBytes()
  val array = Uint8Array(bytes.size)
  for (i in bytes.indices) array[i] = bytes[i]
  return array
}

private fun Uint8Array.toPositionKey(): PositionKey =
  checkNotNull(PositionKey.fromBytesOrNull(ByteArray(length) { this[it] })) {
    "corrupt position key"
  }

private fun JsMoveEntity.toDataMove(): DataMove =
  DataMove(
    origin = origin.toPositionKey(),
    destination = destination.toPositionKey(),
    move = move,
    isGood = isGood,
    ownIsGood = ownIsGood,
    isDeleted = isDeleted,
    createdAt = Instant.fromEpochSeconds(createdAt.toLong()),
    updatedAt = Instant.fromEpochSeconds(updatedAt.toLong()),
    holdStamp =
      if (originDevice.isEmpty()) null
      else WriteStamp(DeviceId(originDevice), DeviceSeq(deviceSeq.toLong())),
  )

private fun JsNodeEntity.toDataNode(
  previousMoves: List<DataMove>,
  nextMoves: List<DataMove>,
  includeDeletedMoves: Boolean = false,
): DataNode {
  val lastReviewSec = lastReview.toLong()
  val firstReviewSec = firstReview.toLong()
  return DataNode(
    positionKey = positionKey.toPositionKey(),
    previousAndNextMoves =
      PreviousAndNextMoves(
        previousMoves.filter { includeDeletedMoves || !it.isDeleted },
        nextMoves.filter { includeDeletedMoves || !it.isDeleted },
      ),
    cardState =
      CardState(
        dueDate = Instant.fromEpochSeconds(dueDate.toLong()),
        lastReview = if (lastReviewSec == 0L) null else Instant.fromEpochSeconds(lastReviewSec),
        firstReview = if (firstReviewSec == 0L) null else Instant.fromEpochSeconds(firstReviewSec),
        stability = stability,
        difficulty = difficulty,
        reps = reps,
        lapses = lapses,
        phase = runCatching { CardPhase.valueOf(phase) }.getOrDefault(CardPhase.NEW),
        step = step,
      ),
    depth = depth,
    updatedAt = Instant.fromEpochSeconds(updatedAt.toLong()),
    isDeleted = isDeleted,
    hasGoodOutgoing = hasGoodOutgoing == 1,
    createdAt = Instant.fromEpochSeconds(createdAt.toLong()),
    originDevice = DeviceId(originDevice),
    deviceSeq = DeviceSeq(deviceSeq.toLong()),
  )
}

/** Builds a [TrainingEntry] from a node row without loading its edges. */
private fun JsNodeEntity.toTrainingEntry(): TrainingEntry {
  val lastReviewSec = lastReview.toLong()
  val firstReviewSec = firstReview.toLong()
  return TrainingEntry(
    positionKey.toPositionKey(),
    CardState(
      dueDate = Instant.fromEpochSeconds(dueDate.toLong()),
      lastReview = if (lastReviewSec == 0L) null else Instant.fromEpochSeconds(lastReviewSec),
      firstReview = if (firstReviewSec == 0L) null else Instant.fromEpochSeconds(firstReviewSec),
      stability = stability,
      difficulty = difficulty,
      reps = reps,
      lapses = lapses,
      phase = runCatching { CardPhase.valueOf(phase) }.getOrDefault(CardPhase.NEW),
      step = step,
    ),
  )
}

/** Builds a JS array usable as a compound IndexedDB key from already-JS values. */
private fun jsKeyArray(vararg elements: JsAny): JsArray<JsAny> {
  val array = JsArray<JsAny>()
  for ((index, element) in elements.withIndex()) {
    array[index] = element
  }
  return array
}

private fun Int.toJsKey(): JsAny = toDouble().toJsNumber()

private fun Double.toJsKey(): JsAny = toJsNumber()

// Sentinels spanning the full ordered domain of a compound key slot.
private val LOW_NUMBER: JsAny = Double.NEGATIVE_INFINITY.toJsNumber()
private val HIGH_NUMBER: JsAny = Double.POSITIVE_INFINITY.toJsNumber()

private fun DataNode.toJsNodeEntity(): JsNodeEntity {
  val node = this
  return emptyObject<JsNodeEntity>().apply {
    positionKey = node.positionKey.toJsKey()
    dueDate = node.cardState.dueDate.epochSeconds.toDouble()
    lastReview = node.cardState.lastReview?.epochSeconds?.toDouble() ?: 0.0
    firstReview = node.cardState.firstReview?.epochSeconds?.toDouble() ?: 0.0
    stability = node.cardState.stability
    difficulty = node.cardState.difficulty
    reps = node.cardState.reps
    lapses = node.cardState.lapses
    phase = node.cardState.phase.name
    step = node.cardState.step
    depth = node.depth
    hasGoodOutgoing =
      if (node.previousAndNextMoves.nextMoves.values.any { it.isGood == true && !it.isDeleted }) {
        1
      } else {
        0
      }
    createdAt = node.createdAt.epochSeconds.toDouble()
    isDeleted = node.isDeleted
    updatedAt = node.updatedAt.epochSeconds.toDouble()
    originDevice = node.originDevice.value
    deviceSeq = node.deviceSeq.value.toDouble()
  }
}

private fun DataMove.toJsMoveEntity(): JsMoveEntity {
  val dataMove = this
  val isGoodValue = dataMove.isGood
  checkNotNull(isGoodValue) {
    "A DataMove must have a isGood value to be inserted into the database"
  }
  return emptyObject<JsMoveEntity>().apply {
    origin = dataMove.origin.toJsKey()
    destination = dataMove.destination.toJsKey()
    move = dataMove.move
    isGood = isGoodValue
    ownIsGood = dataMove.ownIsGood
    isDeleted = dataMove.isDeleted
    createdAt = dataMove.createdAt.epochSeconds.toDouble()
    updatedAt = dataMove.updatedAt.epochSeconds.toDouble()
    originDevice = dataMove.holdStamp?.originDevice?.value ?: ""
    deviceSeq = (dataMove.holdStamp?.deviceSeq?.value ?: 0L).toDouble()
  }
}

private fun DataRepertoire.toJsRepertoireEntity(): JsRepertoireEntity {
  val repertoire = this
  return emptyObject<JsRepertoireEntity>().apply {
    id = repertoire.id
    name = repertoire.name
    color = repertoire.color?.name
    installedVersion = repertoire.installedVersion
    isDeleted = repertoire.isDeleted
    updatedAt = repertoire.updatedAt.epochSeconds.toDouble()
    originDevice = repertoire.originDevice.value
    deviceSeq = repertoire.deviceSeq.value.toDouble()
  }
}

private fun JsRepertoireEntity.toDataRepertoire(): DataRepertoire =
  DataRepertoire(
    id = id,
    name = name,
    color = color?.let(RepertoireColor::fromNameOrNull),
    installedVersion = installedVersion,
    isDeleted = isDeleted,
    updatedAt = Instant.fromEpochSeconds(updatedAt.toLong()),
    originDevice = DeviceId(originDevice),
    deviceSeq = DeviceSeq(deviceSeq.toLong()),
  )

private fun DataManualHold.toJsManualHoldEntity(): JsManualHoldEntity {
  val hold = this
  return emptyObject<JsManualHoldEntity>().apply {
    origin = hold.origin.toJsKey()
    destination = hold.destination.toJsKey()
    move = hold.move
    isGood = hold.isGood
    isDeleted = hold.isDeleted
    updatedAt = hold.updatedAt.epochSeconds.toDouble()
    originDevice = hold.originDevice.value
    deviceSeq = hold.deviceSeq.value.toDouble()
  }
}

private fun JsManualHoldEntity.toDataManualHold(): DataManualHold =
  DataManualHold(
    origin = origin.toPositionKey(),
    destination = destination.toPositionKey(),
    move = move,
    isGood = isGood,
    isDeleted = isDeleted,
    updatedAt = Instant.fromEpochSeconds(updatedAt.toLong()),
    originDevice = DeviceId(originDevice),
    deviceSeq = DeviceSeq(deviceSeq.toLong()),
  )

private fun DataEdgeRepertoireTag.toJsEdgeRepertoireTagEntity(): JsEdgeRepertoireTagEntity {
  val tag = this
  return emptyObject<JsEdgeRepertoireTagEntity>().apply {
    origin = tag.origin.toJsKey()
    destination = tag.destination.toJsKey()
    repertoireId = tag.repertoireId
    move = tag.move
    isGood = tag.isGood
    isDeleted = tag.isDeleted
    updatedAt = tag.updatedAt.epochSeconds.toDouble()
    originDevice = tag.originDevice.value
    deviceSeq = tag.deviceSeq.value.toDouble()
  }
}

private fun JsEdgeRepertoireTagEntity.toDataEdgeRepertoireTag(): DataEdgeRepertoireTag =
  DataEdgeRepertoireTag(
    origin = origin.toPositionKey(),
    destination = destination.toPositionKey(),
    repertoireId = repertoireId,
    move = move,
    isGood = isGood,
    isDeleted = isDeleted,
    updatedAt = Instant.fromEpochSeconds(updatedAt.toLong()),
    originDevice = DeviceId(originDevice),
    deviceSeq = DeviceSeq(deviceSeq.toLong()),
  )

/** The pending store that holds this kind of key. */
private fun DirtyKey.pendingStore(): String =
  when (this) {
    is DirtyKey.NodeKey -> PENDING_NODES_STORE
    is DirtyKey.EdgeKey -> PENDING_MOVES_STORE
    is DirtyKey.RepertoireKey -> PENDING_REPERTOIRES_STORE
    is DirtyKey.TagKey -> PENDING_TAGS_STORE
    is DirtyKey.SettingKey -> PENDING_SETTINGS_STORE
  }

/** This key in its pending store, shaped like the key of the row it names. */
private fun DirtyKey.pendingKey(): Key =
  when (this) {
    is DirtyKey.NodeKey -> Key(positionKey.toJsKey())
    is DirtyKey.EdgeKey -> Key(origin.toJsKey(), destination.toJsKey())
    is DirtyKey.RepertoireKey -> Key(repertoireId.toJsString())
    is DirtyKey.TagKey -> Key(origin.toJsKey(), destination.toJsKey(), repertoireId.toJsString())
    is DirtyKey.SettingKey -> Key(key.toJsString())
  }

/** The record that marks this key at [deviceSeq] in its pending store. */
private fun DirtyKey.toPendingRecord(deviceSeq: Long): JsPending {
  val record: JsPending =
    when (this) {
      is DirtyKey.NodeKey ->
        emptyObject<JsPendingNode>().also { it.positionKey = positionKey.toJsKey() }
      is DirtyKey.EdgeKey ->
        emptyObject<JsPendingMove>().also {
          it.origin = origin.toJsKey()
          it.destination = destination.toJsKey()
        }
      is DirtyKey.RepertoireKey -> emptyObject<JsPendingRepertoire>().also { it.id = repertoireId }
      is DirtyKey.TagKey ->
        emptyObject<JsPendingTag>().also {
          it.origin = origin.toJsKey()
          it.destination = destination.toJsKey()
          it.repertoireId = repertoireId
        }
      is DirtyKey.SettingKey -> emptyObject<JsPendingSetting>().also { it.settingKey = key }
    }
  record.deviceSeq = deviceSeq.toDouble()
  return record
}

private fun JsPendingNode.toOutboxEntry(): OutboxEntry =
  OutboxEntry(DirtyKey.NodeKey(positionKey.toPositionKey()), DeviceSeq(deviceSeq.toLong()))

private fun JsPendingMove.toOutboxEntry(): OutboxEntry =
  OutboxEntry(
    DirtyKey.EdgeKey(origin.toPositionKey(), destination.toPositionKey()),
    DeviceSeq(deviceSeq.toLong()),
  )

private fun JsPendingRepertoire.toOutboxEntry(): OutboxEntry =
  OutboxEntry(DirtyKey.RepertoireKey(id), DeviceSeq(deviceSeq.toLong()))

private fun JsPendingTag.toOutboxEntry(): OutboxEntry =
  OutboxEntry(
    DirtyKey.TagKey(origin.toPositionKey(), destination.toPositionKey(), repertoireId),
    DeviceSeq(deviceSeq.toLong()),
  )

private fun JsPendingSetting.toOutboxEntry(): OutboxEntry =
  OutboxEntry(DirtyKey.SettingKey(settingKey), DeviceSeq(deviceSeq.toLong()))

internal const val NODES_STORE = "nodes"
internal const val MOVES_STORE = "moves"
internal const val EXPLORER_CACHE_STORE = "explorerCache"
internal const val PENDING_NODES_STORE = "pendingNodes"
internal const val PENDING_MOVES_STORE = "pendingMoves"
internal const val PENDING_REPERTOIRES_STORE = "pendingRepertoires"
internal const val PENDING_TAGS_STORE = "pendingTags"
internal const val PENDING_SETTINGS_STORE = "pendingSettings"

/** Every pending store, one per kind of [DirtyKey]. */
internal val PENDING_STORES =
  arrayOf(
    PENDING_NODES_STORE,
    PENDING_MOVES_STORE,
    PENDING_REPERTOIRES_STORE,
    PENDING_TAGS_STORE,
    PENDING_SETTINGS_STORE,
  )
internal const val DAILY_ACTIVITY_STORE = "dailyActivity"
internal const val REPERTOIRES_STORE = "repertoires"
internal const val TAGS_STORE = "edgeRepertoireTags"
internal const val MANUAL_HOLDS_STORE = "manualHolds"
internal const val NODE_REPERTOIRE_TRAINABLE_STORE = "nodeRepertoireTrainable"
internal const val DB_NAME = "memorchess"
internal const val DB_VERSION = 18

/** Compound-key value for `hasGoodOutgoing = true`. */
private val GOOD: JsAny = 1.toJsKey()

/** The two in-session phases, used to span both LEARNING and RELEARNING with bounded queries. */
private val IN_SESSION_PHASES = listOf(CardPhase.LEARNING.name, CardPhase.RELEARNING.name)

/** Local database for wasmJs backed by IndexedDB. */
object JsLocalDatabaseQueryManager : DatabaseQueryManager {

  private suspend fun db(): Database = getIndexedDb()

  /**
   * Queues [key] at [deviceSeq] in its pending store, keeping the higher sequence on a repeat mark.
   * Callable inside a row's write transaction, so the row change and its mark commit together.
   */
  private suspend fun com.juul.indexeddb.WriteTransaction.markPending(
    key: DirtyKey,
    deviceSeq: DeviceSeq,
  ) {
    val store = objectStore(key.pendingStore())
    val existing = store.get(key.pendingKey())?.unsafeCast<JsPending>()
    val newSeq = maxOf(existing?.deviceSeq?.toLong() ?: Long.MIN_VALUE, deviceSeq.value)
    store.put(key.toPendingRecord(newSeq))
  }

  override suspend fun insertNodes(vararg positions: DataNode) {
    val database = db()
    database.writeTransaction(NODES_STORE, MOVES_STORE, PENDING_NODES_STORE) {
      val nodesStore = objectStore(NODES_STORE)
      val movesStore = objectStore(MOVES_STORE)
      for (dataNode in positions) {
        nodesStore.put(dataNode.toJsNodeEntity())
        val allMoves =
          dataNode.previousAndNextMoves.previousMoves.values +
            dataNode.previousAndNextMoves.nextMoves.values
        for (move in allMoves) {
          movesStore.put(move.toJsMoveEntity())
        }
        markPending(DirtyKey.NodeKey(dataNode.positionKey), dataNode.deviceSeq)
      }
    }
  }

  override suspend fun getPosition(positionKey: PositionKey): DataNode? {
    val database = db()
    return database.transaction(NODES_STORE, MOVES_STORE) {
      val jsNode =
        objectStore(NODES_STORE).get(Key(positionKey.toJsKey()))?.unsafeCast<JsNodeEntity>()
          ?: return@transaction null
      if (jsNode.isDeleted) return@transaction null

      val movesStore = objectStore(MOVES_STORE)
      val nextMoves: List<JsMoveEntity> =
        movesStore.index("origin").getAll(Key(positionKey.toJsKey())).toList()
      val previousMoves: List<JsMoveEntity> =
        movesStore.index("destination").getAll(Key(positionKey.toJsKey())).toList()

      jsNode.toDataNode(previousMoves.map { it.toDataMove() }, nextMoves.map { it.toDataMove() })
    }
  }

  override suspend fun getPositionIncludingDeleted(positionKey: PositionKey): DataNode? {
    val database = db()
    return database.transaction(NODES_STORE, MOVES_STORE) {
      val jsNode =
        objectStore(NODES_STORE).get(Key(positionKey.toJsKey()))?.unsafeCast<JsNodeEntity>()
          ?: return@transaction null
      val movesStore = objectStore(MOVES_STORE)
      val nextMoves: List<JsMoveEntity> =
        movesStore.index("origin").getAll(Key(positionKey.toJsKey())).toList()
      val previousMoves: List<JsMoveEntity> =
        movesStore.index("destination").getAll(Key(positionKey.toJsKey())).toList()
      jsNode.toDataNode(
        previousMoves.map { it.toDataMove() },
        nextMoves.map { it.toDataMove() },
        includeDeletedMoves = true,
      )
    }
  }

  /** Writes [node]'s row only, without moves or an outbox entry. */
  override suspend fun applyRemoteNode(node: DataNode) {
    val database = db()
    database.writeTransaction(NODES_STORE) { objectStore(NODES_STORE).put(node.toJsNodeEntity()) }
  }

  /** Writes [move]'s row directly, without queuing an outbox entry. */
  override suspend fun applyRemoteMove(move: DataMove) {
    val database = db()
    database.writeTransaction(MOVES_STORE) { objectStore(MOVES_STORE).put(move.toJsMoveEntity()) }
  }

  override suspend fun getNodesPage(cursor: PositionKey?, limit: Int): NodesPage {
    require(limit > 0) { "Page limit must be strictly positive, was $limit" }
    val database = db()
    return database.transaction(NODES_STORE, MOVES_STORE) {
      val nodesStore = objectStore(NODES_STORE)
      val movesStore = objectStore(MOVES_STORE)
      // Open lower bound: the page starts strictly after the cursor.
      val range = cursor?.let { lowerBound(it.toJsKey(), open = true) }
      val live = mutableListOf<JsNodeEntity>()
      nodesStore
        .openCursor(range, Cursor.Direction.Next)
        .map { it.value as JsNodeEntity }
        // Deleted rows are skipped, so the page holds up to `limit` live nodes.
        .firstOrNull { jsNode ->
          if (!jsNode.isDeleted) {
            live.add(jsNode)
          }
          live.size >= limit
        }

      val nodes = live.map { jsNode ->
        val key = jsNode.positionKey
        val nextMoves: List<JsMoveEntity> = movesStore.index("origin").getAll(Key(key)).toList()
        val previousMoves: List<JsMoveEntity> =
          movesStore.index("destination").getAll(Key(key)).toList()
        jsNode.toDataNode(
          previousMoves = previousMoves.map { it.toDataMove() },
          nextMoves = nextMoves.map { it.toDataMove() },
        )
      }
      val nextCursor = if (nodes.size == limit) nodes.last().positionKey else null
      NodesPage(nodes, nextCursor)
    }
  }

  override suspend fun deletePosition(
    position: PositionKey,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) {
    val database = db()
    database.writeTransaction(
      NODES_STORE,
      MOVES_STORE,
      MANUAL_HOLDS_STORE,
      PENDING_NODES_STORE,
      PENDING_MOVES_STORE,
    ) {
      val originMoves: List<JsMoveEntity> =
        objectStore(MOVES_STORE).index("origin").getAll(Key(position.toJsKey())).toList()
      val destMoves: List<JsMoveEntity> =
        objectStore(MOVES_STORE).index("destination").getAll(Key(position.toJsKey())).toList()
      val incidentMoves = originMoves + destMoves
      softDeletePosition(position, incidentMoves, originDevice, deviceSeq, updatedAt)
    }
  }

  /** Flips [position]'s row and its [incidentMoves] to deleted, queuing their pending marks. */
  private suspend fun com.juul.indexeddb.WriteTransaction.softDeletePosition(
    position: PositionKey,
    incidentMoves: List<JsMoveEntity>,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) {
    val nodesStore = objectStore(NODES_STORE)
    val movesStore = objectStore(MOVES_STORE)
    val jsNode = nodesStore.get(Key(position.toJsKey()))?.unsafeCast<JsNodeEntity>()
    if (jsNode != null && !jsNode.isDeleted) {
      jsNode.isDeleted = true
      jsNode.updatedAt = updatedAt.epochSeconds.toDouble()
      jsNode.originDevice = originDevice.value
      jsNode.deviceSeq = deviceSeq.value.toDouble()
      nodesStore.put(jsNode)
      markPending(DirtyKey.NodeKey(position), deviceSeq)
    }
    val holdsStore = objectStore(MANUAL_HOLDS_STORE)
    val key = Key(position.toJsKey())
    val liveHolds =
      (holdsStore.index("origin").getAll(key).toList<JsManualHoldEntity>() +
          holdsStore.index("destination").getAll(key).toList<JsManualHoldEntity>())
        .filter { !it.isDeleted }
    for (hold in liveHolds) {
      putHoldTombstone(
        hold.origin.toPositionKey(),
        hold.destination.toPositionKey(),
        hold.move,
        originDevice,
        deviceSeq,
        updatedAt,
      )
    }
    for (move in incidentMoves) {
      if (move.isDeleted) continue
      move.isDeleted = true
      move.ownIsGood = null
      move.updatedAt = updatedAt.epochSeconds.toDouble()
      move.originDevice = originDevice.value
      move.deviceSeq = deviceSeq.value.toDouble()
      movesStore.put(move)
      putHoldTombstone(
        move.origin.toPositionKey(),
        move.destination.toPositionKey(),
        move.move,
        originDevice,
        deviceSeq,
        updatedAt,
      )
    }
  }

  /** Writes a hold tombstone on [origin] to [destination] and queues its edge for push. */
  private suspend fun com.juul.indexeddb.WriteTransaction.putHoldTombstone(
    origin: PositionKey,
    destination: PositionKey,
    move: String,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) {
    objectStore(MANUAL_HOLDS_STORE)
      .put(
        DataManualHold(
            origin = origin,
            destination = destination,
            move = move,
            isGood = false,
            isDeleted = true,
            updatedAt = updatedAt,
            originDevice = originDevice,
            deviceSeq = deviceSeq,
          )
          .toJsManualHoldEntity(),
      )
    markPending(DirtyKey.EdgeKey(origin, destination), deviceSeq)
  }

  override suspend fun deleteMove(
    origin: PositionKey,
    move: String,
    originDevice: DeviceId,
    deviceSeq: DeviceSeq,
    updatedAt: Instant,
  ) {
    val database = db()
    database.writeTransaction(MOVES_STORE, MANUAL_HOLDS_STORE, PENDING_MOVES_STORE) {
      val movesStore = objectStore(MOVES_STORE)
      val moves: List<JsMoveEntity> =
        movesStore.index("origin").getAll(Key(origin.toJsKey())).toList()
      for (m in moves) {
        if (m.move != move || m.isDeleted) continue
        m.isDeleted = true
        m.ownIsGood = null
        m.updatedAt = updatedAt.epochSeconds.toDouble()
        m.originDevice = originDevice.value
        m.deviceSeq = deviceSeq.value.toDouble()
        movesStore.put(m)
        putHoldTombstone(
          origin,
          m.destination.toPositionKey(),
          move,
          originDevice,
          deviceSeq,
          updatedAt,
        )
      }
    }
  }

  override suspend fun eraseAll() {
    val database = db()
    database.writeTransaction(
      NODES_STORE,
      MOVES_STORE,
      REPERTOIRES_STORE,
      TAGS_STORE,
      MANUAL_HOLDS_STORE,
      *PENDING_STORES,
    ) {
      objectStore(MOVES_STORE).clear()
      objectStore(NODES_STORE).clear()
      objectStore(REPERTOIRES_STORE).clear()
      objectStore(TAGS_STORE).clear()
      objectStore(MANUAL_HOLDS_STORE).clear()
      for (store in PENDING_STORES) objectStore(store).clear()
    }
  }

  override suspend fun nextReadyLearningCard(
    now: Instant,
    repertoireId: String?,
    lastReviewedSince: Instant?,
  ): TrainingEntry? =
    nextLearningCard(
      dueBound = now.epochSeconds.toDouble(),
      ready = true,
      repertoireId = repertoireId,
      lastReviewedSince = lastReviewedSince,
    )

  override suspend fun nextPendingLearningCard(
    now: Instant,
    repertoireId: String?,
    lastReviewedSince: Instant?,
  ): TrainingEntry? =
    nextLearningCard(
      dueBound = now.epochSeconds.toDouble(),
      ready = false,
      repertoireId = repertoireId,
      lastReviewedSince = lastReviewedSince,
    )

  /**
   * Earliest-due in-session card: due at or before [now] when [ready], otherwise after it. Runs one
   * bounded cursor per in-session phase on `good_phase_due` and keeps the smaller due date, to
   * match the Room query. A card last reviewed before [lastReviewedSince] is skipped, and so is a
   * never reviewed one (stored as `0.0`), like a `NULL` in Room.
   */
  private suspend fun nextLearningCard(
    dueBound: Double,
    ready: Boolean,
    repertoireId: String?,
    lastReviewedSince: Instant?,
  ): TrainingEntry? {
    val reviewedSince = lastReviewedSince?.epochSeconds?.toDouble()
    val database = db()
    return database.transaction(NODES_STORE, NODE_REPERTOIRE_TRAINABLE_STORE) {
      val index = objectStore(NODES_STORE).index("good_phase_due")
      var best: JsNodeEntity? = null
      for (phase in IN_SESSION_PHASES) {
        val range =
          if (ready) {
            bound(
              jsKeyArray(GOOD, phase.toJsString(), LOW_NUMBER),
              jsKeyArray(GOOD, phase.toJsString(), dueBound.toJsKey()),
            )
          } else {
            bound(
              jsKeyArray(GOOD, phase.toJsString(), dueBound.toJsKey()),
              jsKeyArray(GOOD, phase.toJsString(), HIGH_NUMBER),
              lowerOpen = true,
            )
          }
        // The index is ordered by due date, so the first live row is the earliest candidate.
        val candidate =
          index
            .openCursor(range, Cursor.Direction.Next)
            .map { it.value as JsNodeEntity }
            .firstOrNull {
              !it.isDeleted &&
                (reviewedSince == null || it.lastReview >= reviewedSince) &&
                isTrainableFor(it.positionKey, repertoireId)
            }
        if (candidate != null && (best == null || candidate.dueDate < best.dueDate)) {
          best = candidate
        }
      }
      best?.toTrainingEntry()
    }
  }

  override suspend fun nextDueReviewCard(
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? {
    val database = db()
    val end = dayEndExclusive.epochSeconds.toDouble()
    return database.transaction(NODES_STORE, NODE_REPERTOIRE_TRAINABLE_STORE) {
      dueGoodRows(phase = CardPhase.REVIEW.name, dayEnd = end, repertoireId = repertoireId)
        .minWithOrNull(compareBy { it.depth })
        ?.toTrainingEntry()
    }
  }

  override suspend fun nextDueNewCard(
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? {
    val database = db()
    val end = dayEndExclusive.epochSeconds.toDouble()
    return database.transaction(NODES_STORE, NODE_REPERTOIRE_TRAINABLE_STORE) {
      dueGoodRows(phase = CardPhase.NEW.name, dayEnd = end, repertoireId = repertoireId)
        .minWithOrNull(compareBy({ it.depth }, { it.createdAt }))
        ?.toTrainingEntry()
    }
  }

  /**
   * Live trainable rows of [phase] due before [dayEnd], optionally scoped to [repertoireId]. The
   * caller applies the tier's ordering, since the index orders by due date first.
   */
  private suspend fun com.juul.indexeddb.Transaction.dueGoodRows(
    phase: String,
    dayEnd: Double,
    repertoireId: String? = null,
  ): List<JsNodeEntity> {
    val range =
      bound(
        jsKeyArray(GOOD, phase.toJsString(), LOW_NUMBER, LOW_NUMBER, LOW_NUMBER),
        jsKeyArray(GOOD, phase.toJsString(), dayEnd.toJsKey(), LOW_NUMBER, LOW_NUMBER),
        upperOpen = true,
      )
    return objectStore(NODES_STORE)
      .index("good_phase_due_depth_created")
      .openCursor(range, Cursor.Direction.Next)
      .map { it.value as JsNodeEntity }
      .toList()
      .filter { !it.isDeleted && isTrainableFor(it.positionKey, repertoireId) }
  }

  /** True when [repertoireId] is null, or [positionKey] has a trainable row for it. */
  private suspend fun com.juul.indexeddb.Transaction.isTrainableFor(
    positionKey: Uint8Array,
    repertoireId: String?,
  ): Boolean {
    if (repertoireId == null) return true
    return objectStore(NODE_REPERTOIRE_TRAINABLE_STORE)
      .get(Key(positionKey, repertoireId.toJsString())) != null
  }

  override suspend fun getSchedulingCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
  ): SchedulingCounts {
    val database = db()
    val start = dayStart.epochSeconds.toDouble()
    val end = dayEndExclusive.epochSeconds.toDouble()
    return database.transaction(NODES_STORE, NODE_REPERTOIRE_TRAINABLE_STORE) {
      val store = objectStore(NODES_STORE)
      // "Never reviewed" is stored as the 0.0 sentinel; excluding it keeps parity with Room's NULL.
      val introduced =
        store
          .index("firstReview")
          .openCursor(
            bound(start.toJsKey(), end.toJsKey(), upperOpen = true),
            Cursor.Direction.Next,
          )
          .map { it.value as JsNodeEntity }
          .toList()
          .count { !it.isDeleted && it.firstReview > 0.0 }
      val trained =
        store
          .index("lastReview")
          .openCursor(
            bound(start.toJsKey(), end.toJsKey(), upperOpen = true),
            Cursor.Direction.Next,
          )
          .map { it.value as JsNodeEntity }
          .toList()
          .count { !it.isDeleted && it.lastReview > 0.0 }
      val dueReviews = dueGoodRows(phase = CardPhase.REVIEW.name, dayEnd = end).size
      val dueNew = dueGoodRows(phase = CardPhase.NEW.name, dayEnd = end).size
      val inSession = inSessionRows(repertoireId = null)
      SchedulingCounts(
        introducedToday = introduced,
        trainedToday = trained,
        dueReviews = dueReviews,
        dueNew = dueNew,
        inSession = inSession.size,
        carriedOverInSession = inSession.count { it.lastReview < start },
      )
    }
  }

  override suspend fun findEligibleAmong(
    keys: List<PositionKey>,
    dayEndExclusive: Instant,
    repertoireId: String?,
  ): TrainingEntry? {
    if (keys.isEmpty()) return null
    val database = db()
    val end = dayEndExclusive.epochSeconds.toDouble()
    return database.transaction(NODES_STORE, NODE_REPERTOIRE_TRAINABLE_STORE) {
      val store = objectStore(NODES_STORE)
      // One primary-key get per candidate, in order.
      for (key in keys) {
        val node = store.get(Key(key.toJsKey()))?.unsafeCast<JsNodeEntity>() ?: continue
        if (node.isDeleted || node.hasGoodOutgoing != 1) continue
        if (!isTrainableFor(node.positionKey, repertoireId)) continue
        val inSession =
          node.phase == CardPhase.LEARNING.name || node.phase == CardPhase.RELEARNING.name
        if (inSession || node.dueDate < end) return@transaction node.toTrainingEntry()
      }
      null
    }
  }

  override suspend fun getScopedCounts(
    dayStart: Instant,
    dayEndExclusive: Instant,
    repertoireId: String,
  ): ScopedSchedulingCounts {
    val database = db()
    val start = dayStart.epochSeconds.toDouble()
    val end = dayEndExclusive.epochSeconds.toDouble()
    return database.transaction(NODES_STORE, NODE_REPERTOIRE_TRAINABLE_STORE) {
      val dueReviews =
        dueGoodRows(phase = CardPhase.REVIEW.name, dayEnd = end, repertoireId = repertoireId).size
      val dueNew =
        dueGoodRows(phase = CardPhase.NEW.name, dayEnd = end, repertoireId = repertoireId).size
      val inSession = inSessionRows(repertoireId)
      ScopedSchedulingCounts(
        dueReviews = dueReviews,
        dueNew = dueNew,
        inSession = inSession.size,
        carriedOverInSession = inSession.count { it.lastReview < start },
      )
    }
  }

  /** Live trainable mid learning rows, optionally scoped to [repertoireId]. */
  private suspend fun com.juul.indexeddb.Transaction.inSessionRows(
    repertoireId: String?,
  ): List<JsNodeEntity> = IN_SESSION_PHASES.flatMap { phase ->
    objectStore(NODES_STORE)
      .index("good_phase_due")
      .openCursor(
        bound(
          jsKeyArray(GOOD, phase.toJsString(), LOW_NUMBER),
          jsKeyArray(GOOD, phase.toJsString(), HIGH_NUMBER),
        ),
        Cursor.Direction.Next,
      )
      .map { it.value as JsNodeEntity }
      .toList()
      .filter { !it.isDeleted && isTrainableFor(it.positionKey, repertoireId) }
  }

  override suspend fun pruneImpact(key: PositionKey, cap: Int): PruneImpact {
    if (cap <= 0) return PruneImpact.NONE
    if (!nodeExistsLive(key.toJsKey())) return PruneImpact.NONE
    val removed = cappedDescendants(key, cap) { liveSingleParentChildren(it) }
    return PruneImpact(positions = removed.size, reviewedPositions = countReviewed(removed))
  }

  /** Number of live nodes among [keys] that have been reviewed at least once. */
  private suspend fun countReviewed(keys: Collection<PositionKey>): Int {
    val database = db()
    return database.transaction(NODES_STORE) {
      val store = objectStore(NODES_STORE)
      keys.count { key ->
        val node = store.get(Key(key.toJsKey()))?.unsafeCast<JsNodeEntity>()
        // lastReview 0 encodes a never reviewed card.
        node != null && !node.isDeleted && node.lastReview != 0.0
      }
    }
  }

  /** True when [positionKey] has a non-deleted node row. */
  private suspend fun nodeExistsLive(positionKey: Uint8Array): Boolean {
    val database = db()
    return database.transaction(NODES_STORE) {
      val node = objectStore(NODES_STORE).get(Key(positionKey))?.unsafeCast<JsNodeEntity>()
      node != null && !node.isDeleted
    }
  }

  /** Live children of [origin] with at most one live incoming edge. */
  private suspend fun liveSingleParentChildren(origin: PositionKey): List<PositionKey> {
    val candidates = childMoveDestinations(origin.toJsKey())
    val result = mutableListOf<PositionKey>()
    for (child in candidates) {
      if (isLiveSingleParent(child)) result.add(child.toPositionKey())
    }
    return result
  }

  /** Destinations of every non-deleted move leaving [origin]. */
  private suspend fun childMoveDestinations(origin: Uint8Array): List<Uint8Array> {
    val database = db()
    return database.transaction(MOVES_STORE) {
      val moves: List<JsMoveEntity> =
        objectStore(MOVES_STORE).index("origin").getAll(Key(origin)).toList()
      moves.filterNot { it.isDeleted }.map { it.destination }
    }
  }

  /** True when [child] is a live node reached by at most one non-deleted incoming edge. */
  private suspend fun isLiveSingleParent(child: Uint8Array): Boolean {
    val database = db()
    return database.transaction(NODES_STORE, MOVES_STORE) {
      val node = objectStore(NODES_STORE).get(Key(child))?.unsafeCast<JsNodeEntity>()
      if (node == null || node.isDeleted) {
        false
      } else {
        val incoming: List<JsMoveEntity> =
          objectStore(MOVES_STORE).index("destination").getAll(Key(child)).toList()
        incoming.count { !it.isDeleted } <= 1
      }
    }
  }

  override suspend fun getLastUpdate(): Instant? {
    val database = db()
    return database.transaction(NODES_STORE, MOVES_STORE) {
      val lastNodeUpdate =
        objectStore(NODES_STORE)
          .index("updatedAt")
          .openCursor(autoContinue = true, direction = Cursor.Direction.Previous)
          .map { (it.value as JsNodeEntity).updatedAt }
          .firstOrNull()

      val lastMoveUpdate =
        objectStore(MOVES_STORE)
          .index("updatedAt")
          .openCursor(autoContinue = true, direction = Cursor.Direction.Previous)
          .map { (it.value as JsMoveEntity).updatedAt }
          .firstOrNull()

      val maxEpochSeconds =
        when {
          lastNodeUpdate != null && lastMoveUpdate != null ->
            lastNodeUpdate.coerceAtLeast(lastMoveUpdate)
          else -> lastNodeUpdate ?: lastMoveUpdate
        }

      maxEpochSeconds?.let { Instant.fromEpochSeconds(it.toLong()).truncateToSeconds() }
    }
  }

  override suspend fun markDirty(key: DirtyKey, deviceSeq: DeviceSeq) {
    val database = db()
    database.writeTransaction(key.pendingStore()) { markPending(key, deviceSeq) }
  }

  override suspend fun getOutbox(): List<OutboxEntry> {
    val database = db()
    return database.transaction(*PENDING_STORES) {
      val nodes = readAll(PENDING_NODES_STORE) { (it as JsPendingNode).toOutboxEntry() }
      val moves = readAll(PENDING_MOVES_STORE) { (it as JsPendingMove).toOutboxEntry() }
      val repertoires =
        readAll(PENDING_REPERTOIRES_STORE) { (it as JsPendingRepertoire).toOutboxEntry() }
      val tags = readAll(PENDING_TAGS_STORE) { (it as JsPendingTag).toOutboxEntry() }
      val settings = readAll(PENDING_SETTINGS_STORE) { (it as JsPendingSetting).toOutboxEntry() }
      (nodes + moves + repertoires + tags + settings).sortedBy { it.deviceSeq }
    }
  }

  /** Every record of [store], mapped through [toEntry]. */
  private suspend fun com.juul.indexeddb.Transaction.readAll(
    store: String,
    toEntry: (JsAny?) -> OutboxEntry,
  ): List<OutboxEntry> =
    objectStore(store)
      .openCursor(autoContinue = true, direction = Cursor.Direction.Next)
      .map { toEntry(it.value) }
      .toList()

  override suspend fun clearDirty(entries: Collection<OutboxEntry>) {
    val database = db()
    database.writeTransaction(*PENDING_STORES) {
      for (entry in entries) {
        val store = objectStore(entry.key.pendingStore())
        val key = entry.key.pendingKey()
        val existing = store.get(key)?.unsafeCast<JsPending>()
        // Only remove the mark when no fresher write has landed since it was read for push.
        if (existing != null && existing.deviceSeq.toLong() <= entry.deviceSeq.value)
          store.delete(key)
      }
    }
  }

  override suspend fun getRepertoire(id: String): DataRepertoire? {
    val database = db()
    return database.transaction(REPERTOIRES_STORE) {
      objectStore(REPERTOIRES_STORE)
        .get(Key(id.toJsString()))
        ?.unsafeCast<JsRepertoireEntity>()
        ?.takeIf { !it.isDeleted }
        ?.toDataRepertoire()
    }
  }

  override suspend fun getRepertoireIncludingDeleted(id: String): DataRepertoire? {
    val database = db()
    return database.transaction(REPERTOIRES_STORE) {
      objectStore(REPERTOIRES_STORE)
        .get(Key(id.toJsString()))
        ?.unsafeCast<JsRepertoireEntity>()
        ?.toDataRepertoire()
    }
  }

  override suspend fun getRepertoires(): List<DataRepertoire> {
    val database = db()
    return database.transaction(REPERTOIRES_STORE) {
      objectStore(REPERTOIRES_STORE)
        .openCursor(autoContinue = true, direction = Cursor.Direction.Next)
        .map { it.value as JsRepertoireEntity }
        .toList()
        .filter { !it.isDeleted }
        .map { it.toDataRepertoire() }
    }
  }

  override suspend fun insertRepertoire(repertoire: DataRepertoire) {
    val database = db()
    database.writeTransaction(REPERTOIRES_STORE, PENDING_REPERTOIRES_STORE) {
      objectStore(REPERTOIRES_STORE).put(repertoire.toJsRepertoireEntity())
      markPending(DirtyKey.RepertoireKey(repertoire.id), repertoire.deviceSeq)
    }
  }

  override suspend fun applyRemoteRepertoire(repertoire: DataRepertoire) {
    val database = db()
    database.writeTransaction(REPERTOIRES_STORE) {
      objectStore(REPERTOIRES_STORE).put(repertoire.toJsRepertoireEntity())
    }
  }

  override suspend fun getTags(
    origin: PositionKey,
    destination: PositionKey,
  ): List<DataEdgeRepertoireTag> {
    val database = db()
    return database.transaction(TAGS_STORE) {
      val rows: List<JsEdgeRepertoireTagEntity> =
        objectStore(TAGS_STORE)
          .index("origin_destination")
          .getAll(Key(origin.toJsKey(), destination.toJsKey()))
          .toList()
      rows.filter { !it.isDeleted }.map { it.toDataEdgeRepertoireTag() }
    }
  }

  override suspend fun getTagsTouching(position: PositionKey): List<DataEdgeRepertoireTag> {
    val database = db()
    return database.transaction(TAGS_STORE) {
      val store = objectStore(TAGS_STORE)
      val key = Key(position.toJsKey())
      val rows: List<JsEdgeRepertoireTagEntity> =
        store.index("origin").getAll(key).toList<JsEdgeRepertoireTagEntity>() +
          store.index("destination").getAll(key).toList<JsEdgeRepertoireTagEntity>()
      rows.filter { !it.isDeleted }.map { it.toDataEdgeRepertoireTag() }.distinct()
    }
  }

  override suspend fun getTagIncludingDeleted(
    origin: PositionKey,
    destination: PositionKey,
    repertoireId: String,
  ): DataEdgeRepertoireTag? {
    val database = db()
    return database.transaction(TAGS_STORE) {
      objectStore(TAGS_STORE)
        .get(
          Key(
            origin.toJsKey(),
            destination.toJsKey(),
            repertoireId.toJsString(),
          ),
        )
        ?.unsafeCast<JsEdgeRepertoireTagEntity>()
        ?.toDataEdgeRepertoireTag()
    }
  }

  override suspend fun insertTag(tag: DataEdgeRepertoireTag) {
    val database = db()
    database.writeTransaction(TAGS_STORE, PENDING_TAGS_STORE) {
      objectStore(TAGS_STORE).put(tag.toJsEdgeRepertoireTagEntity())
      markPending(
        DirtyKey.TagKey(tag.origin, tag.destination, tag.repertoireId),
        tag.deviceSeq,
      )
    }
  }

  override suspend fun applyRemoteTag(tag: DataEdgeRepertoireTag) {
    val database = db()
    database.writeTransaction(TAGS_STORE) {
      objectStore(TAGS_STORE).put(tag.toJsEdgeRepertoireTagEntity())
    }
  }

  override suspend fun getHold(origin: PositionKey, destination: PositionKey): DataManualHold? =
    getHoldIncludingDeleted(origin, destination)?.takeIf { !it.isDeleted }

  override suspend fun getHoldIncludingDeleted(
    origin: PositionKey,
    destination: PositionKey,
  ): DataManualHold? {
    val database = db()
    return database.transaction(MANUAL_HOLDS_STORE) {
      objectStore(MANUAL_HOLDS_STORE)
        .get(Key(origin.toJsKey(), destination.toJsKey()))
        ?.unsafeCast<JsManualHoldEntity>()
        ?.toDataManualHold()
    }
  }

  override suspend fun getHoldsTouching(position: PositionKey): List<DataManualHold> {
    val database = db()
    return database.transaction(MANUAL_HOLDS_STORE) {
      val store = objectStore(MANUAL_HOLDS_STORE)
      val key = Key(position.toJsKey())
      val rows: List<JsManualHoldEntity> =
        store.index("origin").getAll(key).toList<JsManualHoldEntity>() +
          store.index("destination").getAll(key).toList<JsManualHoldEntity>()
      rows.filter { !it.isDeleted }.map { it.toDataManualHold() }.distinct()
    }
  }

  override suspend fun insertHold(hold: DataManualHold) {
    val database = db()
    database.writeTransaction(MANUAL_HOLDS_STORE, PENDING_MOVES_STORE) {
      objectStore(MANUAL_HOLDS_STORE).put(hold.toJsManualHoldEntity())
      markPending(DirtyKey.EdgeKey(hold.origin, hold.destination), hold.deviceSeq)
    }
  }

  override suspend fun applyRemoteHold(hold: DataManualHold) {
    val database = db()
    database.writeTransaction(MANUAL_HOLDS_STORE) {
      objectStore(MANUAL_HOLDS_STORE).put(hold.toJsManualHoldEntity())
    }
  }

  override suspend fun edgesTaggedWith(repertoireId: String): List<TaggedEdge> {
    val database = db()
    return database.transaction(TAGS_STORE, MOVES_STORE) {
      val tags: List<JsEdgeRepertoireTagEntity> =
        objectStore(TAGS_STORE)
          .index("repertoireId")
          .getAll(Key(repertoireId.toJsString()))
          .toList()
      val movesStore = objectStore(MOVES_STORE)
      tags
        .filter { !it.isDeleted }
        .mapNotNull { tag ->
          val move = movesStore.get(Key(tag.origin, tag.destination))?.unsafeCast<JsMoveEntity>()
          if (move == null || move.isDeleted) null
          else TaggedEdge(tag.origin.toPositionKey(), tag.destination.toPositionKey(), move.move)
        }
    }
  }

  override suspend fun replaceTrainableRepertoires(
    positionKey: PositionKey,
    repertoireIds: Set<String>,
    lastReview: Instant?,
  ) {
    val database = db()
    database.writeTransaction(NODE_REPERTOIRE_TRAINABLE_STORE) {
      val store = objectStore(NODE_REPERTOIRE_TRAINABLE_STORE)
      val existing: List<JsNodeRepertoireTrainableEntity> =
        store.index("positionKey").getAll(Key(positionKey.toJsKey())).toList()
      for (row in existing) {
        store.delete(Key(row.positionKey, row.repertoireId.toJsString()))
      }
      for (id in repertoireIds) {
        val row =
          emptyObject<JsNodeRepertoireTrainableEntity>().apply {
            this.positionKey = positionKey.toJsKey()
            this.repertoireId = id
            this.lastReview = lastReview?.epochSeconds?.toDouble() ?: 0.0
          }
        store.put(row)
      }
    }
  }

  override suspend fun getRepertoireMasterySnapshots(
    repertoireIds: List<String>,
  ): Map<String, RepertoireMasterySnapshot> {
    val database = db()
    return database.transaction(NODE_REPERTOIRE_TRAINABLE_STORE, NODES_STORE) {
      val trainableIndex =
        objectStore(NODE_REPERTOIRE_TRAINABLE_STORE).index("repertoireId_lastReview")
      val nodesStore = objectStore(NODES_STORE)
      repertoireIds.associateWith { id ->
        val range =
          bound(jsKeyArray(id.toJsString(), LOW_NUMBER), jsKeyArray(id.toJsString(), HIGH_NUMBER))
        val rows: List<JsNodeRepertoireTrainableEntity> =
          trainableIndex
            .openCursor(range, Cursor.Direction.Next)
            .map { it.value as JsNodeRepertoireTrainableEntity }
            .toList()
        // Tombstoned positions can leave stale trainable rows, so liveness is re-checked here.
        val live = rows.mapNotNull { row ->
          val node = nodesStore.get(Key(row.positionKey))?.unsafeCast<JsNodeEntity>()
          if (node != null && !node.isDeleted) row to node else null
        }
        val solid = live.count { (_, node) -> node.phase == CardPhase.REVIEW.name }
        val lastReview = live.map { (row, _) -> row.lastReview }.maxOrNull()?.takeIf { it > 0.0 }
        RepertoireMasterySnapshot(
          solidCount = solid,
          totalCount = live.size,
          lastReview = lastReview?.let { Instant.fromEpochSeconds(it.toLong()) },
        )
      }
    }
  }
}

actual fun getPlatformSpecificLocalDatabase(): DatabaseQueryManager {
  return JsLocalDatabaseQueryManager
}
