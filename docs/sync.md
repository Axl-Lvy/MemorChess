# Sync

Sync is optional. Every device keeps its full data locally and works offline and without an account. A player who signs in can keep several devices in agreement through the MemorChess server. This page explains how a change leaves a device, how the server decides between conflicting changes, and how devices catch up and forget deletions.

## The shape of a sync round

[`SyncEngine`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/sync/SyncEngine.kt) runs one cycle at a time: register the device, push local changes, then pull remote changes.

```mermaid
sequenceDiagram
    participant App as App (TreeStore, RepertoireTagStore)
    participant DB as Local database
    participant SE as SyncEngine
    participant API as Server routes
    participant SS as SyncStore (PostgreSQL)

    App->>DB: write row + markDirty(key, deviceSeq)
    App->>SE: notifyDirty()
    Note over SE: debounce 2 s (at most 10 s in a burst)
    Note over SE: needs a valid sign-in
    SE->>API: PUT /v1/me/devices/{deviceId}
    SE->>DB: getOutbox()
    opt outbox not empty
        SE->>API: POST /v1/sync (current rows for the dirty keys)
        API->>SS: push: resolve each row, assign revisions
        API-->>SE: highest revision, refused rows
        SE->>DB: clearDirty(pushed entries)
    end
    loop until a page comes back empty
        SE->>API: GET /v1/sync?device&limit=500[&ack=previous page token]
        API->>SS: pull: rows above the device's position
        API-->>SE: page of rows + page token
        SE->>DB: SyncApplier applies the page
    end
```

The engine also runs a cycle every 30 minutes when the app is idle. Without a valid sign-in, the engine pauses. A transient failure, including a transient token failure, retries with exponential backoff, up to 5 minutes.

When a push would exceed a per-user cap, the server answers `403` with `quota_exceeded`. The engine still pulls, then pauses. While it is paused for quota, new local writes do not start a cycle. Only bringing the app to the foreground, a manual sync, or a successful erase runs another one. Restarting the app does not.

## The outbox

A local write does not copy the changed row into a queue. It marks the row's key as dirty in the outbox. The outbox is five pending tables, one per kind of key: nodes, manual holds, repertoires, tags and settings. Each pending table has the same typed key columns as the row it names, plus the `deviceSeq` of the mark. When one backend call writes a row and its mark, both commit in one transaction. This holds for a manual hold too: `insertHold` writes the hold row and marks its edge together. A setting has no row at all. See [Database schemas](database.md).

- A [`DirtyKey`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/DirtyKey.kt) names one row: a node, an edge, a setting, a repertoire or a tag. Repeated edits to the same key collapse into one entry.
- At push time, the engine reads the current row for each key. A push therefore always sends the latest state, never a stale copy.
- Each entry keeps the `deviceSeq` of the write that marked it. `getOutbox` merges the five tables in ascending `deviceSeq`, so the push batches keep the order of the writes. `clearDirty` removes an entry only if no newer write marked the key again while the push was in flight.
- Remote rows are written through the `applyRemote*` methods of `DatabaseQueryManager`, which queue no outbox entry. Otherwise every pulled row would be pushed straight back.
- Settings are not synced yet. Their keys reach the outbox, but the engine skips them when it builds a push, and it does not apply pulled setting rows. The server already has a `user_setting` table for them.

## What travels on the wire

The wire types live in `shared`, so the client and the server use the same classes: [`SyncRow.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/sync/SyncRow.kt) and [`SyncEnvelopes.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/sync/SyncEnvelopes.kt).

