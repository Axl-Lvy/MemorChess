package proj.memorchess.axl.core.data

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.testpositions.TestPositions

@OptIn(ExperimentalStdlibApi::class)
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

    PositionKey.parseOrNull("$afterE4 e3 0 1")?.toFen() shouldBe afterE4
  }

  @Test
  fun capturableEnPassantSquareIsKept() {
    val key = "4k3/8/8/3pP3/8/8/8/4K3 w - d6"

    PositionKey.parseOrNull("$key 0 2")?.toFen() shouldBe key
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
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - x 1",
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
  fun everyKeyAnEngineBuildsParsesBackToItself() {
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

        val key = engine.toPositionKey()
        PositionKey.parseOrNull(key.toFen()) shouldBe key
      }
    }
  }

  @Test
  fun startPositionHasTwentyFourBytes() {
    PositionKey.START_POSITION.toBytes().size shouldBe 24
  }

  @Test
  fun bytesMatchTheStoredLayout() {
    PositionKey.START_POSITION.toBytes().toHexString() shouldBe START_HEX
  }

  @Test
  fun enPassantBytesMatchTheStoredLayout() {
    TestPositions.EN_PASSANT.toBytes().toHexString() shouldBe EN_PASSANT_HEX
  }

  @Test
  fun castlingRightWithoutItsRookIsDropped() {
    PositionKey.parseOrNull("rnbqkbn1/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq")!!.toFen() shouldBe
      "rnbqkbn1/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQq"
  }

  @Test
  fun enPassantWithoutThePushedPawnIsDropped() {
    PositionKey.parseOrNull("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq e3")!!
      .toFen() shouldBe "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq"
  }

  @Test
  fun enPassantOnTheWrongRankIsDropped() {
    PositionKey.parseOrNull("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq e3")!!
      .toFen() shouldBe "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq"
  }

  @Test
  fun enPassantOverAnOccupiedTargetIsDropped() {
    PositionKey.parseOrNull("4k3/8/3n4/3pP3/8/8/8/4K3 w - d6")!!.toFen() shouldBe
      "4k3/8/3n4/3pP3/8/8/8/4K3 w -"
  }

  @Test
  fun enPassantFromAnOccupiedStartSquareIsDropped() {
    PositionKey.parseOrNull("4k3/3p4/8/3pP3/8/8/8/4K3 w - d6")!!.toFen() shouldBe
      "4k3/3p4/8/3pP3/8/8/8/4K3 w -"
  }

  @Test
  fun enPassantBytesOverAnOccupiedTargetAreRejected() {
    val open = markBlackPawnOnD5(PositionKey.parseOrNull("4k3/8/8/3pP3/8/8/8/4K3 w -")!!)
    val blocked = markBlackPawnOnD5(PositionKey.parseOrNull("4k3/8/3n4/3pP3/8/8/8/4K3 w -")!!)

    PositionKey.fromBytesOrNull(open) shouldBe
      PositionKey.parseOrNull("4k3/8/8/3pP3/8/8/8/4K3 w - d6")
    PositionKey.fromBytesOrNull(blocked).shouldBeNull()
  }

  /** The bytes of [key] with its d5 pawn, the second piece in square order, marked en passant. */
  private fun markBlackPawnOnD5(key: PositionKey): ByteArray {
    val bytes = key.toBytes()
    val firstTwoPieces = bytes[8].toInt() and 0xFF
    bytes[8] =
      when (firstTwoPieces) {
        0x1A -> 0xCA
        0xA1 -> 0xAC
        else -> error("unexpected piece byte $firstTwoPieces")
      }.toByte()
    return bytes
  }

  @Test
  fun aBoardWithoutABlackKingIsRejected() {
    PositionKey.parseOrNull("8/8/8/8/8/8/8/K7 w -").shouldBeNull()
  }

  @Test
  fun aBoardWithTwoWhiteKingsIsRejected() {
    PositionKey.parseOrNull("k7/8/8/8/8/8/8/KK6 w -").shouldBeNull()
  }

  @Test
  fun aPawnOnTheFirstOrLastRankIsRejected() {
    PositionKey.parseOrNull("P3k3/8/8/8/8/8/8/4K3 w -").shouldBeNull()
    PositionKey.parseOrNull("4k3/8/8/8/8/8/8/p3K3 w -").shouldBeNull()
  }

  @Test
  fun bytesWithAPawnOnTheFirstRankAreRejected() {
    val whitePawnOnA1 = PositionKey.START_POSITION.toBytes().withNibble(0, 0)

    PositionKey.fromBytesOrNull(whitePawnOnA1).shouldBeNull()
  }

  @Test
  fun aBoardWithThirtyThreePiecesIsRejected() {
    PositionKey.parseOrNull("rnbqkbnr/pppppppp/8/8/8/7P/PPPPPPPP/RNBQKBNR w KQkq").shouldBeNull()
  }

  @Test
  fun everyPositionRoundTripsThroughFenAndBytes() {
    for (key in TestPositions.distinct(2_500)) {
      PositionKey.parseOrNull(key.toFen()) shouldBe key
      PositionKey.fromBytesOrNull(key.toBytes()) shouldBe key
    }
  }

  @Test
  fun orderMatchesTheUnsignedByteOrder() {
    val pool = TestPositions.distinct(500)

    pool.sortedWith(PositionKey.ORDER) shouldBe pool.sortedWith(UNSIGNED_BYTES)
  }

  @Test
  fun corruptBytesAreRejected() {
    val bytes = PositionKey.START_POSITION.toBytes()

    PositionKey.fromBytesOrNull(bytes.copyOf(23)).shouldBeNull()
    PositionKey.fromBytesOrNull(ByteArray(24)).shouldBeNull()
    PositionKey.fromBytesOrNull(bytes.withNibble(3, 10)).shouldBeNull()
    PositionKey.fromBytesOrNull(bytes.withNibble(8, 13)).shouldBeNull()
    PositionKey.fromBytesOrNull(bytes.withNibble(9, 12)).shouldBeNull()
  }

  @Test
  fun aNonZeroPaddingNibbleIsRejected() {
    val bytes = PositionKey.parseOrNull("4k3/8/8/8/8/8/4P3/4K3 w -")!!.toBytes()

    PositionKey.fromBytesOrNull(bytes.withNibble(3, 1)).shouldBeNull()
  }

  @Test
  fun everyAcceptedNibbleMutationIsTheParsedKeyOfItsFen() {
    val keys =
      TestPositions.distinct(40) +
        listOf(
          TestPositions.EN_PASSANT,
          TestPositions.CASTLED,
          TestPositions.KING_MOVED,
          TestPositions.PROMOTED,
        )

    for (key in keys) {
      val bytes = key.toBytes()
      for (nibble in 0 until key.toBytes().size * 2 - 16) {
        for (code in 0 until 16) {
          val mutated = bytes.withNibble(nibble, code)
          val accepted = PositionKey.fromBytesOrNull(mutated) ?: continue
          GameEngine(accepted)

          PositionKey.parseOrNull(accepted.toFen())!!.toBytes().toHexString() shouldBe
            mutated.toHexString()
        }
      }
    }
  }

  @Test
  fun startPositionBase64IsTheDocumentedWireForm() {
    PositionKey.START_POSITION.toBase64() shouldBe "__8AAAAA__8thErSAAAAABERERE-lVvj"
  }

  @Test
  fun everyPositionRoundTripsThroughBase64() {
    for (key in TestPositions.distinct(500)) {
      PositionKey.fromBase64OrNull(key.toBase64()) shouldBe key
    }
  }

  @Test
  fun toStringIsTheFen() {
    TestPositions.AFTER_E4.toString() shouldBe TestPositions.AFTER_E4.toFen()
  }

  @Test
  fun fenMatchesChessCoreOnDeepLines() {
    for (line in TestPositions.DEEP_LINES) {
      val engine = GameEngine()
      line.forEach { engine.playSanMove(it) }

      val chessCore = engine.toFen().value.split(' ')
      val ours = PositionKey.parseOrNull(engine.toFen().value)!!.toFen().split(' ')

      ours.take(3) shouldBe chessCore.take(3)
    }
  }

  /** A copy of these key bytes with piece nibble [index] set to [code]. */
  private fun ByteArray.withNibble(index: Int, code: Int): ByteArray {
    val copy = copyOf()
    val byte = 8 + index / 2
    val shift = if (index % 2 == 0) 0 else 4
    copy[byte] = ((copy[byte].toInt() and (0x0F shl shift).inv()) or (code shl shift)).toByte()
    return copy
  }

  private companion object {
    const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq"
    const val START_HEX = "ffff00000000ffff2d844ad200000000111111113e955be3"
    const val EN_PASSANT_HEX = "bff720180000efff2d844ad2000000c030111111e153b9e5"

    val UNSIGNED_BYTES =
      Comparator<PositionKey> { a, b ->
        val x = a.toBytes()
        val y = b.toBytes()
        (0 until minOf(x.size, y.size))
          .map { (x[it].toInt() and 0xFF) - (y[it].toInt() and 0xFF) }
          .firstOrNull { it != 0 } ?: (x.size - y.size)
      }
  }
}
