# CLAUDE.md

MemorChess is a Kotlin Multiplatform app for memorizing chess openings with spaced repetition. Targets Android, iOS, JVM desktop, and wasmJs.

<!-- Area-specific rules live in .claude/rules/ and load only when Claude touches a matching file. Procedures live in .claude/skills/. Force-push denial and the pre-commit format check live in .claude/settings.json. -->

## Commands

```sh
./gradlew ktfmtFormat                                                                   # format (ktfmt, Google style); CI fails on ktfmtCheck
./gradlew jvmTest                                                                       # composeApp + shared tests
./gradlew :composeApp:jvmTest --tests "proj.memorchess.axl.core.engine.graph.TestCache" # one class
./gradlew :composeApp:wasmJsTest --no-configuration-cache                                # wasm UI tests
./gradlew :server:test                                                                  # needs Docker
./gradlew :e2e:test                                                                     # client against a real server, needs Docker
./gradlew :androidApp:connectedCheck                                                    # Android instrumented tests
./gradlew :composeApp:jvmRun                                                            # run desktop
./gradlew :composeApp:devRun                                                            # desktop on this worktree's seeded dev data (-Preseed to reset)
./gradlew :composeApp:devRunHot                                                         # same, with Compose hot reload
./gradlew :server:devRun                                                                # local sync server the dev client is signed in to, needs Docker
uvx --with-requirements docs/requirements.txt zensical serve                            # preview the developer docs
```

- When a feature is ready to try in the running app, use the `try-live` skill.
- Read the `benchmark/macro` and `benchmark/micro` READMEs before running benchmarks.

## Modules

- `shared` is pure KMP (no Compose, no Room) and also used by `:server`; most of `engine/` and the PGN parser live there under the same package names as in `composeApp`. `internal` does not cross module boundaries, so anything `composeApp` uses from `shared` must be `public`.
- `androidApp` build types install side by side: release `proj.memorchess.axl`, debug `proj.memorchess.axl.debug`, benchmark `proj.memorchess.axl.benchmark`, each with its own OAuth redirect scheme (a new scheme needs a Logto redirect URI). Release signing, version numbering, and in-app updates are in `docs/releases.md`.
- The Gradle wrapper is held below 9.7.0. Read `docs/adr/0002-toolchain-version-holds.md` before touching that pin.

## Code

- **Comments**: prefer names and small functions that make a comment unnecessary. Every public declaration gets a one or two line KDoc saying what it does, not how; `@param`/`@return` only when they add something the name does not. Inline comments only for a non-obvious why (an invariant, a workaround). No history, issue, PR, or mockup references, no section dividers, no list of callers.
- **Types**: a domain concept gets its own type (`@JvmInline value class`, enum, sealed type) rather than a raw `String`/`Int`/`Long`/`Double`/`Boolean`, including in wire DTOs and server routes. Ids, positions, moves, tokens, revisions, and durations (`kotlin.time.Duration`, `Instant`) are never bare primitives; a tri-state is an enum, not a `Boolean?`, and the side to move is a `Player`, not a Boolean.
  - Validate once, at the boundary: a type whose values are constrained (e.g. a canonical UUID) has a `parse` factory, and every route or decoder goes through it.
  - `@Serializable` value classes encode as their bare value, so they are safe on the wire. Enums on the wire carry `@SerialName` values matching the existing strings; decoding a value that may grow (e.g. `CardPhase`) falls back to a default instead of throwing.
  - OAuth access and refresh tokens get their own type with a redacted `toString()`, so a data class holding one cannot log it.
  - Not worth a type: values used inside one algorithm (FSRS `stability`/`difficulty`), UI ratios, plain counts and depths.
- **Visibility**: work down the ladder (`private` → `internal` → `public`). A data class with a restricted constructor needs `@ConsistentCopyVisibility`.
- **Database**: Room schemas change only through migrations (see `docs/database.md`). IndexedDB changes freely without migrations. Server schema changes are new Flyway scripts.
- **Developer docs**: a change to a schema, sync, scheduling, or graph invariant updates the matching page in `docs/` in the same PR, and so does moving or renaming a file a page links to.
- **Credentials**: a test or tool that needs one (e.g. `LICHESS_API_TOKEN`) reads it with `System.getenv` and skips when it is unset; CI injects it from the GitHub Actions secret of the same name. Nothing in the repo generates or stores credentials.

## Tests

- Kotest assertions, no mocking. Arrange/act/assert sections are separated by blank lines, without `// Arrange` markers.
- Never add `public`/`internal` members only for tests; test through the public API.
- Arithmetic/formatting on external data is tested at `0`, the lowest non-zero value, both sides of every boundary, and a large value. A new state, branch, or sealed subclass needs a propagation test through every consumer in the same PR.

## CI

- `check.yml` picks a tier from the changed paths. The cheap tier (only commonMain, jvmMain, or tests changed) skips the wasm tests, so a wasm-only break can reach master. That gap is accepted: do not propose closing it.
- `TestStockfishEvaluator.evaluateProducesScoreAndBestMove` can time out on wasm CI while it downloads Stockfish (#445). If only that test fails and the later Stockfish tests pass, re-run the job instead of debugging the PR.
- Before `gh run rerun`, check that the run's `headSha` is the branch head (`gh run list --branch <branch> --workflow "Check code"`). A rerun joins the `cancel-in-progress` group and cancels the run for the current head, and an auto-update bot merges master into PR branches that have auto-merge enabled, so the head moves on its own.
- The owner's PRs get their code-owner approval from `owner_auto_approve.yml` when the PR is opened, and approvals survive later pushes. If one is missing, close and reopen the PR. Anything opened as the owner is auto-approved, so agent-pipeline (`agent/*`) work never uses the owner's identity.

## Mockups

- **Never draw a mockup inline in the CLI**: no ASCII layouts, no `AskUserQuestion` previews of UI. Every mockup or visual comparison is a real page the user opens in the browser.
- A small mockup is a local HTML file opened in the browser; anything larger is a published Artifact.

## Git

- Develop in a dedicated worktree, never the main checkout (`using-git-worktrees` skill).
- PR titles follow Conventional Commits (`feat(module): ...`); PR bodies use `.github/pull_request_template.md`.
- A fix unrelated to the PR's purpose (e.g. a broken test found on a Renovate branch) gets its own PR.
- Never force-push or rewrite pushed history. Add commits on top, and ask first if a force push seems necessary.
