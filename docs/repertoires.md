# Repertoires

A repertoire is a named set of moves that the player trains together, for example "Italian" for White. A repertoire is not a copy of the graph. It is a set of tags on the moves of the one shared [position graph](position-graph.md). One move can belong to several repertoires and still be one edge with one marking.

## Registry and tags

[`RepertoireTagStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/RepertoireTagStore.kt) keeps the registry of repertoires and the tags.

- A registry row ([`DataRepertoire`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/DataRepertoire.kt)) has an id, a name and a color. A `null` color means that the repertoire mixes both sides. `installedVersion` is the catalog version for an installed repertoire, and `null` for one that the player created.
- A tag puts one move into one repertoire. Tags come in two kinds:

| Tag | `marking` | Written when | Holds the move |
|---|---|---|---|
| Membership tag | `TagMarking.MembershipOnly` | The player saves a new move while working in a repertoire, or imports a PGN into it. | No |
| Install tag | The author's marking | The player installs a published repertoire. | Yes |

A membership tag survives a reinstall of the repertoire, because a reinstall only replaces install tags.

## Move holders

A move exists while something holds it. A holder is one of these:

- The player's manual hold: their own marking of the move, stored as its own row. Saving a line in the explorer creates it. `TreeStore` reads and writes it through `ManualHoldStore`.
- An install tag, with the author's marking.

The effective marking comes from the holders, through [`effectiveMarking`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/MoveHolders.kt). The manual hold's marking always wins. Without it, the move is to remember when at least one installed repertoire marks it to remember, and to counter otherwise.

| Manual hold | Install tags | Effective marking |
|---|---|---|
| `TO_REMEMBER` | any | `TO_REMEMBER` |
| `TO_COUNTER` | "London": `TO_REMEMBER` | `TO_COUNTER` |
| none | "London": `TO_REMEMBER`, "Colle": `TO_COUNTER` | `TO_REMEMBER` |
| none | "Colle": `TO_COUNTER` | `TO_COUNTER` |
| none | none | `Unclassified`. A stored move with no holder is deleted. |

## Own repertoires

- **Create.** The player gives a name, and the app turns it into the id (for example "My Italian" becomes `my-italian`). An optional PGN import tags every move that it describes. The app registers the repertoire only after the import succeeds, so a bad PGN leaves nothing behind. While the player pastes or picks the PGN, [`RepertoireCreationViewModel`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/repertoire/RepertoireCreationViewModel.kt) parses it and previews the import against the side that the player chose. The dialog shows the games, the moves, and the moves that the player already holds. An illegal move shows its game and move, and the dialog keeps Create off. The import stays all or nothing, so no game is skipped.
- **Fork.** `TreeStore.fork` copies a repertoire. It first gives the player their own marking on every move of the source, then copies the source's tags as membership tags. The fork therefore survives an uninstall of the source.

## Installed repertoires

- **Install.** The library reads the catalog manifest from the server and caches it for one day. It downloads the moves of one version. [`RepertoireMoveImporter`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/RepertoireMoveImporter.kt) then calls `TreeStore.install`, which writes an install tag on each move. The player's own marking still wins over the author's. An install of an id that one of the player's own repertoires uses fails.
- **Reinstall.** A reinstall replaces the earlier install tags. Moves that the new version drops lose that holder. Moves that the player removed since the last install come back.
- **Uninstall.** `TreeStore.uninstall` removes the install tags. [`HolderCleanup`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/HolderCleanup.kt) then deletes every move left with no holder. A position left with no live incoming move loses all its outgoing moves too, recursively, whatever holds them. The moves that something still holds get their marking derived again. `TreeStore.previewInstall` and `TreeStore.previewUninstall` count the moves that an install or an uninstall will delete.

Each device derives the moves of an installed repertoire from its tags. Sync therefore sends the tags and the positions, not the moves. See [Sync](sync.md).

## Publishing

1. [`RepertoireMoveExporter`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/RepertoireMoveExporter.kt) turns the tagged moves of a repertoire into a move list. It adds the untagged moves that connect a tagged move to the start, so every exported line stays playable.
2. The client checks the list against [`RepertoirePublishLimits`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/data/repertoire/RepertoirePublishLimits.kt) and sends it to `POST /v1/repertoires` with the player's access token.
3. [`RepertoireMovesValidator`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/repertoire/RepertoireMovesValidator.kt) checks the list again on the server. The `from` and `to` keys of a move travel in base64url like sync keys, so a key that does not decode fails the whole request with `400 Bad Request`. Each move must be legal, written in canonical SAN, and lead to its `to` key. Every move must connect to the start, and the list must stay under the move and depth caps.
4. The server stores the list as a new version of the id. A publish under an id that another author owns fails.

`DELETE /v1/repertoires/{id}` unpublishes a repertoire. A moderator can set the status of an id to `published`, `unlisted` (reachable by id, not listed) or `removed`. Nobody can publish again under a removed id. The client remembers the id that it published each repertoire under, in [`PublishedRepertoireStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/repertoire/PublishedRepertoireStore.kt).

| Route | Auth | Use |
|---|---|---|
| `GET /v1/repertoires/manifest.json` | none | The catalog, read by the library. |
| `GET /v1/repertoires/{id}/versions/{version}/moves` | none | The moves of one version, read by an install. |
| `POST /v1/repertoires/{id}/installs` | none | Counts one install, for popularity. |
| `POST /v1/repertoires` | token | Publishes a new version. |
| `DELETE /v1/repertoires/{id}` | token | Unpublishes. |
| `POST /admin/repertoires/{id}/status` | token | Moderation. |

## Trainable positions per repertoire

A position is a flashcard when it has a live outgoing move to remember. To train one repertoire, the app needs the flashcards of that repertoire only. Tags are on moves, not on positions, so the app keeps a derived table, `NodeRepertoireTrainableEntity`. It has one row (position, repertoire) for each repertoire that tags a live outgoing move to remember of the position.

For example, the start position has two moves to remember: 1.e4, tagged with "Italian" and "Spanish", and 1.d4, tagged with "QGD". The table then holds three rows: (start, Italian), (start, Spanish) and (start, QGD). Training "QGD" shows the start flashcard. A repertoire with no tag on 1.e4 or 1.d4 does not show it.

[`TrainableProjection`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/TrainableProjection.kt) writes this table. `recompute(position)` rewrites the rows of one position from its live outgoing moves to remember and their tags. `TreeStore` and `RepertoireTagStore` call it after a write changes the outgoing moves of a position or their tags. Each device derives the table, and sync never sends it. See [Training & scheduling](training.md).