- Only facts travel. Derived values, such as a node's depth or a move's effective marking, are recomputed after a pull. Merging derived values one by one would leave the store inconsistent.
- An edge row carries the player's own marking only. A deleted edge row means the player no longer holds the move. Installed repertoires can still hold it through their tags.
- A manual hold is its own row with its own stamp, and it is the only row that syncs as an edge row. The move row is derived from the manual hold and the tags. It has no stamp and never syncs. A derived write never takes a stamp, so a re-derived move can never beat a real manual hold from another device.
- The JSON configuration ignores unknown keys, so a newer peer can add fields.
- Every row carries `updatedAt`, `originDevice` and `deviceSeq`, which the conflict rule uses. `originDevice` is a `DeviceId` and `deviceSeq` is a `DeviceSeq`. Both encode as their bare value.
- A `PositionKey` travels as `toBase64()`: its packed bytes in base64url, without padding. The start position is the 32-character string `__8AAAAA__8thErSAAAAABERERE-lVvj`, where its FEN has 50 characters.

## Who wins a conflict

[`resolve`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/sync/ConflictResolver.kt) in `shared` decides every conflict, on the client and on the server. The server's SQL never orders by `updated_at` to pick a winner, so both sides always pick the same row.

The rule is last write wins:

1. A row present on one side only wins.
2. Two versions from the same device: the higher `deviceSeq` wins, and `updatedAt` is ignored. A device's clock can move backwards, but its write counter cannot.
3. Two versions from different devices: the later `updatedAt` wins. A tie goes to the greater `originDevice`.

A deletion is a tombstone: a row with `isDeleted` set. It goes through the same rule as any other write.

[`DeviceIdentity`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/sync/DeviceIdentity.kt) provides `originDevice` and the monotonic `deviceSeq`. The id identifies the install, not the account. It lives in the platform settings storage, not in the database, so it survives a sign-out and an in-app erase. It changes only when the platform's app storage is cleared.

