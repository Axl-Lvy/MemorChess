package proj.memorchess.axl.test_util

import fr.axl_lvy.stockfish_multiplatform.StockfishSources
import java.io.File

/** The files that `syncStockfishTestFiles` copies to the build folder. */
actual fun localEngineSources(): StockfishSources? {
  val files =
    System.getProperty("memorchess.test.stockfishFiles")
      ?: error("memorchess.test.stockfishFiles is not set: run the tests through Gradle")
  return StockfishSources(networkBaseUrl = File(files).toURI().toString())
}
