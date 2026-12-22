package proj.memorchess.axl.server.dataapi

import kotlin.time.Instant
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TagMarking
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.EdgeRepertoireTagSyncRow
import proj.memorchess.axl.core.sync.EdgeSyncRow
import proj.memorchess.axl.core.sync.NodeSyncRow
import proj.memorchess.axl.core.sync.RepertoireSyncRow
import proj.memorchess.axl.server.sync.UserRows
import proj.memorchess.axl.testpositions.TestPositions.after

internal val SAMPLE_NOW = Instant.fromEpochSeconds(1_700_000_000)

internal val PHONE = DeviceId("11111111-1111-4111-8111-111111111111")

internal fun rows(
  nodes: List<NodeSyncRow> = emptyList(),
  edges: List<EdgeSyncRow> = emptyList(),
  repertoires: List<RepertoireSyncRow> = emptyList(),
  tags: List<EdgeRepertoireTagSyncRow> = emptyList(),
) = UserRows(nodes, edges, emptyList(), repertoires, tags)

/** A card of [PHONE]. It was never reviewed unless [lastReview] is given. */
internal fun node(
  position: PositionKey,
  lastReview: Instant? = null,
  dueDate: Instant = SAMPLE_NOW,
  phase: String = if (lastReview == null) "NEW" else "REVIEW",
  lapses: Int = 0,
  difficulty: Double = 0.0,
  isDeleted: Boolean = false,
  updatedAt: Instant = SAMPLE_NOW,
) =
  NodeSyncRow(
    positionKey = position,
    dueDate = dueDate,
    lastReview = lastReview,
    firstReview = lastReview,
    stability = 1.0,
    difficulty = difficulty,
    reps = if (lastReview == null) 0 else 5,
    lapses = lapses,
    phase = phase,
    step = 0,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = PHONE,
    deviceSeq = DeviceSeq(1),
  )

/** The manual hold of [PHONE] on the last move of [line]. */
internal fun hold(
  vararg line: String,
  marking: MoveMarking = MoveMarking.TO_REMEMBER,
  isDeleted: Boolean = false,
  updatedAt: Instant = SAMPLE_NOW,
) =
  EdgeSyncRow(
    origin = after(*line.copyOf(line.size - 1).requireNoNulls()),
    destination = after(*line),
    move = line.last(),
    marking = marking,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = PHONE,
    deviceSeq = DeviceSeq(1),
  )

/** The tag of the last move of [line] in [repertoireId]. */
internal fun tag(
  repertoireId: String,
  vararg line: String,
  marking: TagMarking = TagMarking.MembershipOnly,
  isDeleted: Boolean = false,
  updatedAt: Instant = SAMPLE_NOW,
) =
  EdgeRepertoireTagSyncRow(
    origin = after(*line.copyOf(line.size - 1).requireNoNulls()),
    destination = after(*line),
    repertoireId = repertoireId,
    move = line.last(),
    marking = marking,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = PHONE,
    deviceSeq = DeviceSeq(1),
  )

internal fun repertoire(
  id: String,
  color: RepertoireColor? = RepertoireColor.WHITE,
  installedVersion: Int? = null,
  isDeleted: Boolean = false,
  updatedAt: Instant = SAMPLE_NOW,
) =
  RepertoireSyncRow(
    id = id,
    name = "Name of $id",
    color = color,
    installedVersion = installedVersion,
    isDeleted = isDeleted,
    updatedAt = updatedAt,
    originDevice = PHONE,
    deviceSeq = DeviceSeq(1),
  )
