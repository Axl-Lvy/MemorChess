package proj.memorchess.axl.core.engine

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.data.PositionKey

class TestGameEngine {

  @Test
  fun playSanMoveOnASanWithNoLegalCandidateThrowsIllegalMoveException() {
    // chess-core throws here instead of returning false.
    val engine = GameEngine()

    shouldThrow<IllegalMoveException> { engine.playSanMove("Qxe4") }
  }

  @Test
  fun playSanMoveOnAnUnavailableCastleThrowsIllegalMoveException() {
    // chess-core throws NoSuchElementException here instead of returning false.
    val engine = GameEngine()

    shouldThrow<IllegalMoveException> { engine.playSanMove("O-O") }
  }

  @Test
  fun playSanMoveReturnsTheMinimalSanOfAnOverDisambiguatedMove() {
    GameEngine().playSanMove("Ngf3") shouldBe "Nf3"
    GameEngine().playSanMove("Ng1f3") shouldBe "Nf3"
  }

  @Test
  fun playSanMoveKeepsTheDisambiguationTheMoveNeeds() {
    val engine =
      GameEngine().apply {
        playSanMove("d4")
        playSanMove("d5")
        playSanMove("Nf3")
        playSanMove("Nf6")
      }

    engine.playSanMove("Nbd2") shouldBe "Nbd2"
  }

  @Test
  fun playSanMoveDropsTheDisambiguationOfAPinnedRival() {
    // The c3 knight is pinned by Bb4, so only the g1 knight can reach e2.
    val engine =
      GameEngine().apply {
        listOf("e4", "e6", "d4", "d5", "Nc3", "Bb4").forEach { playSanMove(it) }
      }

    engine.playSanMove("Nge2") shouldBe "Ne2"
  }

  @Test
  fun playSanMoveStripsCheckMarkers() {
    val engine = GameEngine().apply { listOf("e4", "f5").forEach { playSanMove(it) } }

    engine.playSanMove("Qh5+") shouldBe "Qh5"
  }

  @Test
  fun originSquareOfAnOverDisambiguatedMoveIsThePieceSquare() {
    GameEngine().originSquare("Ngf3") shouldBe BoardLocation(0, 6)
  }

  @Test
  fun originSquareOfAPlainMoveIsThePawnSquare() {
    GameEngine().originSquare("e4") shouldBe BoardLocation(1, 4)
  }

  @Test
  fun originSquareOfACaptureIsTheCapturingPieceSquare() {
    val engine =
      GameEngine().apply {
        playSanMove("e4")
        playSanMove("d5")
      }

    engine.originSquare("exd5") shouldBe BoardLocation(3, 4)
  }

  @Test
  fun originSquareOfADisambiguatedMoveIsTheNamedPieceSquare() {
    val engine =
      GameEngine().apply {
        playSanMove("d4")
        playSanMove("d5")
        playSanMove("Nf3")
        playSanMove("Nf6")
      }

    engine.originSquare("Nbd2") shouldBe BoardLocation(0, 1)
    engine.originSquare("Nfd2") shouldBe BoardLocation(2, 5)
  }

  @Test
  fun originSquareOfACastleIsTheKingSquareForBothColours() {
    val white = GameEngine(PositionKey.parseOrNull("r3k2r/8/8/8/8/8/8/R3K2R w KQkq")!!)
    val black = GameEngine(PositionKey.parseOrNull("r3k2r/8/8/8/8/8/8/R3K2R b KQkq")!!)

    white.originSquare("O-O") shouldBe BoardLocation(0, 4)
    white.originSquare("O-O-O") shouldBe BoardLocation(0, 4)
    black.originSquare("O-O") shouldBe BoardLocation(7, 4)
    black.originSquare("O-O-O") shouldBe BoardLocation(7, 4)
  }

