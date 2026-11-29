---
name: try-live
description: Use when a MemorChess feature is ready for the developer to try in the running desktop app, or when a feature needs dev seed data that the seed lacks.
---

# Try a feature live

1. Run `./gradlew :composeApp:jvmMainClasses` in the worktree and fix any compile error.
2. Give the developer the exact command: `cd <worktree> && ./gradlew :composeApp:devRun`. Mention `-Preseed` to reset the data and `:composeApp:devRunHot` for Compose hot reload.
3. When sync, catalog or publishing is involved, also give `cd <worktree> && ./gradlew :server:devRun` for a second terminal (needs Docker).

## How devRun works

- The launcher lives in `composeApp/src/jvmDevLaunch`, its own JVM compilation that never ships in the main artifact; only the inert `DevLaunchConfig` hook is in `jvmMain`.
- Data lives under the worktree's `composeApp/build/dev-data` and is seeded on first launch by `proj.memorchess.axl.dev.DevSeeder`. Only the Lichess token is mirrored from the normal desktop settings, and the dev client can never reach the production server.
- Restarting `:server:devRun` resets the dev client on its next launch.

## Missing seed data

If the feature needs data the seed lacks, extend `SEED_REPERTOIRES` or `DevSeeder` in the same PR.
