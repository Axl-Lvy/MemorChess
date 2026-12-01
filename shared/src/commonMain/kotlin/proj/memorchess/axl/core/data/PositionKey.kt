package proj.memorchess.axl.core.data

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable
import proj.memorchess.axl.core.engine.GameEngine

/**
 * Unique key for a chess position, its cropped FEN, encoded as its bare string. Untrusted input
 * goes through [parseOrNull] or [isCanonical].
 *
 * @property value The cropped FEN. Not a full FEN: it has no move counters, and keeps the en
 *   passant square only when a pawn can capture there.
 */
@JvmInline
@Serializable
value class PositionKey @UncheckedPositionKey constructor(val value: String) {

  /** Whether this key is a valid position in its cropped form. Loads the position: not cheap. */
  fun isCanonical(): Boolean = parseOrNull(value) == this

  companion object {

    /** Position key for the standard starting position. */
    @OptIn(UncheckedPositionKey::class)
    val START_POSITION = PositionKey("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq")

    /** The cropped key of the position [fen] describes, or `null` when [fen] is not valid. */
    fun parseOrNull(fen: String): PositionKey? =
      try {
        @OptIn(UncheckedPositionKey::class) GameEngine(PositionKey(fen)).toPositionKey()
      } catch (e: RuntimeException) {
        null
      }
  }
}

/**
 * Marks the raw [PositionKey] constructor, which accepts any string. Opt in only for a key the app
 * built or stored itself.
 */
@RequiresOptIn(
  message = "The string is not checked. Use PositionKey.parseOrNull for untrusted input.",
  level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CONSTRUCTOR)
annotation class UncheckedPositionKey
