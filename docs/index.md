# MemorChess developer docs

MemorChess helps a chess player memorize opening lines, the way Anki helps people memorize vocabulary. The player builds a repertoire on a board: for each position, the moves they want to play and the opponent mistakes they want to punish. The app then quizzes them position by position. A position they forget comes back sooner, and a position they know well comes back later.

Everything runs on the device first. The repertoire and the review history live in a local database, so the app works offline and without an account. A player who signs in can sync their data between devices through the MemorChess server.

These pages explain the parts of the code that are hard to work out by reading it: how positions are stored, what the databases look like, how reviews are scheduled, and how sync keeps devices in agreement.

## Modules

```mermaid
flowchart LR
    shared["shared<br/>chess engine, PGN parser,<br/>PositionKey, sync and<br/>repertoire wire types"]
    composeApp["composeApp<br/>UI, position graph, scheduling,<br/>local storage, sync client"]
    androidApp["androidApp<br/>Android entry point"]
    server["server<br/>Ktor sync and repertoire API,<br/>PostgreSQL"]
    e2e["e2e<br/>client against a real server"]
    micro["microbenchmark"]
    macro["macrobenchmark"]

    composeApp --> shared
    server --> shared
    androidApp --> composeApp
    e2e --> composeApp
    e2e -- test fixtures --> server
    e2e --> shared
    micro --> composeApp
    macro -. benchmarks .-> androidApp
```

| Module | What it holds |
|---|---|
| `shared` | Code that the client and the server both use, such as the chess engine, the PGN parser and the sync wire types. |
| `composeApp` | The app itself, for Android, iOS, JVM desktop and the browser (wasmJs): the UI, the position graph, scheduling, local storage and the sync client. |
| `androidApp` | The Android application that packages `composeApp`. |
| `server` | A Ktor server on the JVM, backed by PostgreSQL. It stores synced data and hosts the published repertoire catalog. When it is given a static directory, it also serves the compiled browser app. |
| `e2e` | Tests that run the real client against a real server. The server starts inside the test JVM from the server's test fixtures, and PostgreSQL runs in Docker. |
| `microbenchmark`, `macrobenchmark` (folders `benchmark/micro`, `benchmark/macro`) | JVM micro-benchmarks of hot code paths such as `GameEngine` and `PositionKey`, and Android benchmarks of the installed `androidApp`. |

`shared` exists because the server must agree with the client on what a position is and on how sync conflicts resolve. Code that both sides need lives there, under the same package names that `composeApp` uses.

## Source sets

`composeApp` targets Android, iOS, JVM desktop and the browser (wasmJs). Its code sits in these source sets. A source set is a folder of code compiled for some of the targets.

| Source set | Targets | What it holds |
|---|---|---|
| `commonMain` | All | Most of the app: the UI, the position graph, scheduling and the sync client. |
| `nonJsMain` | Android, iOS, desktop | The Room database on SQLite and the other code that the browser cannot run. |
| `wasmJsMain` | Browser | The browser entry point and the IndexedDB storage. |
| `androidMain`, `iosMain`, `jvmMain` | One each | The platform code: the entry point, the sign-in flow and the HTTP client engine. |
| `debugMain` | Android, desktop | Compose previews for the IDE. |
| `jvmDevLaunch` | Desktop | The dev launcher behind `devRun`, with its seed data. It is a separate compilation, so the main artifact does not contain it. |

The graph and scheduling code in `commonMain` reach storage through one interface, `DatabaseQueryManager`. `nonJsMain` and `wasmJsMain` each implement it. [Database schemas](database.md) describes both stores.

The tests follow the same layout: `commonTest`, `nonJsTest`, `jvmTest` and `wasmJsTest`. `shared` has only `commonMain` and `commonTest`. `server` has `main`, `test` and `testFixtures`, and the `e2e` tests use those fixtures to start the server.

## Reading order

1. [Position graph](position-graph.md): how a repertoire is stored as positions and moves.
2. [Repertoires](repertoires.md): how tags group moves into repertoires, and how repertoires are created, installed and published.
3. [Database schemas](database.md): the Room, IndexedDB and server tables that hold the graph, the review state and the sync bookkeeping.
4. [Training & scheduling](training.md): what one flashcard is, when it comes back, and how the next card is picked.
5. [Sync](sync.md): how changes leave a device, how the server merges them, and how other devices catch up.
6. [Chess engine](engine.md): how the user installs Stockfish, and when the Explorer runs it.
7. [CI](ci.md): which workflows run on a pull request, on master and every night, and how the checks pick what to run.

## Running the project

[CONTRIBUTING.md](https://github.com/Axl-Lvy/MemorChess/blob/master/CONTRIBUTING.md) covers formatting, pull requests and tests. The command list in [CLAUDE.md](https://github.com/Axl-Lvy/MemorChess/blob/master/CLAUDE.md) shows how to run each target, the server and the benchmarks.
