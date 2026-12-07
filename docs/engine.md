# Chess engine

The Explorer analyzes positions with Stockfish 18 from [stockfish-multiplatform](https://github.com/Axl-Lvy/Stockfish-Multiplatform). The app does not ship the engine networks. The user downloads an engine in Settings › Engine & Analysis, and the Explorer runs the engine only when one is installed.

## The two variants

The library offers two variants of the same engine. The lite variant uses the small network (3.5 MB). The full variant adds the big network (108.9 MB) and plays stronger. Switching from full to lite downloads nothing, because the full variant already holds the small network.

The library owns the install state. [`installedStockfish`](https://github.com/Axl-Lvy/Stockfish-Multiplatform#installing-the-engine) is a `StateFlow<StockfishInstall>` with three states:

| State | Meaning |
|---|---|
| `None` | Nothing is installed. The engine cannot start. |
| `Installed(variant)` | The user downloaded the lite or the full variant. |
| `BuiltIn(variant)` | The platform ships the engine, so there is nothing to install or delete. |

## Platforms

| Platform | Where the engine comes from | Where the library stores it |
|---|---|---|
| Android | The networks download from the library's `networks-sf18` GitHub release. | `noBackupFilesDir` |
| Desktop (JVM) | The networks download from the library's `networks-sf18` GitHub release. | `~/.stockfish-multiplatform/networks` |
| Web (wasm) | The page downloads the build of the chosen variant from unpkg, once per page. The browser caches it. | `localStorage` keeps only the chosen variant. |
| iOS | Built in (`BuiltIn`). | In the app. |

The library checks each network against the SHA-256 in its file name. It writes the download to a `.tmp` file and renames that file only when the download is complete. A download fails after 15 s without a connection or 30 s without data.

## Settings

[`EngineInstallPanel`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/ui/components/settings/sections/EngineInstallPanel.kt) shows the install state and the actions that the state allows:

- With `None`, it offers "Download lite" and "Download full", each with the download size from `stockfishDownloadSize`.
- With `Installed`, it shows the size on disk from `stockfishSizeOnDisk`. It offers a switch to the other variant and "Delete".
- With `BuiltIn`, it shows the status only.
- A failed download shows "Download failed" and "Retry".

The web stores no network on disk, so its sizes are zero. The panel then shows the labels without a size.

`EngineInstallSection` starts each install on the `ENGINE_INSTALL_SCOPE` coroutine scope of Koin. That scope belongs to the application, so an install goes on when the user leaves Settings. The progress comes from the library's `stockfishDownload` flow.

The eval bar and best-move arrow toggles are disabled while nothing is installed.

## Explorer

[`ExplorerContent`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/ui/pages/ExplorerContent.kt) creates a [`StockfishEvaluator`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/engine/evaluation/StockfishEvaluator.kt) only when an engine is installed and the eval bar or the best-move arrow is on. It creates a new evaluator when the install changes, so an install or a variant switch takes effect while the Explorer is open. It closes the evaluator when it leaves the screen.

With nothing installed, the Explorer keeps the eval bar and best-move arrow settings as they are. It hides the eval bar and the arrow, and it shows a hint that points to Settings. A tap on the eval bar toggle shows the same hint for a few seconds and does not change the setting.

## Tests

No test downloads the engine at test time. The tests install the lite variant from local files with `installLocalLiteEngine()`:

1. The `stockfishTestFiles` configuration of `composeApp` declares the small network and the lite web build as dependencies. Two Ivy repositories in `settings.gradle.kts` serve them: `data.stockfishchess.org` for the network and unpkg for the web build. Gradle caches these files like any other dependency, and `resolveAllDependencies` puts them in the CI cache.
2. The `syncStockfishTestFiles` task copies them to `composeApp/build/stockfish-test-files/stockfish-test/` under their bare names.
3. The JVM tests read that folder from the `memorchess.test.stockfishFiles` system property. They install the engine under `composeApp/build/tmp/test-engine`, never in the home folder of the developer.
4. The wasm tests get the folder as a test resource. `karma.config.d/stockfish.js` serves it at `/stockfish-test/`.
5. iOS has a built-in engine, so its tests install nothing.

A test that needs an engine calls `installLocalLiteEngine()` before it creates a `StockfishEvaluator`.
