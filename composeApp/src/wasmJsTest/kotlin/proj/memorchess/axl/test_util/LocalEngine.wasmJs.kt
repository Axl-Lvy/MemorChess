package proj.memorchess.axl.test_util

import fr.axl_lvy.stockfish_multiplatform.StockfishSources
import fr.axl_lvy.stockfish_multiplatform.StockfishVariant
import fr.axl_lvy.stockfish_multiplatform.StockfishWebFiles
import fr.axl_lvy.stockfish_multiplatform.installStockfish
import fr.axl_lvy.stockfish_multiplatform.stockfishSources

/** The lite build that Karma serves at `/stockfish-test/` (see `karma.config.d/stockfish.js`). */
private val LOCAL_LITE_FILES =
  StockfishWebFiles(
    jsUrl = "/stockfish-test/stockfish-18-lite.js",
    wasmUrl = "/stockfish-test/stockfish-18-lite.wasm",
    wasmSizeBytes = 7_093_151,
  )

actual suspend fun installLocalLiteEngine() {
  stockfishSources = StockfishSources(liteWebFiles = LOCAL_LITE_FILES)
  installStockfish(StockfishVariant.LITE)
}
