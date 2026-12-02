package proj.memorchess.axl.microbenchmark

import kotlinx.benchmark.Benchmark
import kotlinx.benchmark.Blackhole
import kotlinx.benchmark.Scope
import kotlinx.benchmark.Setup
import kotlinx.benchmark.State
import proj.memorchess.axl.core.data.PositionKey

/**
 * Measures converting position keys between FEN text and their packed bytes, which every import,
 * export, database read and database write runs.
 */
@State(Scope.Benchmark)
class PositionKeyBenchmark {

  private var keys: List<PositionKey> = emptyList()

  private var fens: List<String> = emptyList()

  private var bytes: List<ByteArray> = emptyList()

  @Setup
  fun setup() {
    keys =
      (listOf(PositionKey.START_POSITION) + OpeningLines.replayToEdges().map { it.to }).distinct()
    fens = keys.map { it.toFen() }
    bytes = keys.map { it.toBytes() }
  }

  /** Parses the FEN of every distinct key of the fixture graph. */
  @Benchmark
  fun parseAll(bh: Blackhole) {
    for (fen in fens) bh.consume(PositionKey.parseOrNull(fen))
  }

  /** Writes the FEN of every distinct key of the fixture graph. */
  @Benchmark
  fun toFenAll(bh: Blackhole) {
    for (key in keys) bh.consume(key.toFen())
  }

  /** Packs every distinct key of the fixture graph into its bytes. */
  @Benchmark
  fun toBytesAll(bh: Blackhole) {
    for (key in keys) bh.consume(key.toBytes())
  }

  /** Reads every distinct key of the fixture graph back from its bytes. */
  @Benchmark
  fun fromBytesAll(bh: Blackhole) {
    for (packed in bytes) bh.consume(PositionKey.fromBytesOrNull(packed))
  }
}
