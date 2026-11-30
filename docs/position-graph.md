# Position graph

A repertoire in MemorChess is not a list of lines. It is a graph: each node is a chess position, and each edge is a move from one position to another. This page explains why, how a position gets its identity, how moves are marked, and how the app navigates the graph without loading all of it.

## Why a graph and not a tree

The same position is often reached by different move orders. For example, 1.e4 e5 2.Nf3 and 1.Nf3 e5 2.e4 reach the same board. In a tree of move sequences, that position would appear twice. The player would review it twice, and the two copies could drift apart. In a graph, both move orders lead to one node, so the position has one flashcard and one review history. In the diagram, the player trains White: White's moves are good, and Black's replies are stored as bad.

```mermaid
flowchart LR
    start(["start"])
    e4["1.e4"]
    nf3["1.Nf3"]
    e4e5["1.e4 e5"]
    nf3e5["1.Nf3 e5"]
    shared["e4 e5 Nf3<br/>(one node)"]
    bad["1.e4 e5 2.Qh5<br/>(a second good move)"]

    start -- "e4 (good)" --> e4
    start -- "Nf3 (good)" --> nf3
    e4 -. "e5 (bad)" .-> e4e5
    nf3 -. "e5 (bad)" .-> nf3e5
    e4e5 -- "Nf3 (good)" --> shared
    nf3e5 -- "e4 (good)" --> shared
    e4e5 -- "Qh5 (good)" --> bad
```

## Position identity

[`PositionKey`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/data/PositionKey.kt) is the identity of a node. Its value is a cropped FEN: the board, the side to move and the castling rights. The cropped FEN has no move counters, because a full FEN gives the same position a different string at move 3 and at move 4. [`GameEngine.toPositionKey()`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/engine/GameEngine.kt) also keeps the en passant square only when a pawn of the side to move stands next to the pawn that just made a double push. Otherwise, two identical boards would get different keys after a double pawn push. The check does not test that the capture is legal, so a pinned pawn still keeps the square.

Only `GameEngine.toPositionKey()` produces the cropped form. The `PositionKey` constructor and `validateAndCreateOrNull` take the string as given. A FEN that is not already cropped therefore creates a separate node, so code that reads FENs from outside must go through `GameEngine`.

