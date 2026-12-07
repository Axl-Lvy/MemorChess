package proj.memorchess.axl.test_util

import fr.axl_lvy.stockfish_multiplatform.StockfishSources
import fr.axl_lvy.stockfish_multiplatform.StockfishWebFiles

/** The lite build that Karma serves at `/stockfish-test/` (see `karma.config.d/stockfish.js`). */
actual fun localEngineSources(): StockfishSources? =
  StockfishSources(
    liteWebFiles =
      StockfishWebFiles(
        jsUrl = "/stockfish-test/stockfish-18-lite.js",
        wasmUrl = "/stockfish-test/stockfish-18-lite.wasm",
        wasmSizeBytes = 7_093_151,
      ),
  )
