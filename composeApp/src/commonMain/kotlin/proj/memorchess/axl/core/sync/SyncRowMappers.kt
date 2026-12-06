package proj.memorchess.axl.core.sync

import kotlin.time.Instant
import proj.memorchess.axl.core.data.DataEdgeRepertoireTag
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState

/** The wire shape of a [DataNode]. Local-only fields such as `depth` never travel. */
fun DataNode.toNodeSyncRow(): NodeSyncRow =
  NodeSyncRow(
    positionKey = positionKey,
    dueDate = cardState.dueDate,
    lastReview = cardState.lastReview,
    firstReview = cardState.firstReview,
    stability = cardState.stability,
    difficulty = cardState.difficulty,
    reps = cardState.reps,
    lapses = cardState.lapses,
    phase = cardState.phase.name,
    step = cardState.step,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )

/**
 * Rebuilds a [DataNode] from a pulled [NodeSyncRow], taking the local-only fields from the caller.
 * An unknown phase falls back to [CardPhase.NEW] instead of throwing.
 */
fun NodeSyncRow.toDataNode(
  existingMoves: PreviousAndNextMoves,
  existingDepth: Int,
  existingHasMoveToRemember: Boolean,
  existingCreatedAt: Instant,
): DataNode =
  DataNode(
    positionKey = positionKey,
    previousAndNextMoves = existingMoves,
    cardState =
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
    depth = existingDepth,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    hasMoveToRemember = existingHasMoveToRemember,
    createdAt = existingCreatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )

/** The wire shape of a [DataManualHold]. A tombstone sends [MoveMarking.TO_COUNTER]. */
fun DataManualHold.toEdgeSyncRow(): EdgeSyncRow =
  EdgeSyncRow(
    origin = origin,
    destination = destination,
    move = move,
    marking = if (isDeleted) MoveMarking.TO_COUNTER else marking,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )

/** Rebuilds a [DataManualHold] from a pulled [EdgeSyncRow]. */
fun EdgeSyncRow.toDataManualHold(): DataManualHold =
  DataManualHold(
    origin = origin,
    destination = destination,
    move = move,
    marking = marking,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )

/** The wire shape of a [DataRepertoire]. */
fun DataRepertoire.toRepertoireSyncRow(): RepertoireSyncRow =
  RepertoireSyncRow(
    id = id,
    name = name,
    color = color,
    installedVersion = installedVersion,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )

/** Rebuilds a [DataRepertoire] from a pulled [RepertoireSyncRow]. */
fun RepertoireSyncRow.toDataRepertoire(): DataRepertoire =
  DataRepertoire(
    id = id,
    name = name,
    color = color,
    installedVersion = installedVersion,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )

/** The wire shape of a [DataEdgeRepertoireTag]. */
fun DataEdgeRepertoireTag.toEdgeRepertoireTagSyncRow(): EdgeRepertoireTagSyncRow =
  EdgeRepertoireTagSyncRow(
    origin = origin,
    destination = destination,
    repertoireId = repertoireId,
    move = move,
    marking = marking,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )

/** Rebuilds a [DataEdgeRepertoireTag] from a pulled [EdgeRepertoireTagSyncRow]. */
fun EdgeRepertoireTagSyncRow.toDataEdgeRepertoireTag(): DataEdgeRepertoireTag =
  DataEdgeRepertoireTag(
    origin = origin,
    destination = destination,
    repertoireId = repertoireId,
    move = move,
    marking = marking,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = originDevice,
    deviceSeq = deviceSeq,
  )