  @Test
  fun originSquareOfAPromotionIsThePawnSquare() {
    val engine = GameEngine(PositionKey.parseOrNull("8/4P3/8/8/8/8/k7/4K3 w -")!!)

    engine.originSquare("e8=Q") shouldBe BoardLocation(6, 4)
    engine.originSquare("e8=N") shouldBe BoardLocation(6, 4)
  }

  @Test
  fun originSquareIgnoresCheckMarkers() {
    val engine = GameEngine(PositionKey.parseOrNull("8/4P3/8/8/8/8/k7/4K3 w -")!!)

    engine.originSquare("e8=Q+") shouldBe BoardLocation(6, 4)
  }

  @Test
  fun originSquareOfAnIllegalMoveThrowsIllegalMoveException() {
    shouldThrow<IllegalMoveException> { GameEngine().originSquare("e5") }
  }

  @Test
  fun originSquareDoesNotPlayTheMove() {
    val engine = GameEngine()
    val before = engine.toPositionKey()

    engine.originSquare("e4")

    engine.toPositionKey() shouldBe before
  }

  @Test
  fun lastMoveIsNullOnAFreshEngine() {
    GameEngine().lastMove shouldBe null
    GameEngine(PositionKey.parseOrNull("8/4P3/8/8/8/8/k7/4K3 w -")!!).lastMove shouldBe null
  }

  @Test
  fun lastMoveAfterASanMoveIsItsOriginAndDestination() {
    val engine = GameEngine()

    engine.playSanMove("e4")

    engine.lastMove shouldBe BoardMove(BoardLocation(1, 4), BoardLocation(3, 4))
  }

  @Test
  fun lastMoveAfterACoordinateMoveIsItsOriginAndDestination() {
    val engine = GameEngine()

    engine.playCoordinateMove(Pair(0, 6), Pair(2, 5))

    engine.lastMove shouldBe BoardMove(BoardLocation(0, 6), BoardLocation(2, 5))
  }

  @Test
  fun lastMoveAfterAPromotionIsThePawnSquareAndTheLastRankSquare() {
    val engine = GameEngine(PositionKey.parseOrNull("8/4P3/8/8/8/8/k7/4K3 w -")!!)

    engine.playCoordinateMoveWithPromotion(Pair(6, 4), Pair(7, 4), PieceKind.QUEEN)

    engine.lastMove shouldBe BoardMove(BoardLocation(6, 4), BoardLocation(7, 4))
  }

  @Test
  fun lastMoveAfterACastleIsTheKingMove() {
    val engine = GameEngine(PositionKey.parseOrNull("r3k2r/8/8/8/8/8/8/R3K2R w KQkq")!!)

    engine.playSanMove("O-O")

    engine.lastMove shouldBe BoardMove(BoardLocation(0, 4), BoardLocation(0, 6))
  }

  @Test
  fun lastMoveAfterEnPassantEndsOnTheSkippedSquare() {
    val engine = GameEngine(PositionKey.parseOrNull("4k3/8/8/3pP3/8/8/8/4K3 w - d6")!!)

    engine.playSanMove("exd6")

    engine.lastMove shouldBe BoardMove(BoardLocation(4, 4), BoardLocation(5, 3))
  }

  @Test
  fun lastMoveFollowsTheLatestMove() {
    val engine = GameEngine()

    engine.playSanMove("e4")
    engine.playSanMove("e5")

    engine.lastMove shouldBe BoardMove(BoardLocation(6, 4), BoardLocation(4, 4))
  }

  @Test
  fun lastMoveSurvivesARejectedMove() {
    val engine = GameEngine()
    engine.playSanMove("e4")

    shouldThrow<IllegalMoveException> { engine.playSanMove("e4") }

    engine.lastMove shouldBe BoardMove(BoardLocation(1, 4), BoardLocation(3, 4))
  }

  @Test
  fun afterMoveBuildsTheDestinationPositionWithTheMoveAsLastMove() {
    val start = GameEngine().toPositionKey()

    val engine = GameEngine.afterMove(start, "Nf3")

    engine.lastMove shouldBe BoardMove(BoardLocation(0, 6), BoardLocation(2, 5))
    engine.pieceAt(2, 5)?.kind shouldBe PieceKind.KNIGHT
  }

