package proj.memorchess.axl.test_util

import fr.axl_lvy.stockfish_multiplatform.StockfishSources
import fr.axl_lvy.stockfish_multiplatform.StockfishVariant
import fr.axl_lvy.stockfish_multiplatform.installStockfish
import fr.axl_lvy.stockfish_multiplatform.stockfishSources
import java.io.File

actual suspend fun installLocalLiteEngine() {
  val files =
    System.getProperty("memorchess.test.stockfishFiles")
      ?: error("memorchess.test.stockfishFiles is not set: run the tests through Gradle")
  stockfishSources = StockfishSources(networkBaseUrl = File(files).toURI().toString())
  installStockfish(StockfishVariant.LITE)
}
