package proj.memorchess.axl.core.sync

import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor

/**
 * One synchronized row in its wire shape. Only facts travel: derived fields such as a node's depth
 * are recomputed after a pull, because merging them independently yields an inconsistent store.
 */
sealed interface SyncRow {

  /** When the owning device last wrote this row. Decides conflicts; see [resolve]. */
  val updatedAt: Instant

  /** Opaque id of the device that wrote this version. Breaks [updatedAt] ties. */
  val originDevice: DeviceId

  /**
   * Per device write counter. For versions written by the same device [resolve] compares this
   * instead of [updatedAt], since a counter never moves backwards. Only comparable between rows
   * with the same [originDevice].
   */
  val deviceSeq: DeviceSeq

  /** Whether this row is a tombstone. A deletion is an ordinary write, never a special case. */
  val isDeleted: Boolean
}

/**
 * A position and its scheduling state.
 *
 * @property positionKey Decoded unchecked: the server refuses the row unless it
 *   [PositionKey.isCanonical].
 * @property lastReview Moment of the most recent review, or `null` for a new card.
 * @property firstReview Moment of the first review, or `null` for a card never reviewed.
 * @property stability FSRS stability in days.
 */
@Serializable
data class NodeSyncRow(
  val positionKey: PositionKey,
  val dueDate: Instant,
  val lastReview: Instant?,
  val firstReview: Instant?,
  val stability: Double,
  val difficulty: Double,
  val reps: Int,
  val lapses: Int,
  val phase: String,
  val step: Int,
  override val isDeleted: Boolean,
  override val updatedAt: Instant,
  override val originDevice: DeviceId,
  override val deviceSeq: DeviceSeq,
) : SyncRow

/**
 * The user's manual hold on a move between two positions. A tombstone means the user no longer
 * holds it, though installed repertoires may still hold it through their tags.
 */
@Serializable
data class EdgeSyncRow(
  val origin: PositionKey,
  val destination: PositionKey,
  val move: String,
  val isGood: Boolean,
  override val isDeleted: Boolean,
  override val updatedAt: Instant,
  override val originDevice: DeviceId,
  override val deviceSeq: DeviceSeq,
) : SyncRow

/** One persisted setting: a [key] and its serialized value. */
@Serializable
data class SettingSyncRow(
  val key: String,
  val value: String,
  override val isDeleted: Boolean,
  override val updatedAt: Instant,
  override val originDevice: DeviceId,
  override val deviceSeq: DeviceSeq,
) : SyncRow

/**
 * A repertoire's identity: display name and perspective.
 *
 * @property id Slug: a catalog descriptor id, or a slugified user chosen name.
 * @property color Perspective, or `null` when the repertoire mixes both sides. An unknown name from
 *   a newer build decodes as `null`.
 * @property installedVersion Catalog version installed under this id, or `null` for a repertoire
 *   the user created.
 */
@Serializable
data class RepertoireSyncRow(
  val id: String,
  val name: String,
  @Serializable(with = RepertoireColorNameSerializer::class) val color: RepertoireColor?,
  val installedVersion: Int? = null,
  override val isDeleted: Boolean,
  override val updatedAt: Instant,
  override val originDevice: DeviceId,
  override val deviceSeq: DeviceSeq,
) : SyncRow

/**
 * One edge tagged as belonging to a repertoire. Many-to-many: an edge carries one row per
 * repertoire it belongs to.
 *
 * @property move The tagged move, so a device that has never seen it can create it.
 * @property isGood The marking written by an install, or `null` for a tag that only records
 *   membership.
 */
@Serializable
data class EdgeRepertoireTagSyncRow(
  val origin: PositionKey,
  val destination: PositionKey,
  val repertoireId: String,
  val move: String,
  val isGood: Boolean? = null,
  override val isDeleted: Boolean,
  override val updatedAt: Instant,
  override val originDevice: DeviceId,
  override val deviceSeq: DeviceSeq,
) : SyncRow

/**
 * The first position key of this row that fails [isCanonical], or `null` when every key passes. The
 * default check loads each key's position: not cheap.
 */
fun SyncRow.nonCanonicalKey(
  isCanonical: (PositionKey) -> Boolean = PositionKey::isCanonical,
): PositionKey? {
  val keys =
    when (this) {
      is NodeSyncRow -> listOf(positionKey)
      is EdgeSyncRow -> listOf(origin, destination)
      is EdgeRepertoireTagSyncRow -> listOf(origin, destination)
      is SettingSyncRow,
      is RepertoireSyncRow -> emptyList()
    }
  return keys.firstOrNull { !isCanonical(it) }
}

/** Encodes a [RepertoireColor] as its enum name, decoding an unknown name as `null`. */
internal object RepertoireColorNameSerializer : KSerializer<RepertoireColor?> {

  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("proj.memorchess.axl.RepertoireColorName", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: RepertoireColor?) {
    if (value == null) encoder.encodeNull() else encoder.encodeString(value.name)
  }

  override fun deserialize(decoder: Decoder): RepertoireColor? =
    if (decoder.decodeNotNullMark()) RepertoireColor.fromNameOrNull(decoder.decodeString())
    else decoder.decodeNull()
}
