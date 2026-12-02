package proj.memorchess.axl.core.data

import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.engine.GameEngine

class TestPositionKey {

  @Test
  fun canonicalKeyParsesToItself() {
    PositionKey.parseOrNull(START) shouldBe PositionKey.START_POSITION
  }

  @Test
  fun fullFenIsCroppedToTheKey() {
    PositionKey.parseOrNull("$START - 0 1") shouldBe PositionKey.START_POSITION
  }

  @Test
  fun uncapturableEnPassantSquareIsDropped() {
    val afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq"

    PositionKey.parseOrNull("$afterE4 e3 0 1")?.value shouldBe afterE4
  }

  @Test
  fun capturableEnPassantSquareIsKept() {
    val key = "4k3/8/8/3pP3/8/8/8/4K3 w - d6"

    PositionKey.parseOrNull("$key 0 2")?.value shouldBe key
  }

  @Test
  fun garbageIsRejected() {
    PositionKey.parseOrNull("not a valid fen").shouldBeNull()
  }

  @Test
  fun malformedFensAreRejectedWithoutThrowing() {
    val malformed =
      listOf(
        "rnbqkbnr/pppppppp/9/8/8/8/PPPPPPPP/RNBQKBNR w KQkq",
        "rnbqkbnr/pppppppp/8/8/8/PPPPPPPP/RNBQKBNR w KQkq",
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR x KQkq",
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq z9",
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w XYZ",
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR",
        "8/8/8/8/8/8/8/8 w -",
        "rnbqkbnr/ppppXppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq",
        "/////// w -",
      )

    for (fen in malformed) {
      PositionKey.parseOrNull(fen).shouldBeNull()
    }
  }

  @Test
  fun emptyStringIsRejected() {
    PositionKey.parseOrNull("").shouldBeNull()
  }

  @Test
  @OptIn(UncheckedPositionKey::class)
  fun fullFenIsNotCanonical() {
    PositionKey("$START - 0 1").isCanonical().shouldBeFalse()
  }

  @Test
  @OptIn(UncheckedPositionKey::class)
  fun invalidFenIsNotCanonical() {
    PositionKey("k1").isCanonical().shouldBeFalse()
  }

  @Test
  fun everyKeyAnEngineBuildsIsCanonical() {
    val lines =
      listOf(
        listOf("e4", "c5", "e5", "d5", "exd6"),
        listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Nf6", "O-O", "Nxe4", "Re1"),
        listOf("e4", "e5", "Ke2", "Ke7"),
        listOf("h4", "g5", "hxg5", "h6", "gxh6", "Nf6", "h7", "Rg8", "hxg8=Q", "Nxg8"),
      )

    for (line in lines) {
      val engine = GameEngine()
      for (san in line) {
        engine.playSanMove(san)

        engine.toPositionKey().isCanonical().shouldBeTrue()
      }
    }
  }

  private companion object {
    const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq"
  }
}
