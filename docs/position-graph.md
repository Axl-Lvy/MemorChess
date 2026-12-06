# Position graph

A repertoire in MemorChess is not a list of lines. It is a graph: each node is a chess position, and each edge is a move from one position to another. This page explains how a position gets its identity, how moves are marked, and how the app navigates the graph without loading all of it.

## Position identity

[`PositionKey`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/data/PositionKey.kt) is the identity of a node. It holds a packed position: the board, the side to move, the castling rights, and sometimes the en passant square. `toFen()` writes it as a cropped FEN, and `toString()` returns the same text. [`GameEngine.toPositionKey()`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/engine/GameEngine.kt) builds it.

| Moves | Full FEN | `PositionKey.toFen()` |
|---|---|---|
| (start) | `rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1` | `rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq` |
| 1.Nf3 Nf6 2.Ng1 Ng8 | `rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 4 3` | `rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq` |
| 1.e4 d5 | `rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 2` | `rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq` |
| 1.e4 Nf6 2.e5 d5 | `rnbqkb1r/ppp1pppp/5n2/3pP3/8/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 3` | `rnbqkb1r/ppp1pppp/5n2/3pP3/8/8/PPPP1PPP/RNBQKBNR w KQkq d6` |

- The first two rows show the same position. The key drops the move counters, so both rows give one node.
- After 1.e4 d5, no white pawn stands on c5 or e5. The key drops `d6`.
- After 1.e4 Nf6 2.e5 d5, the white pawn on e5 can take en passant. The key keeps `d6`. The check does not test that the capture is legal, so a pinned pawn still keeps the square.

### The packed form

[`PackedPosition`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/data/PackedPosition.kt) defines the layout. `toBytes()` writes an 8-byte occupancy bitboard, big-endian, then one 4-bit code per occupied square from a1 to h8. Codes 0 to 11 are the pieces `PpNnBbRrQqKk`. Code 12 is a pawn that can be taken en passant, 13 and 14 are a white and a black rook that keeps its castling right, and 15 is the black king when black is to move. The start position takes 24 bytes. `PositionKey.ORDER` sorts keys in the unsigned order of these bytes.

Every key is valid by construction. A key has exactly one king per side and at most 32 pieces, no pawn stands on rank 1 or 8, a castling rook stands on its corner, and an en passant pawn has an enemy pawn beside it and two empty squares behind it. `GameEngine` can load every key. So two keys are equal exactly when their positions are the same, and no position has a second key. The type has two ways in, and neither loads `GameEngine`:

- `PositionKey.parseOrNull(fen)` accepts a full or a cropped FEN and returns its key, or `null` for an invalid FEN. It drops the move counters, a castling right whose rook is not on its corner, and an en passant square that no pawn can capture on or that has a piece on the squares the pawn crossed.
- `PositionKey.fromBytesOrNull(bytes)` returns the key of bytes that `toBytes()` wrote, or `null` for bytes that break an invariant.

The boundaries check keys as follows:

| Boundary | Check |
|---|---|
| Server, published repertoires ([`RepertoireMovesValidator`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/repertoire/RepertoireMovesValidator.kt)) | Full. Each `from` must link back to the start, each move must be legal from `from`, and each `to` must equal `GameEngine.toPositionKey()`. A key that does not decode fails the request with `400 Bad Request`. |
| Client, repertoire install ([`RepertoireMoveImporter`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/RepertoireMoveImporter.kt)) | Valid key. The move list decodes into `PositionKey`s, so a key that does not decode fails the whole download. A move that does not connect to the start fails the whole install. |
| Client, file import ([`GraphSerializer`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/GraphSerializer.kt)) | Valid key. A file without the version line, or a key that `fromBase64OrNull` refuses, fails the import with the invalid-file dialog. |
| Client, Explore deep link | Valid key. `ExploreRoute.position` is a `PositionKey`, and `PositionKeyNavType` writes it in the URL as `toBase64()`. A value that `fromBase64OrNull` refuses opens Explore at the start. |
| Sync push and pull (`PositionKeySerializer`) | Valid key. Decoding base64url text that `fromBase64OrNull` refuses throws `InvalidPositionKeyException`. On the server, the whole push fails with `400 Bad Request`, and the error message names the key. |
| Local databases | Valid bytes. A mapper that reads bytes `fromBytesOrNull` refuses throws `IllegalStateException`. |
| Server database | Valid bytes. A row whose bytes `fromBytesOrNull` refuses throws `IllegalStateException`. |

### Export files

`GraphSerializer` writes the export file. Its first line is `memorchess-graph 2`. A tab-separated node section follows, then a blank line, then a tab-separated edge section. The second field of a node line is the key as `toBase64()`. The import refuses a file with any other first line, so a file from an older build fails with the invalid-file dialog instead of a wrong graph.

