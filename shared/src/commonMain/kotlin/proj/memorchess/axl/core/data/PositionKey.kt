package proj.memorchess.axl.core.data

import co.touchlab.kermit.Logger
import kotlin.jvm.JvmInline
import proj.memorchess.axl.core.engine.GameEngine

private val LOGGER = Logger.withTag("PositionKey")

/**
 * Unique key for a chess position, its cropped FEN. A [GameEngine] can be created from it.
 *
 * @property value The cropped FEN. Not a full FEN: it has no move counters, and sometimes no en
 *   passant square.
 */
@JvmInline
value class PositionKey(val value: String) {

  companion object {

    /** Position key for the standard starting position. */
    val START_POSITION = PositionKey("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq")

    /** Creates a [PositionKey] from [fen], or returns `null` if the FEN is invalid. */
    fun validateAndCreateOrNull(fen: String): PositionKey? {
      val positionKey = PositionKey(fen)
      try {
        GameEngine(positionKey)
        return positionKey
      } catch (e: Exception) {
        LOGGER.e(e) { "Invalid FEN: $fen." }
        return null
      }
    }
  }
}