`PositionKey` lives in `shared`, so the client and the server agree on what one position is. The local databases store it in a packed binary form. See [Database schemas](database.md#how-a-position-is-stored-locally).

## Nodes and edges

- [`Node`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Node.kt) holds a position, its flashcard state, its depth, and two maps of edges keyed by the move in SAN: `outgoing` and `incoming`.
- [`Edge`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Edge.kt) holds one move with its origin, its destination and its marking. Each endpoint node holds its own copy of the edge.
- `depth` is the shortest known distance from the start position, in plies. New cards are introduced from the shallowest positions first, so a wrong depth silently reorders the new-card queue.

Each edge is stored in both of its endpoints. The incoming map lets the app step back to the previous position. It also lets the app tell whether the player arrived at a position by a good move or a bad move.

The maps are keyed by SAN alone. Two origins that differ only in castling rights or en passant can reach one position with the same SAN. Their two incoming edges then share a key, and one replaces the other in `incoming`.

## Good, bad and unclassified moves

An edge's `isGood` has three values:

- `true`: a good move. In practice, this is a move of the side the player trains.
- `false`: a bad move. In practice, this is mostly an opponent move. When the player saves a line, [`LinesExplorer`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/interactions/LinesExplorer.kt) marks the trained side's moves good. It marks each opponent reply bad unless the reply already has a marking.
- `null`: an unclassified exploration move. Exploration moves live only in the node cache. They are never persisted and never synced, and they disappear when the cache evicts their node.

`isGood` is the effective marking. It comes from the move's holders, through [`effectiveMarking`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/MoveHolders.kt). A holder is either the player's own marking (`ownIsGood`) or an installed repertoire that includes the move with its author's marking. The player's own marking always wins. Without it, the move is good when at least one installed repertoire marks it good, and bad otherwise. A move with no holder at all has no marking.

### Node state

[`Node.computeState`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Node.kt) classifies a position from its incoming edges only, together with the origin the player came from. The result is a [`NodeState`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/NodeState.kt):

| State | Meaning |
|---|---|
| `FIRST` | The position has no incoming edges. It is the root. |
| `UNKNOWN` | No incoming edge has a marking: the position is not stored, or only exploration moves reach it. |
| `SAVED_GOOD` / `SAVED_BAD` | The incoming edges agree on good or bad, and the player arrived from the origin of one of them. |
| `SAVED_GOOD_BUT_UNKNOWN_MOVE` / `SAVED_BAD_BUT_UNKNOWN_MOVE` | The incoming edges agree, but the arrival has no marking: no incoming edge comes from the origin the player arrived from, that edge is an exploration move, or no origin is tracked. |
| `BAD_STATE` | The incoming edges disagree, or the arrival move contradicts them. The position needs fixing. |

Unclassified incoming edges do not count towards the agreement.

## Repertoires share one graph

A repertoire is a set of tags over the shared edges, not a copy of the graph. [`RepertoireTagStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/RepertoireTagStore.kt) keeps the repertoire registry and the tags. One move can belong to several repertoires and still be one edge with one marking.

Tags come in two kinds. An install tag carries the author's marking in `isGood` and is a holder of the move. A membership tag has `isGood = null`. The app writes one when the player saves a move while working in one repertoire. A membership tag is not a holder, and it survives a reinstall of the repertoire.

- **Install.** [`RepertoireMoveImporter`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/RepertoireMoveImporter.kt) writes a published repertoire's moves into the graph. Each move becomes held by that repertoire, with the author's marking. The player's own marking still wins over the author's.
- **Uninstall.** Removing a repertoire removes its holds. [`HolderCleanup`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/HolderCleanup.kt) then deletes every move left with no holder. A position left with no live incoming move loses all its outgoing moves too, recursively, whatever holds them. Moves that something still holds get their marking derived again.
- **Export.** [`RepertoireMoveExporter`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/RepertoireMoveExporter.kt) turns a repertoire's tagged edges into the move list it is published as. It keeps the untagged edges that connect a tagged edge to the start, so every exported line stays playable.

[`TrainableProjection`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/TrainableProjection.kt) keeps the per-repertoire list of trainable positions in step with the tags. See [Training & scheduling](training.md).

## Writing to the graph

[`TreeStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/TreeStore.kt) is the only entry point for local changes to the graph. Remote changes from sync arrive through `SyncApplier` instead.

```mermaid
sequenceDiagram
    participant UI
    participant TS as TreeStore
    participant NC as NodeCache
    participant DB as DatabaseQueryManager
    participant TP as TrainableProjection

    UI->>TS: addMove(from, move, to, isGood)
    TS->>NC: upsertEdge (both endpoints)
    alt isGood is not null
        TS->>DB: persist both nodes and their moves
        TS->>DB: markDirty(EdgeKey)
        TS->>TP: recompute(from)
        TS-->>UI: notifyDirty (schedule a sync push)
    else exploration move
        Note over TS,NC: stays in the cache only
    end
```

The database is authoritative, and the cache only holds a working set. A single `addMove` writes through the cache and then persists. Bulk writes (`addMoves`, `install`, and releasing a repertoire's holds) write to the database directly and then invalidate the touched positions in the cache.

Most local writes also queue an outbox entry, so sync can push them later. Derived writes do not: the `hasGoodOutgoing` refresh, the re-marking of moves after holds change, and the local delete of a move that lost its last holder. An install queues its tags and the positions it touches, not the moves, because other devices derive the moves from the tags. See [Sync](sync.md).

## Navigating without loading the whole graph

A repertoire can hold thousands of positions, so the app never loads the whole graph. It keeps a bounded working set instead.

- [`OpeningTree`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/OpeningTree.kt) is a least-recently-used cache of at most 512 nodes. A missing key is a cache miss, not proof that the position does not exist. Edges are duplicated into both endpoints, so evicting one node never corrupts a neighbour that stays in the cache.
- [`NodeCache`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/NodeCache.kt) guards the `OpeningTree` with a mutex. On a miss, it loads the position from the database once, even when several callers ask for it at the same time. A write that lands while a load is in flight is merged into the loaded node, so the write is not lost.
- [`Prefetcher`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/Prefetcher.kt) loads the direct neighbours of a node in the background after a cache miss, so the next move on the board is usually a cache hit. It does not recurse.
- [`NavigationHistory`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/NavigationHistory.kt) keeps the back and forward stacks of positions and the edges between them.