`PositionKey` lives in `shared`, so the client and the server agree on what one position is. The local databases store `toBytes()`. See [Database schemas](database.md#how-a-position-is-stored-locally).

## Nodes and edges

A move is written in SAN (Standard Algebraic Notation), the usual chess notation: `e4`, `Nf3`, `exd5`, `O-O`, `e8=Q`.

- [`Edge`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Edge.kt) holds one move: its origin position (`from`), its SAN (`move`), its destination position (`to`), and its marking (`marking`).
- [`Node`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Node.kt) holds a position, its flashcard state, its depth, and two maps from SAN to `Edge`. `outgoing` holds the moves played from this position. `incoming` holds the moves that reach this position.
- `depth` is the shortest distance from the start position through live moves, in plies. A position that the start does not reach has `Int.MAX_VALUE`. `TrainingScheduler` shows new cards from the shallowest position first. Each writer passes the depth of the move's origin, and the cache keeps the smaller value. `LinesExplorer` reads that depth from the graph, not from the plies played since the explorer opened, because a deep link opens it on a position far from the start. A wrong `depth` causes no error. It only changes the order of new cards: if the position after 1.e4 e5 2.Nf3 Nc6 has depth 0 instead of 4, the player learns it before 1.e4.
- [`DepthSettler`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/DepthSettler.kt) keeps the stored depths correct after saves, deletes, installs, uninstalls, and pulls. `TreeStore` and `SyncApplier` call it. Two writes do not go through it yet. `TreeStore.importNodes` stores the depths that the imported file holds. An unsaved exploration move lowers the cached depth, and a later write of that position, such as a review, stores the lowered depth. When a save makes a known position shallower, it lowers the descendants of that position. When a delete, an uninstall, or a pulled tombstone removes a live move, it raises the destination and its descendants if their shortest path got longer. The raise runs in two passes, because a cycle cut off from the start would otherwise count up forever. The first pass sets each position that lost its shortest path to `Int.MAX_VALUE`. The second pass lowers them again from the parents that still reach the start. A revived position starts at `Int.MAX_VALUE` and takes its depth from the moves that reach it. The depth is local only, so `DepthSettler` writes it without an outbox entry.

For example, take the position after 1.e4 e5, with 2.Nf3 and 2.Qh5 saved. Its node looks like this:

```text
Node(after 1.e4 e5, depth = 2)
  incoming = { "e5"  -> Edge(from = after 1.e4,    move = "e5",  to = after 1.e4 e5) }
  outgoing = { "Nf3" -> Edge(from = after 1.e4 e5, move = "Nf3", to = after 1.e4 e5 2.Nf3),
               "Qh5" -> Edge(from = after 1.e4 e5, move = "Qh5", to = after 1.e4 e5 2.Qh5) }
```

The node after 1.e4 e5 2.Nf3 also holds the `Nf3` edge, in its `incoming` map. Each endpoint node holds its own copy of the edge. The `incoming` map lets the app step back to the previous position. It also lets the app tell whether the player arrived at a position by a move to remember or a move to counter.

The maps are keyed by SAN alone, so two incoming edges with the same SAN collide. For example, take two positions with the same board, where White plays `Ke2`. In one position White can still castle. In the other position the king already went to e2 and back, so White cannot castle. Both `Ke2` moves reach the same position, and the second edge replaces the first in `incoming`.

## Moves to remember, moves to counter, and unclassified moves

An edge's `marking` is an [`EdgeMarking`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/data/MoveMarking.kt) with three values:

- `MoveMarking.TO_REMEMBER`: a move that training asks the player to play. In practice, this is a move of the side the player trains.
- `MoveMarking.TO_COUNTER`: a move the player sees and must answer. In practice, this is mostly an opponent move. When the player saves a line, [`LinesExplorer`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/interactions/LinesExplorer.kt) marks the trained side's moves to remember. It marks each opponent reply to counter unless the reply already has a marking.
- `EdgeMarking.Unclassified`: an [exploration move](#exploration-moves). Exploration moves live only in the node cache. They are never persisted and never synced, and they disappear when the cache evicts their node.

The `marking` of an edge is the effective marking. The app derives it from the holders of the move: the player's manual hold and the installed repertoires. See [Move holders](repertoires.md#move-holders).

### Node state

[`Node.computeState`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Node.kt) classifies a position from its incoming edges only, together with the origin the player came from. The result is a [`NodeState`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/NodeState.kt):

| State | Meaning |
|---|---|
| `FIRST` | The position has no incoming edges. It is the root. |
| `UNSAVED` | No incoming edge is held: the position is not stored, or only exploration moves reach it. |
| `SAVED_TO_REMEMBER` / `SAVED_TO_COUNTER` | Every held incoming edge has the same marking, and the player arrived from the origin of one of them. |
| `SAVED_TO_REMEMBER_ARRIVAL_UNMARKED` / `SAVED_TO_COUNTER_ARRIVAL_UNMARKED` | Every held incoming edge has the same marking, but the arrival has no marking: no incoming edge comes from the origin the player arrived from, that edge is an exploration move, or no origin is tracked. |
| `CONFLICT` | The held incoming edges disagree, or the arrival move contradicts them. The position needs fixing. |

Unclassified incoming edges do not count towards the agreement.

## Repertoires share one graph

A repertoire is a set of tags on the moves of this one graph, not a copy of the graph. See [Repertoires](repertoires.md).

## Writing to the graph

[`TreeStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/TreeStore.kt) is the only entry point for local changes to the graph. Remote changes from sync arrive through `SyncApplier` instead.

### Exploration moves

An exploration move is a move played on the explorer board but not saved. Its marking is `EdgeMarking.Unclassified`, and it exists only in the cache.

### How a saved move is stored

A move has its own database row (`MoveEntity`, see [Database schemas](database.md#the-client-model)). The row is derived from the move's holders and never syncs. `TreeStore` never writes that row alone. It writes the two nodes at the ends of the move, and each node carries its marked moves. `DatabaseQueryManager.insertNodes` then writes the node rows and the move rows together. The player's own marking goes to a separate manual hold row (`ManualHoldEntity`), which `TreeStore` writes through [`ManualHoldStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/ManualHoldStore.kt). Only the hold row syncs. `TreeStore` writes the hold after the move rows, so a write that stops in between queues nothing for push. The diagram shows `addMove` for 1.e4 with the marking `TO_REMEMBER`:

```mermaid
sequenceDiagram
    participant TS as TreeStore
    participant MH as ManualHoldStore
    participant NC as NodeCache
    participant DB as DatabaseQueryManager
    participant TP as TrainableProjection

    TS->>NC: upsertEdge(start -e4-> after 1.e4)
    TS->>DB: insertNodes(start, with its outgoing move e4)
    TS->>DB: insertNodes(after 1.e4, with its incoming move e4)
    TS->>MH: write(start, after 1.e4, e4, TO_REMEMBER)
    MH->>DB: insertHold(hold), queues EdgeKey(start, after 1.e4)
    TS->>TP: recompute(start)
    Note over TS: notifyDirty schedules a sync push
```

`recompute(start)` rewrites the [trainable rows](repertoires.md#trainable-positions-per-repertoire) of the start position, because its outgoing moves changed. For an exploration move, `addMove` writes no hold and stops after `upsertEdge`.

The database is authoritative, and the cache only holds a working set. A single `addMove` writes through the cache and then persists. Bulk writes (`addMoves`, `install`, and releasing a repertoire's holds) write to the database directly and then invalidate the touched positions in the cache.

Most local writes also queue an outbox entry, so sync can push them later. Derived writes do not: the `hasMoveToRemember` refresh, the re-marking of moves after holds change, and the local removal of a move that lost its last holder. An install queues its tags and the positions it touches, not the moves, because other devices derive the moves from the tags. See [Sync](sync.md).

### Life cycle of a node

```mermaid
stateDiagram-v2
    [*] --> Cached: an exploration move reaches it
    Cached --> [*]: the cache evicts it
    [*] --> Stored: a saved, installed or pulled move reaches it
    Cached --> Stored: a saved move reaches it
    Stored --> Deleted: delete, uninstall cascade, or sync prune
    Deleted --> Stored: a new move reaches it (fresh flashcard)
```

| State | Where it lives | How it gets there |
|---|---|---|
| Cached | `NodeCache` only | An exploration move reaches the position. Nothing is written to the database. |
| Stored | Database row, and the cache when loaded | A marked move reaches the position: `LinesExplorer.save()`, `TreeStore.install`, or a move pulled by sync. |
| Deleted | Database row with `isDeleted = true` (a tombstone) | The player deletes the position (`TreeStore.deleteNode`). Or an uninstall leaves it with no live incoming move ([`HolderCleanup`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/HolderCleanup.kt)). Or a pulled change leaves it with no live move (`SyncApplier`). |

The tombstone stays in the database, so sync can push the delete to other devices. A new marked move to a deleted position stores it again with a new flashcard. Its review history starts over.

The client never removes a position tombstone or a manual hold tombstone. A move row has no tombstone: deleting a move removes its row, and the tombstone of its manual hold carries the delete to other devices. Only `SyncApplier.eraseAll` removes position and hold rows, when the player uses "Erase all data" in Settings or the server answers `resync_required`. The server does remove its tombstones. See [Forgetting deletions](sync.md#forgetting-deletions).

## Navigating without loading the whole graph

A repertoire can hold thousands of positions, so the app never loads the whole graph. It keeps a bounded working set instead.

- [`OpeningTree`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/OpeningTree.kt) is a least-recently-used cache of at most 512 nodes. A missing key is a cache miss, not proof that the position does not exist. Edges are duplicated into both endpoints, so evicting one node never corrupts a neighbour that stays in the cache.
- [`NodeCache`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/NodeCache.kt) guards the `OpeningTree` with a mutex. On a miss, it loads the position from the database once, even when several callers ask for it at the same time. A write that lands while a load is in flight is merged into the loaded node, so the write is not lost.
- [`Prefetcher`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Prefetcher.kt) loads the direct neighbours of a node in the background after a cache miss, so the next move on the board is usually a cache hit. It does not recurse.
- [`NavigationHistory`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/NavigationHistory.kt) keeps the back and forward stacks of positions and the edges between them.
