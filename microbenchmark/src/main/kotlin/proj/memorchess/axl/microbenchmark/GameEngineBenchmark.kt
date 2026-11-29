package proj.memorchess.axl.microbenchmark

import kotlinx.benchmark.Benchmark
import kotlinx.benchmark.Blackhole
import kotlinx.benchmark.Scope
import kotlinx.benchmark.State
import proj.memorchess.axl.core.engine.GameEngine

/**
 * Measures [GameEngine] on the per-move hot path: applying SAN moves and producing position keys.
 */
@State(Scope.Benchmark)
class GameEngineBenchmark {

  /** Plays all fixture lines from the starting position and reads the final FEN. */
  @Benchmark
  fun playSanLines(bh: Blackhole) {
    for (line in OpeningLines.SAN_LINES) {
      val engine = GameEngine()
      for (san in line) {
        engine.playSanMove(san)
      }
      bh.consume(engine.toFen())
    }
  }

  /**
   * Plays all fixture lines, deriving a [proj.memorchess.axl.core.data.PositionKey] per ply, as the
   * explorer does.
   */
  @Benchmark
  fun positionKeyAfterEveryMove(bh: Blackhole) {
    for (line in OpeningLines.SAN_LINES) {
      val engine = GameEngine()
      for (san in line) {
        engine.playSanMove(san)
        bh.consume(engine.toPositionKey())
      }
    }
  }
}
