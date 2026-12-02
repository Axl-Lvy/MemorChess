package proj.memorchess.axl.core.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Unique key for a chess position, valid by construction. Two keys are equal exactly when their
 * positions have the same board, side to move, castling rights and capturable en passant square.
 * Text comes in through [parseOrNull], bytes through [fromBytesOrNull].
 */
@Serializable(with = PositionKeySerializer::class)
class PositionKey
internal constructor(
  internal val occupancy: Long,
  internal val pieces0: Long,
  internal val pieces1: Long,
) {

  /**
   * The key of [value], which must be a cropped FEN as [toFen] writes it.
   *
   * @throws IllegalArgumentException when [value] is not such a FEN.
   */
  @UncheckedPositionKey
  constructor(
    value: String
  ) : this(
    requireNotNull(parseOrNull(value)?.takeIf { it.toFen() == value }) {
      "'$value' is not a cropped FEN"
    }
  )

  private constructor(
    key: PositionKey
  ) : this(key.occupancy, key.pieces0, key.pieces1)

  /** The cropped FEN, as [toFen] writes it. */
  val value: String
    get() = toFen()

  /** Always `true`: every key is canonical. */
  fun isCanonical(): Boolean = true

  /**
   * The cropped FEN. Not a full FEN: it has no move counters, keeps only the castling rights whose
   * rook is on its corner, and keeps the en passant square only when a pawn can capture there.
   */
  fun toFen(): String = PackedPosition.toFen(this)

  /** The packed bytes: an 8 byte occupancy bitboard, then one nibble per piece. */
  fun toBytes(): ByteArray = PackedPosition.toBytes(this)

  override fun toString(): String = toFen()

  override fun equals(other: Any?): Boolean =
    other is PositionKey &&
      other.occupancy == occupancy &&
      other.pieces0 == pieces0 &&
      other.pieces1 == pieces1

  override fun hashCode(): Int =
    31 * (31 * occupancy.hashCode() + pieces0.hashCode()) + pieces1.hashCode()

  companion object {

    /** The key of [fen], full or cropped, or `null` when [fen] is not a valid position. */
    fun parseOrNull(fen: String): PositionKey? = PackedPosition.parseFen(fen)

    /** The key [bytes] hold, as [toBytes] writes them, or `null` when they are not a valid key. */
    fun fromBytesOrNull(bytes: ByteArray): PositionKey? = PackedPosition.fromBytes(bytes)

    /** Ascending order of [toBytes], compared unsigned. */
    val ORDER: Comparator<PositionKey> = Comparator { a, b ->
      val occupancy = a.occupancy.toULong().compareTo(b.occupancy.toULong())
      if (occupancy != 0) return@Comparator occupancy
      val pieces0 = a.pieces0.toULong().compareTo(b.pieces0.toULong())
      if (pieces0 != 0) pieces0 else a.pieces1.toULong().compareTo(b.pieces1.toULong())
    }

    /** Position key for the standard starting position. */
    val START_POSITION: PositionKey =
      checkNotNull(parseOrNull("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq"))
  }
}

/** Thrown when decoding text that is not the canonical FEN of a position key. */
class InvalidPositionKeyException(text: String) :
  SerializationException("'$text' is not a valid position key")

/** Encodes a [PositionKey] as its cropped FEN, and decodes only that exact form. */
internal object PositionKeySerializer : KSerializer<PositionKey> {

  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("proj.memorchess.axl.core.data.PositionKey", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: PositionKey) {
    encoder.encodeString(value.toFen())
  }

  override fun deserialize(decoder: Decoder): PositionKey {
    val text = decoder.decodeString()
    return PositionKey.parseOrNull(text)?.takeIf { it.toFen() == text }
      ?: throw InvalidPositionKeyException(text)
  }
}

/**
 * Marks the raw [PositionKey] constructor, which throws on a string that is not a cropped FEN. Opt
 * in only for a key the app built or stored itself.
 */
@RequiresOptIn(
  message = "The string is not checked. Use PositionKey.parseOrNull for untrusted input.",
  level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CONSTRUCTOR)
annotation class UncheckedPositionKey
