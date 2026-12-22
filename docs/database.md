# Database schemas

MemorChess keeps its data in three kinds of store. Android, iOS and desktop use Room on SQLite. The browser uses IndexedDB, because a wasm app has no SQL database. The server uses PostgreSQL to hold synced data and the published repertoire catalog. This page describes each store, shows how the stores line up, and lists the rules that keep them consistent.

## Why one interface and several stores

The app is local-first: every write goes to the device's own database, and the app works offline and without an account. The graph and scheduling code must run the same way on every platform. It therefore never talks to Room or IndexedDB directly. It talks to one interface, [`DatabaseQueryManager`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/DatabaseQueryManager.kt), and each platform supplies its own implementation.

```mermaid
flowchart TB
    callers["Graph and scheduling code<br/>(TreeStore, TrainingScheduler, sync)"]
    dqm["DatabaseQueryManager"]
    room["NonJsLocalDatabaseQueryManager<br/>Room on SQLite<br/>Android, iOS, desktop"]
    idb["JsLocalDatabaseQueryManager<br/>IndexedDB<br/>browser"]
    mem["InMemoryDatabaseQueryManager<br/>no persistence<br/>throwaway graphs"]

    callers --> dqm
    dqm --> room
    dqm --> idb
    dqm --> mem
```

- [`getPlatformSpecificLocalDatabase()`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/LocalDatabase.kt) is an `expect` function. Each platform's `actual` picks the implementation.
- [`InMemoryDatabaseQueryManager`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/InMemoryDatabaseQueryManager.kt) backs graphs that must not touch the real database, such as the read-only repertoire viewer. It behaves like the platform stores: deleting a position leaves a tombstone, deleting a move removes the move and leaves a manual hold tombstone, and an insert merges move maps.
- Two smaller stores sit beside `DatabaseQueryManager`, each with its own interface and one implementation per platform family. [`DailyActivityStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/DailyActivityStore.kt) records one row per calendar day for the streak. [`ExplorerCache`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/explorer/ExplorerCache.kt) keeps Lichess opening explorer responses. Neither is synced.
- App settings do not live in these databases. They use the key-value `Settings` library. A setting change still marks its key in the outbox, but settings are not synced yet: the sync engine skips setting keys when it pushes. See [Sync](sync.md).

## The client model

Room and IndexedDB hold the same thirteen tables with nearly the same fields, so one diagram covers both. The diagram uses the Room names. Its relations are conceptual: neither Room nor IndexedDB declares foreign keys, and the code keeps the references consistent. Sync can deliver a row before the row it references, for example [a tag before its positions](sync.md#applying-pulled-rows), and a foreign key would refuse it.

```mermaid
erDiagram
    NodeEntity ||--o{ MoveEntity : "origin"
    NodeEntity ||--o{ MoveEntity : "destination"
    MoveEntity ||--o{ EdgeRepertoireTagEntity : "tagged by"
    MoveEntity |o--o| ManualHoldEntity : "held by"
    RepertoireEntity ||--o{ EdgeRepertoireTagEntity : "tags"
    NodeEntity ||--o{ NodeRepertoireTrainableEntity : "trainable in"
    RepertoireEntity ||--o{ NodeRepertoireTrainableEntity : "trains"
    NodeEntity ||--o| PendingNodeEntity : "awaits push"
    ManualHoldEntity ||--o| PendingMoveEntity : "awaits push"
    RepertoireEntity ||--o| PendingRepertoireEntity : "awaits push"
    EdgeRepertoireTagEntity ||--o| PendingTagEntity : "awaits push"

    NodeEntity {
        bytes positionKey PK
        instant dueDate
        string phase
        double stability
        double difficulty
        int depth "local only"
        bool hasMoveToRemember "local only"
        bool isDeleted
        string originDevice
        long deviceSeq
    }
    MoveEntity {
        bytes origin PK
        bytes destination PK
        string move
        bool toRemember "effective, derived"
    }
    ManualHoldEntity {
        bytes origin PK
        bytes destination PK
        string move
        bool toRemember "user's own marking"
        bool isDeleted
        string originDevice
        long deviceSeq
    }
    RepertoireEntity {
        string repertoireId PK
        string name
        string color
        int installedVersion
        bool isDeleted
    }
    EdgeRepertoireTagEntity {
        bytes origin PK
        bytes destination PK
        string repertoireId PK
        string move
        bool toRemember "null for membership only"
        bool isDeleted
    }
    NodeRepertoireTrainableEntity {
        bytes positionKey PK
        string repertoireId PK
        instant lastReview
    }
    PendingNodeEntity {
        bytes positionKey PK
        long deviceSeq
    }
    PendingMoveEntity {
        bytes origin PK
        bytes destination PK
        long deviceSeq
    }
    PendingRepertoireEntity {
        string repertoireId PK
        long deviceSeq
    }
    PendingTagEntity {
        bytes origin PK
        bytes destination PK
        string repertoireId PK
        long deviceSeq
    }
    PendingSettingEntity {
        string settingKey PK
        long deviceSeq
    }
    DailyActivityEntity {
        string date PK
        int cardsReviewed
        bool isActive
        int streakLength
    }
    ExplorerCacheEntity {
        string key PK
        string json
        instant fetchedAt
    }
```

The diagram leaves out some columns. Every synced row also has `updatedAt`, `originDevice` and `deviceSeq`. The move row is derived and never synced, so it has no stamp and no `isDeleted`: the app removes the row when nothing holds the move. The node row also has `lastReview`, `firstReview`, `reps`, `lapses`, `step` and `createdAt`, and the move row also has `createdAt`.

| Table | Purpose |
|---|---|
| `NodeEntity` | One row per position. It holds the position's flashcard state and two derived values. `DepthSettler` derives `depth` (see [Nodes and edges](position-graph.md#nodes-and-edges)). `TreeStore` derives `hasMoveToRemember`. |
| `MoveEntity` | One row per move that something holds. `toRemember` is the effective marking (`true` for `TO_REMEMBER`, `false` for `TO_COUNTER`), which the app derives from the manual hold and the repertoire tags. The row is never synced: every device derives it again. |
| `ManualHoldEntity` | The user's own marking of a move, in `toRemember`. A removed hold stays as a tombstone with `isDeleted`, so the removal syncs. A hold needs no stored move or position, since sync can deliver it first. |
| `RepertoireEntity` | One row per repertoire. `installedVersion` is the catalog version for an installed repertoire, and `null` for one the user created. |
| `EdgeRepertoireTagEntity` | Puts a move into a repertoire. A tag written by an install carries the author's marking in `toRemember`. A tag with `toRemember = null` only records membership (`TagMarking.MembershipOnly`). |
| `NodeRepertoireTrainableEntity` | A derived projection: one row for each position that has a live move to remember tagged with that repertoire. Training uses it to find cards one repertoire at a time. It is never synced. |
| `PendingNodeEntity`, `PendingMoveEntity`, `PendingRepertoireEntity`, `PendingTagEntity`, `PendingSettingEntity` | The outbox: one table per kind of synced row. A row names a changed row that is not yet pushed, by the same key columns, instead of copying it. `PendingMoveEntity` names a manual hold. `deviceSeq` is the seq of the write that marked it. A setting has no row, so `PendingSettingEntity` keys on the setting's name. See [Sync](sync.md). |
| `DailyActivityEntity` | One row per local calendar day, for the review streak. Not synced. |
| `ExplorerCacheEntity` | Cached Lichess explorer responses, keyed by `${source.path}:${fen}`. Never expires. Not synced. |

### Room

[`CustomDatabase`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/nonJsMain/kotlin/proj/memorchess/axl/core/data/CustomDatabase.kt) declares the entities. They live in `composeApp/src/nonJsMain/.../core/data/`, except `ExplorerCacheEntity`, which lives in its `explorer/` subfolder. Room runs on the bundled SQLite driver. [`DateConverters`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/nonJsMain/kotlin/proj/memorchess/axl/core/data/DateConverters.kt) stores each `Instant` as epoch seconds.

The node table has two composite indexes on `(hasMoveToRemember, phase, dueDate)` and `(hasMoveToRemember, phase, dueDate, depth, createdAt)`. Training filters on them to find the next due card or the next new card. They do not make that search bounded: the review and new-card queries still sort every due row by depth. See [Training & scheduling](training.md).

### IndexedDB

[`IndexedDbInstance`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/wasmJsMain/kotlin/proj/memorchess/axl/core/data/IndexedDbInstance.kt) creates the object stores in the `memorchess` database. The record shapes are `external interface`s. [`JsLocalDataBaseQueryManager.wasmJs.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/wasmJsMain/kotlin/proj/memorchess/axl/core/data/JsLocalDataBaseQueryManager.wasmJs.kt) declares the graph, repertoire and pending records. [`JsDailyActivityStore.wasmJs.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/wasmJsMain/kotlin/proj/memorchess/axl/core/data/JsDailyActivityStore.wasmJs.kt) and [`JsExplorerCache.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/wasmJsMain/kotlin/proj/memorchess/axl/core/data/explorer/JsExplorerCache.kt) declare the other two.

| Room table | IndexedDB store | Key path |
|---|---|---|
| `NodeEntity` | `nodes` | `positionKey` |
| `MoveEntity` | `moves` | `[origin, destination]` |
| `ManualHoldEntity` | `manualHolds` | `[origin, destination]` |
| `RepertoireEntity` | `repertoires` | `id` |
| `EdgeRepertoireTagEntity` | `edgeRepertoireTags` | `[origin, destination, repertoireId]` |
| `NodeRepertoireTrainableEntity` | `nodeRepertoireTrainable` | `[positionKey, repertoireId]` |
| `PendingNodeEntity` | `pendingNodes` | `positionKey` |
| `PendingMoveEntity` | `pendingMoves` | `[origin, destination]` |
| `PendingRepertoireEntity` | `pendingRepertoires` | `id` |
| `PendingTagEntity` | `pendingTags` | `[origin, destination, repertoireId]` |
| `PendingSettingEntity` | `pendingSettings` | `settingKey` |
| `DailyActivityEntity` | `dailyActivity` | `date` |
| `ExplorerCacheEntity` | `explorerCache` | `key` |

IndexedDB has three quirks that shape the records. Times are epoch seconds stored as a JS `Double`, because a `Long` would become a `BigInt`. A missing time, such as `lastReview` on a card that was never reviewed, is stored as `0`, and the range queries and mappers rely on that. `hasMoveToRemember` is stored as `0` or `1`, because IndexedDB cannot range-index a JS boolean. The nodes store has the same two composite indexes as Room, named `remember_phase_due` and `remember_phase_due_depth_created`.

### How a position is stored locally

Both client stores key positions by bytes, not by the FEN text. They store `PositionKey.toBytes()`: an 8-byte occupancy bitboard plus one 4-bit code per piece, where spare piece codes hold the castling rights, the en passant square and the side to move. See [The packed form](position-graph.md#the-packed-form). The mappers read the bytes back with `PositionKey.fromBytesOrNull` and throw on corrupt bytes, so the rest of the code only sees `PositionKey`. Every key packs, so the stores have no text fallback.

## The server model

```mermaid
erDiagram
    position ||--o{ move_edge : "origin_id"
    position ||--o{ move_edge : "destination_id"
    position ||--o{ user_node : "position_id"
    move_edge ||--o{ user_edge : "edge_id"
    move_edge ||--o{ user_edge_repertoire_tag : "edge_id"
    move_edge ||--o{ repertoire_edge : "edge_id"
    repertoire_version ||--o{ repertoire_edge : "id, version"

    position {
        bigint id PK
        bytea position_key UK
    }
    move_edge {
        bigint id PK
        bigint origin_id FK
        bigint destination_id FK
        text move
    }
    user_node {
        text user_id PK
        bigint position_id PK
        text phase
        bigint revision
    }
    user_edge {
        text user_id PK
        bigint edge_id PK
        move_marking marking
        bigint revision
    }
    user_edge_repertoire_tag {
        text user_id PK
        bigint edge_id PK
        text repertoire_id PK
        move_marking marking
        bigint revision
    }
    repertoire_version {
        text id PK
        int version PK
        text author_id
        text status
    }
    repertoire_edge {
        text repertoire_id PK
        int version PK
        bigint edge_id PK
        move_marking marking
    }
```

The tables fall into three groups.

- **Shared graph.** `position` and `move_edge` store each position and each move once for all users. `position_key` holds the same packed bytes as the client stores, `PositionKey.toBytes()`. A row the server reads back goes through `PositionKey.fromBytesOrNull`. Batch queries bind keys as `bytea[]` arrays, and a batch locks positions in `PositionKey.ORDER`, so concurrent pushes cannot deadlock. These tables only grow. Deleting a user's row never deletes the shared position or edge.
- **Per-user sync rows.** `user_node`, `user_edge`, `user_setting`, `user_repertoire` and `user_edge_repertoire_tag` hold what is personal to one user. `user_node`, `user_edge` and `user_edge_repertoire_tag` point at the shared graph by id. A server tag has no `move` column, because `move_edge` already holds the move. It has no foreign key to `user_repertoire` either. Each row carries `is_deleted`, `deleted_at`, `updated_at`, `origin_device`, `device_seq` and `revision`. `revision` comes from one global sequence, `sync_revision`, and an index on `(user_id, revision)` serves the pull query "everything for this user above this revision".
- **Catalog.** `repertoire_version` holds one row per published version of a repertoire. `repertoire_edge` holds that version's moves with the author's marking. `repertoire_install_count` counts installs per repertoire id.

`user_edge`, `user_edge_repertoire_tag` and `repertoire_edge` store a move marking in the column `marking`, of the Postgres enum type `move_marking` (`'to_remember'`, `'to_counter'`). A tag's `marking` is `NULL` when the tag only records membership. The stores bind and read the labels through `MoveMarkingSql.kt`, so no query names a label.

Three more tables hold sync bookkeeping: `sync_device` (one row per device, with the revisions it was served and acknowledged), `sync_gc_floor` and `sync_erase_cutoff`. [Sync](sync.md) explains them.

Five tables hold sign-in state. `app_user` holds one row per account. Its `id` is the `sub` of every token the server signs, and every `user_id` above holds that value. `user_identity` holds one row per upstream login (Lichess, Google or GitHub), keyed by `(provider, upstream_id)`. Logins with the same verified email share a user. `oauth_pending_login`, `oauth_authorization_code` and `oauth_refresh_token` hold the state of the sign-in flow, each keyed by the SHA-256 of its secret. `oauth_authorization_code.shared_upstream_token` holds the Lichess access token in clear until the app redeems the code or the nightly job deletes the expired code. [Sync](sync.md#authentication) explains the flow.

Migration `V4__account_linking.sql` adds account linking. `app_user.merged_into` names the account that an account was merged into. A merged account owns no login, no synced row and no refresh token, and its tokens get 401. `oauth_link_ticket` holds single-use link tickets. `oauth_pending_login.link_user_id` names the account a sign-in links to. `oauth_pending_link` holds a link between the callback and the code redemption: the login, the receiving account, the account to merge if the login had one, and whether the player confirmed the merge. `oauth_authorization_code.pending_link_id` names the link that redeeming the code completes. [Sync](sync.md#account-linking) explains the flow.

Migration `V5__coach_key.sql` adds `coach_key`, the personal key that opens the coach API for one account. It holds at most one row per account: the SHA-256 of the key and its creation time. [Sync](sync.md#coach-access) explains the API.

## How the stores line up

| Concept | Room / IndexedDB | Server | Synced |
|---|---|---|---|
| Position and its card state | `NodeEntity` / `nodes` | `position` + `user_node` | Yes, except `depth`, `hasMoveToRemember` and `createdAt` |
| Move | `MoveEntity` / `moves` | `move_edge` | No. Each device derives it from the manual hold and the tags. |
| Manual hold | `ManualHoldEntity` / `manualHolds` | `move_edge` + `user_edge` | Yes. A hold tombstone is pushed as a deleted row. A move with no manual hold has no `user_edge` row. |
| Repertoire | `RepertoireEntity` / `repertoires` | `user_repertoire` | Yes |
| Move in a repertoire | `EdgeRepertoireTagEntity` / `edgeRepertoireTags` | `user_edge_repertoire_tag` | Yes |
| Setting | `Settings` library, not a table | `user_setting` | Not yet. The client skips settings on push and does not apply pulled ones. |
| Trainable projection | `NodeRepertoireTrainableEntity` / `nodeRepertoireTrainable` | none | No, derived locally |
| Outbox | `Pending*Entity` / `pending*` (one per kind) | none | No, it drives the push |
| Daily activity | `DailyActivityEntity` / `dailyActivity` | none | No |
| Explorer cache | `ExplorerCacheEntity` / `explorerCache` | none | No |
| Published repertoire | none | `repertoire_version` + `repertoire_edge` | Read through the catalog API |

[`SyncRowMappers.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/sync/SyncRowMappers.kt) converts between local rows and wire rows. When a pulled node is applied, the caller passes in the local-only fields of the existing node, so they survive. A pulled edge row becomes a manual hold row. [`SyncApplier`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/sync/SyncApplier.kt) then derives the move again from its holders: it creates the move with the current time as `createdAt`, changes its marking, or removes it.

## Rules

- **Stored fields stay primitive.** Room entities, IndexedDB records and server rows hold no domain types. They use strings, numbers, booleans and byte arrays, plus `Instant`, which Room converts to epoch seconds and the server stores as `timestamptz`. The mappers convert to domain types, as `MoveEntity` does for `PositionKey`. An enum such as `CardPhase` is stored by its name.
- **SQL does not hard-code enum names.** New queries pass an enum's name as a parameter instead of writing it as a string literal. Some existing Room queries in `NodeEntityDao` and `RepertoireDao` still compare `phase` with literals such as `'REVIEW'`. Do not add more.
- **Room migrations.** A schema change bumps `DATABASE_VERSION` in [`Migrations.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/nonJsMain/kotlin/proj/memorchess/axl/core/data/Migrations.kt) and commits the new `composeApp/schemas/proj.memorchess.axl.core.data.CustomDatabase/<n>.json` that the build exports. When Room can derive the change (add a table, add a column with a default, delete or rename with an `AutoMigrationSpec`), it adds an `AutoMigration(from, to)` to `@Database` in `CustomDatabase`. Otherwise it adds a manual `Migration(from, to)` to `ALL_MIGRATIONS`. Either way it adds a data case to `TestDatabaseMigrations`. Never edit a committed schema JSON: CI fails when the build exports a schema that differs from the committed one.
- **IndexedDB stays destructive.** The web app is not deployed. A schema change bumps `DB_VERSION` in `JsLocalDataBaseQueryManager.wasmJs.kt`, which drops and rebuilds every store. Deploying the web app first requires versioned upgrade steps.
- **The server uses Flyway.** A schema change adds `server/src/main/resources/db/migration/V<n>__<description>.sql` after [`V1__baseline.sql`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/resources/db/migration/V1__baseline.sql). Never edit an applied script; Flyway rejects a changed checksum at boot.
- **Keep this page current.** A schema change updates this page in the same PR.