The server refuses a row whose `updatedAt` is more than 5 minutes ahead of the server clock ([`ClockSkew.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/sync/ClockSkew.kt)). It does not clamp the time, because a clamped row would differ from the author's copy forever. The refused row comes back in the `rejected` list of the push response. The client does not retry it today: it clears refused rows from the outbox with the others. The row goes out again only after the next local edit to it.

A position key that does not decode fails the whole push with `400 Bad Request`. The error message names the key, for example `'%%%' is not a valid position key`, and the server stores no row of the batch. Every client checks keys before it writes them, so a client never sends such a key. A pulled page with such a key fails to decode on the client in the same way. See [Position identity](position-graph.md#position-identity).

## Revisions: what a device still has to download

The server gives every stored row a `revision` from one global sequence. A pull returns this user's rows above the device's position, ordered by revision within each table.

- The pull position is a revision, never a timestamp. A device with a slow clock would stamp rows behind a time another device had already passed, and those rows would never be returned.
- Each page comes with a token. The device sends the token back as `ack` on its next pull, after it has written the page locally. The first pull of a cycle sends no `ack`.
- When the `ack` matches the last token the server issued, the server records the served revision as acknowledged and continues from there. Otherwise it starts again from the last acknowledged revision, so a page that was served but never written is sent again. Applying a row twice is harmless.
- The same row limit (500) applies to each table separately. The page stops at the lowest ceiling across the tables, so a table that is behind never gets skipped.
- The client applies a page table by table: nodes, then edges, then repertoires, then tags.
- The client stops when a page comes back empty. That last request is the one that acknowledges the previous page.
- The position belongs to the device id, which lives in settings, not in the database. A Room database file that is created from scratch therefore starts empty while the server still holds the old position. [`getRoomDatabase`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/nonJsMain/kotlin/proj/memorchess/axl/core/data/CustomDatabase.kt) opens the file when it builds the database, and Room's `onCreate` callback sets `resetPending` in `SyncJobStore`. The next register sends `afterReset=true`, the server resets the position to zero, and the same cycle pushes the outbox and pulls everything. Nothing local is wiped, so rows written before that cycle still go out. Opening an existing file does not set the flag.
- A device can sign in as a different account than the one it last synced as. The server of that account holds none of the rows that this device synced before, and the outbox holds only the rows changed since. `SyncJobStore` keeps the `sub` of the account the device last synced as. At the start of a cycle, when the signed in `sub` is different, the engine queues every live node, manual hold, repertoire and tag, and sets `resetPending`. A device that has no stored `sub` does this once. Sign out keeps the stored `sub`, so signing back in as the same account pushes only the outbox.

[`SyncStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/sync/SyncStore.kt) keeps, for each device in `sync_device`, the highest revision it was served and the highest it acknowledged.

## Forgetting deletions

Tombstones cannot stay forever, but the server can only drop one after every device has seen it.

- A nightly job, `collectTombstones`, runs at 05:00 UTC. For each user, it deletes the tombstones that every registered device of that user has acknowledged.
- It counts the acknowledged revision, not the served one. A device that was served a page but crashed before writing it has not really seen it.
- `sync_gc_floor` records, per user, the revision at or below which tombstones may already be gone.
- A device that never acknowledges again holds the user's collection back, because the job waits for every registered device. No route or job removes a device today. `removed_at` in `sync_device` is set only by test code.
- A removed device that comes back below the floor cannot catch up safely. The server answers `410` with `resync_required`, from register, push or pull. The client then wipes its local data and its outbox and registers again with `afterReset=true`. The server resets the device's position to zero, and the next cycle pulls everything.

## Erase

`POST /v1/me/erase` tombstones every live node, edge, repertoire and tag of the user. Settings are left alone. The server stamps these tombstones with `DeviceId.ERASE_ORIGIN` (the nil UUID) and `DeviceSeq.ERASE` (0), a stamp no device can claim. The server records the erase in `sync_erase_cutoff`. A device that has not acknowledged the erase revision yet can still push old rows. The server stores such a row as a tombstone when its `updatedAt` is before the erase time, unless the device that erased wrote it after the erase. [`SyncErase.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/sync/SyncErase.kt) drives the erase from the client. When the player is signed out, it erases locally and leaves a reset pending for the next sign-in.

## Applying pulled rows

[`SyncApplier`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/sync/SyncApplier.kt) resolves each pulled row against the local copy and writes the winner.

- It keeps the local-only fields of an existing node, such as `depth`. It then derives the depth again from the moves that reach the node. See [Nodes and edges](position-graph.md#nodes-and-edges).
- After a pulled move or tag, it derives the move's marking again from all its holders. See [Move holders](repertoires.md#move-holders).
- A manual hold or a tag can arrive before its positions. It is stored without its move, and the move appears when the positions arrive.
- It invalidates every touched position in the node cache, so a load already in flight cannot put the old row back.

## Authentication

Every sync route needs a bearer token. The sync server issues these tokens itself: it is the OpenID Connect issuer, at the same origin as the web app. It stores no password. It sends the player to Lichess, Google or GitHub, and signs its own tokens once the upstream says who the player is.

```mermaid
sequenceDiagram
    participant App
    participant Issuer as Sync server (issuer)
    participant Up as Lichess / Google / GitHub

    App->>Issuer: GET /oauth/authorize (client_id, redirect_uri, state, S256 challenge)
    Issuer-->>App: sign-in page, one button per upstream
    App->>Issuer: GET /oauth/upstream/{provider}
    Issuer-->>Up: redirect, with the issuer's own state and PKCE
    Up-->>Issuer: GET /oauth/callback/{provider}?code=...
    Issuer->>Up: exchange the code, read the user and the email
    Issuer-->>App: redirect_uri?code=...&state=...
    App->>Issuer: POST /oauth/token (code, code_verifier)
    Issuer-->>App: access token, ID token, refresh token
```

- [`ClientRegistry.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/auth/issuer/ClientRegistry.kt) lists the clients and their exact redirect URIs: one public client per platform. A new app redirect URI goes there, in the repo. The issuer never redirects to a URI that is not registered for the client.
- [`UserStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/auth/users/UserStore.kt) maps an upstream login to an account. A known login keeps its account. Otherwise a login whose verified email matches the verified email of another login joins that account, the oldest one if several match. Otherwise the login gets a new account. A Lichess email counts as verified, because Lichess makes accounts confirm their email. An unverified email never links.
- The token `sub` is the account's UUID (`app_user.id`). Every per-user row is keyed by the token's `sub`, never by anything the caller sends.
- The access token is an ES256 JWT for the audience `https://api.memorchess.app`, valid 1 hour. The ID token carries the display name of the login used. The refresh token is opaque and rotates on every refresh. A family of refresh tokens ends after 30 days without a refresh, and after 180 days in any case. A rotated refresh token still works for 30 seconds, for two browser tabs or a lost response. After that, its reuse revokes the whole family.
- Codes, refresh tokens and pending sign-ins are stored as SHA-256 hashes. A nightly job deletes the expired ones.
- A Lichess sign-in also signs the app in to the Lichess opening explorer. The issuer keeps the Lichess access token in the authorization code row, which the nightly job deletes if the app never redeems it. The code answer of `POST /oauth/token` returns it once, as `upstream_access_token` with `upstream_provider` set to `lichess`. Redeeming the code deletes the row. A refresh answer never carries it. The app saves the token as its explorer sign-in, with the ID token name as the Lichess username.
- The signing key is a P-256 PEM file (`SYNC_SIGNING_KEY_FILE`, private and public blocks). During a rotation, `SYNC_SIGNING_KEY_PREVIOUS_FILE` keeps the old public key in `/oauth/jwks.json`. The previous key file needs only the public block. This command makes a key file:

    ```sh
    openssl ecparam -name prime256v1 -genkey -noout | openssl pkcs8 -topk8 -nocrypt > key.pem
    openssl pkey -in key.pem -pubout >> key.pem
    ```

- Each upstream app must register the callback `<issuer>/oauth/callback/<provider>`, for example `https://memorchess.axl-lvy.fr/oauth/callback/google`. Lichess needs no registration. The Google and GitHub client ids and secrets come from `SYNC_GOOGLE_CLIENT_ID`, `SYNC_GOOGLE_CLIENT_SECRET`, `SYNC_GITHUB_CLIENT_ID` and `SYNC_GITHUB_CLIENT_SECRET`.
- [`JwtAuth.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/auth/JwtAuth.kt) checks the issuer, the audience, the expiry and the signature against the local signing keys, with no clock leeway.
- `/.well-known/openid-configuration` publishes the endpoints.

The server also caps how many nodes, edges, repertoires and tags one user can own, and refuses a push that would exceed a cap.

### Account linking

A signed-in player can add another login to their account, for example a Lichess login with another email than their Google login. All the logins then open the same account.

```mermaid
sequenceDiagram
    participant App
    participant Issuer as Sync server (issuer)
    participant Up as Lichess / Google / GitHub

    App->>Issuer: POST /oauth/link (bearer)
    Issuer-->>App: link_ticket
    App->>Issuer: GET /oauth/authorize (..., link_ticket)
    Issuer-->>Up: the usual upstream leg
    Up-->>Issuer: GET /oauth/callback/{provider}
    alt the login belongs to another account
        Issuer-->>App: confirm page
        App->>Issuer: POST /oauth/link/confirm (merge or cancel)
    end
    Issuer-->>App: redirect_uri?code=...&state=...
    App->>Issuer: POST /oauth/token (code, code_verifier)
    Note over Issuer: attach the login, merge the other account
    Issuer-->>App: access token, ID token, no refresh token
```

- `POST /oauth/link` gives a link ticket to the holder of a valid access token. The ticket is single use and expires after 10 minutes. `GET /oauth/sign-ins` lists the logins of the caller's account.
- The authorize request redeems the ticket. A used, expired or unknown ticket gives the error page. The sign-in then remembers the account it links to.
- At the callback, the issuer records a pending link. A login that no account owns, or that the account already owns, gets its code at once. A login of another account shows a confirm page first. The page names the receiving account and what the other account holds. When the two accounts together are over a cap, the page offers only cancel. Cancel sends `error=access_denied` back to the app.
- Nothing changes before the app redeems the code. A link that a third party starts cannot change an account, because only the app that holds the PKCE verifier can redeem the code.
- When the app redeems the code, [`AccountLinker`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/auth/link/AccountLinker.kt) does everything in one transaction. It merges the other account's synced rows into the receiving account under the usual [conflict rule](#who-wins-a-conflict), moves its published repertoires and its logins, and revokes its refresh tokens. A merge over a cap, a link for another account, an expired link, or a login that changed owner since the callback answers `invalid_grant` and changes nothing.
- The merge deletes the erase cutoffs of both accounts. A device of the receiving account then downloads the merged rows on its next pull.
- The merged account keeps its row, with `merged_into` set. Its access tokens get 401, so its devices refresh, fail, and sign out.
- The token answer of a link has no refresh token. The app keeps the session it linked from and takes only the Lichess token, when the new login is a Lichess login.
- In the app, Settings lists the logins of the account and has a "Link another sign-in" button. [`AccountLinkClient`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/auth/AccountLinkClient.kt) gets the ticket and the list. `AuthProvider.linkSignIn` runs the sign-in with the ticket and never saves the tokens of the answer. On the web, the pending redirect record keeps the purpose `LINK`, so the exchange after the reload keeps the stored session too. A successful link starts a sync, which downloads the merged rows.
- When the server refuses an access token, the sync cycle marks it rejected. The next cycle refreshes it first. A merged account's refresh tokens are revoked, so that refresh fails and the device signs out.

## Data API

The data API gives a player programmatic access to their own synced data over plain HTTPS: a script or a tool can read the training state and the stored lines, and add lines. It uses a personal API key instead of a sign-in, and its caller is not a sync device. [`DataRoutes.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/routes/DataRoutes.kt) holds the routes, and [`DataEnvelopes.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/shared/src/commonMain/kotlin/proj/memorchess/axl/core/dataapi/DataEnvelopes.kt) the bodies.

| Route | Bearer token | What it does |
|---|---|---|
| `GET /v1/me/api-key` | access token | Says when the current key was created. |
| `POST /v1/me/api-key` | access token | Creates a key and returns it once. The previous key stops working. |
| `DELETE /v1/me/api-key` | access token | Revokes the key. |
| `GET /v1/data/progress` | API key | Counts the cards by phase and by repertoire, and lists the hardest cards (`limit`, 20 by default, 100 at most). |
| `GET /v1/data/lines` | API key | Lists the stored lines of each repertoire. |
| `POST /v1/data/lines` | API key | Adds the moves of a PGN to one of the player's own repertoires. |

- A key starts with `mck_`. The server stores only its SHA-256, and an account has at most one. The key opens the data routes and nothing else, and an access token does not open them. Deleting or merging the account deletes its key.
- The server only knows what the devices pushed. A review that a device still holds in its outbox is not in the progress.

### Adding lines

A request names the repertoire, the side the player plays and a PGN from the start position. Without `"mode": "save"`, it only reports what it would do. [`LineAddition`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/dataapi/LineAddition.kt) turns the PGN into sync rows, which the devices then pull like any other change. The rows follow these rules, so an addition never costs the player a review:

- **A live position is never written.** A node row carries the whole card state, so a new row would replace the player's reviews.
- **A position the server has never seen is stamped at the epoch.** A device may have reviewed it without pushing it yet. The [conflict rule](#who-wins-a-conflict) then keeps the device's row.
- **A deleted row comes back** with a stamp just after its tombstone. The position starts again as a new card.
- **A move to remember stays one.** A move the player already holds keeps its marking, with one exception: a move to counter becomes a move to remember when it is the player's own move in the added line.
- **A second answer is a conflict.** When the player already has another move to remember in a position, the whole request is refused and the response lists the conflicts. `"onConflict": "keep_both"` stores the new move beside the other one.
- **An installed repertoire takes no line**, and neither does a repertoire of the other side. The moves get a manual hold and a membership tag, like a [PGN import](repertoires.md#own-repertoires).
- Everything happens in one transaction, under the same caps as a push. The rows name a fresh `originDevice` that is not registered in `sync_device`, because a device that never pulls would hold [tombstone collection](#forgetting-deletions) back.
