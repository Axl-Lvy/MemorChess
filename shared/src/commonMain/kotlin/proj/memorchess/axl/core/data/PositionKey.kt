package proj.memorchess.axl.core.data

import kotlin.io.encoding.Base64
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
   * The cropped FEN. Not a full FEN: it has no move counters, keeps only the castling rights whose
   * rook is on its corner, and keeps the en passant square only when a pawn can capture there.
   */
  fun toFen(): String = PackedPosition.toFen(this)

  /** The packed bytes: an 8 byte occupancy bitboard, then one nibble per piece. */
  fun toBytes(): ByteArray = PackedPosition.toBytes(this)

  /** The [toBytes] bytes in base64url, without padding. */
  fun toBase64(): String = BASE64.encode(toBytes())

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

    /** The key [text] holds, as [toBase64] writes it, or `null` when it is not a valid key. */
    fun fromBase64OrNull(text: String): PositionKey? {
      val bytes =
        try {
          BASE64.decode(text)
        } catch (e: IllegalArgumentException) {
          return null
        }
      return fromBytesOrNull(bytes)
    }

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

/** Thrown when decoding text that is not the base64url bytes of a position key. */
class InvalidPositionKeyException(text: String) :
  SerializationException("'$text' is not a valid position key")

/** Encodes a [PositionKey] as [PositionKey.toBase64]. */
internal object PositionKeySerializer : KSerializer<PositionKey> {

  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("proj.memorchess.axl.core.data.PositionKey", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: PositionKey) {
    encoder.encodeString(value.toBase64())
  }

  override fun deserialize(decoder: Decoder): PositionKey {
    val text = decoder.decodeString()
    return PositionKey.fromBase64OrNull(text) ?: throw InvalidPositionKeyException(text)
  }
}

private val BASE64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
