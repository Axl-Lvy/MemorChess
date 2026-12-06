package proj.memorchess.axl.test_util

import fr.axl_lvy.stockfish_multiplatform.StockfishSources
import fr.axl_lvy.stockfish_multiplatform.StockfishVariant
import fr.axl_lvy.stockfish_multiplatform.installStockfish
import fr.axl_lvy.stockfish_multiplatform.stockfishSources

/** Local copies of the lite engine files, or `null` when the engine is built in. */
expect fun localEngineSources(): StockfishSources?

/** Installs the lite engine from local files, so no test downloads it. */
suspend fun installLocalLiteEngine() {
  localEngineSources()?.let { stockfishSources = it }
  installStockfish(StockfishVariant.LITE)
}