  @Test
  fun afterMoveWithAnIllegalMoveThrows() {
    shouldThrow<IllegalMoveException> { GameEngine.afterMove(GameEngine().toPositionKey(), "e5") }
  }

  @Test
  fun legalDestinationsOfAPawnAreItsPushes() {
    GameEngine().legalDestinations(BoardLocation(1, 4)) shouldBe
      setOf(BoardLocation(2, 4), BoardLocation(3, 4))
  }

  @Test
  fun legalDestinationsOfAKnightAreItsJumps() {
    GameEngine().legalDestinations(BoardLocation(0, 1)) shouldBe
      setOf(BoardLocation(2, 0), BoardLocation(2, 2))
  }

  @Test
  fun legalDestinationsOfABlockedPieceAreEmpty() {
    GameEngine().legalDestinations(BoardLocation(0, 0)) shouldBe emptySet()
  }

  @Test
  fun legalDestinationsOfAnEmptySquareAreEmpty() {
    GameEngine().legalDestinations(BoardLocation(4, 4)) shouldBe emptySet()
  }

  @Test
  fun legalDestinationsOfAPieceOfThePlayerNotToMoveAreEmpty() {
    GameEngine().legalDestinations(BoardLocation(6, 4)) shouldBe emptySet()
  }

  @Test
  fun legalDestinationsIncludeACapture() {
    val engine = GameEngine(PositionKey.parseOrNull("4k3/8/8/3p4/4P3/8/8/4K3 w -")!!)

    engine.legalDestinations(BoardLocation(3, 4)) shouldBe
      setOf(BoardLocation(4, 4), BoardLocation(4, 3))
  }

  @Test
  fun legalDestinationsIncludeTheEnPassantSquare() {
    val engine = GameEngine(PositionKey.parseOrNull("4k3/8/8/3pP3/8/8/8/4K3 w - d6")!!)

    engine.legalDestinations(BoardLocation(4, 4)) shouldBe
      setOf(BoardLocation(5, 4), BoardLocation(5, 3))
  }

  @Test
  fun legalDestinationsOfAKingIncludeTheCastlingSquares() {
    val engine = GameEngine(PositionKey.parseOrNull("r3k2r/8/8/8/8/8/8/R3K2R w KQkq")!!)

    engine.legalDestinations(BoardLocation(0, 4)) shouldBe
      setOf(
        BoardLocation(0, 3),
        BoardLocation(0, 5),
        BoardLocation(1, 3),
        BoardLocation(1, 4),
        BoardLocation(1, 5),
        BoardLocation(0, 2),
        BoardLocation(0, 6),
      )
  }

  @Test
  fun legalDestinationsOfAPromotingPawnCountEachSquareOnce() {
    val engine = GameEngine(PositionKey.parseOrNull("8/4P3/8/8/8/8/k7/4K3 w -")!!)

    engine.legalDestinations(BoardLocation(6, 4)) shouldBe setOf(BoardLocation(7, 4))
  }

  @Test
  fun legalDestinationsOfAPinnedPieceStayOnThePinLine() {
    val engine = GameEngine(PositionKey.parseOrNull("4r1k1/8/8/8/8/8/4R3/4K3 w -")!!)

    engine.legalDestinations(BoardLocation(1, 4)) shouldBe
      setOf(
        BoardLocation(2, 4),
        BoardLocation(3, 4),
        BoardLocation(4, 4),
        BoardLocation(5, 4),
        BoardLocation(6, 4),
        BoardLocation(7, 4),
      )
  }

  @Test
  fun legalDestinationsDoNotPlayTheMove() {
    val engine = GameEngine()
    val before = engine.toPositionKey()

    engine.legalDestinations(BoardLocation(1, 4))

    engine.toPositionKey() shouldBe before
    engine.lastMove shouldBe null
  }
}
