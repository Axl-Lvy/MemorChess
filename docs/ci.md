# CI

MemorChess runs its CI on GitHub Actions. One workflow, `Check code`, decides whether a pull request can merge. The other workflows deploy the server and the site, run benchmarks, and keep pull requests moving. This page explains what each workflow does, when it runs, and how `Check code` picks which jobs to run.

## Workflows

| Workflow | File | Runs on | What it does |
|---|---|---|---|
| Check code | [`check.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/check.yml) | Pull request, every night | Formats, tests and analyzes the code. Its last job, `All checks passed`, is the only required check. |
| PR Conventional Commit Validation | [`pr_name_check.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/pr_name_check.yml) | Pull request | Fails when the pull request title does not follow Conventional Commits. |
| PR benchmarks | [`benchmark-pr.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/benchmark-pr.yml) | Pull request, opt-in | Runs the benchmarks and comments a comparison with master. |
| Owner Auto Approve | [`owner_auto_approve.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/owner_auto_approve.yml) | Pull request opened by the owner | Gives the code-owner approval to the owner's own pull requests. |
| Auto Update Pull Requests | [`auto_update_prs.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/auto_update_prs.yml) | Push to master, auto-merge enabled | Merges master into the pull requests that have auto-merge enabled. |
| Deploy server | [`deploy.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/deploy.yml) | Push to master, Docker changes in a pull request | Tests the server, publishes its Docker image and starts the production deploy. |
| Release Android | [`release-android.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/release-android.yml) | Every night, manual | Publishes a signed release APK on GitHub Releases when master has new commits. [Android releases and updates](releases.md) explains the numbering and the signing secrets. |
| GitHub Pages | [`pages.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/pages.yml) | Push to master | Publishes the site that [`pages-build.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/pages-build.yml) builds, including these docs. |
| Performance benchmarks | [`benchmark.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/benchmark.yml) | Every night, manual | Runs the benchmarks on master and records the result as a baseline. |
| Catalog canary | [`catalog-canary.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/catalog-canary.yml) | Every night, manual | Checks that the production repertoire catalog still downloads and parses. |

`pages-build.yml` and [`benchmark-run.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/benchmark-run.yml) are reusable workflows. They do not start on their own. Other workflows call them, so a pull request and master build the site and measure the benchmarks the same way.

## Check code

Most pull requests change only shared Kotlin code. Running the Android emulator, the browser tests and the iOS simulator for such a change costs minutes and finds nothing. So `Check code` sorts every run into one of three tiers, and each tier runs a different set of jobs.

| Tier | When | Jobs | Typical time |
|---|---|---|---|
| noop | No code or build file changed, for example a README or a docs page. | Only `detect` and `All checks passed`. | Under 1 min |
| cheap | Code changed, but no platform source set and no build file. | Format check, JVM tests, a compile of the Android, wasm and benchmark targets, Sonar, test report. | About 5 min |
| full | A platform source set or a build file changed. | Everything in cheap, plus Android, wasm and iOS tests, a benchmark compile and a separate Sonar job. | About 15 min |

### Picking the tier

The `detect` job picks the tier. It first looks for an override:

1. The nightly run is always full.
2. `[skip-tests]` in the pull request title forces noop. Agent branches (`agent/*`) cannot use it.
3. A ticked `Force running tests` box in the pull request description forces full. The box comes from the [pull request template](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/pull_request_template.md). Renovate ticks it in every pull request it opens.

Without an override, `detect` matches the changed files against path filters:

- A change under `androidApp`, `androidMain`, `iosMain`, `wasmJsMain`, `nonJsMain` or `debugMain` gives full. So does a change to an `AndroidManifest.xml`, a `*.gradle.kts`, the version catalog, the Gradle wrapper or `check.yml` itself.
- Otherwise, a change to a `.kt`, `.kts`, `.java`, `.toml`, `.xml` or `.properties` file gives cheap. So does a change to an exported Room schema under `composeApp/schemas/`, the `Dockerfile` or `deploy.yml`.
- Otherwise, the tier is noop.

The workflow also runs on the `edited` event. Ticking the box or editing the title therefore changes the tier without a new commit.

### Jobs

```mermaid
flowchart LR
    detect["detect"]
    subgraph gates["Own path gates"]
        translations["translations-check"]
        pages["pages-build"]
    end
    subgraph both["cheap and full"]
        format["format-check"]
        jvm["jvm-tests"]
    end
    subgraph cheap["cheap only"]
        multiplat["compile-multiplat"]
        sonarInline["Sonar<br/>(a step of jvm-tests)"]
    end
    subgraph full["full only"]
        android["android-tests"]
        wasm["wasm-tests"]
        ios["ios-tests"]
        bench["compile-benchmark"]
        sonar["sonar-analysis<br/>(Sonar with Android coverage)"]
    end
    publish["publish-test-results"]
    status["All checks passed"]

    detect --> gates
    detect --> both
    detect --> cheap
    detect --> full
    jvm --> publish
    android --> publish
    wasm --> publish
    ios --> publish
    jvm -.-> sonarInline
    jvm --> sonar
    android --> sonar
    gates --> status
    both --> status
    cheap --> status
    full --> status
    publish --> status
```

| Job | Tier | What it runs |
|---|---|---|
| `format-check` | cheap, full | `./gradlew ktfmtCheck` |
| `jvm-tests` | cheap, full | First `./gradlew resolveAllDependencies`, which fills the Gradle cache for the other jobs. Then the JVM tests of `composeApp` and `shared`, the server tests and the `e2e` tests, with Kover coverage. It fails if the build changed or added a Room schema JSON under `composeApp/schemas/` that is not committed. On the cheap tier, it also runs Sonar. |
| `compile-multiplat` | cheap | A compile of Android and wasm, to catch an `expect`/`actual` break, and an assemble of the two benchmark modules. |
| `compile-benchmark` | full | An assemble of the two benchmark modules. No other full-tier job builds them. |
| `android-tests` | full | `:androidApp:connectedCheck` on one API 30 emulator. |
| `wasm-tests` | full | `:composeApp:wasmJsTest` in a browser. |
| `ios-tests` | full | `:composeApp:iosSimulatorArm64Test` on a macOS 26 runner with Xcode 26. |
| `sonar-analysis` | full | Sonar with the JVM Kover report and the Android JaCoCo report together. |
| `publish-test-results` | cheap, full | Collects the JUnit files of every test job into one `Test Results` check and a pull request comment. |
| `translations-check` | own gate | Checks that every locale has the same resource keys, in the same order, as `values/`. |
| `pages-build` | own gate | Builds the GitHub Pages site, these docs included, with `zensical build --strict`. A broken link fails the pull request. |

`translations-check` and `pages-build` do not follow the tier. They run when their own files change: the string resources for one, and `docs/`, `mkdocs.yml` and the site scripts for the other. A forced full run includes them, and a forced noop skips them.

### The required check

Branch protection requires only `All checks passed`. This job reads the result of every other job and checks the set that the tier needs. A job that the tier does not need can be skipped. A job that the tier needs must succeed. So the required check stays the same whatever jobs a tier runs.

### The Gradle cache

Every job restores the same `gradle-dependencies-v2-<hash>` cache entry. GitHub never overwrites an entry, so the first job that saves it decides what it holds. `jvm-tests` is the only job that writes it, and every other Gradle job on a Linux runner sets `cache-read-only: true`. This includes the server tests of `deploy.yml`. A job that wrote a partial entry first would hide the artifacts of the others.

The JVM tests do not resolve every artifact. The ktfmt classpath and the Android classpaths, for example, are not part of them. So `jvm-tests` runs `./gradlew resolveAllDependencies` before the tests, so that a failing test cannot leave a partial entry behind. This task resolves every resolvable configuration of every project and downloads its external artifacts. Without it, `format-check` and `android-tests` download those artifacts from Maven Central on every run. One `429 Too Many Requests` answer then fails the whole job, because Gradle disables the repository for the rest of the build.

The task fails when one configuration does not resolve, so a `429` stops the job before it saves a partial entry. It does not cover the Node, Yarn and npm downloads of the wasm job. The task does not use the configuration cache. A pull request that changes a dependency version still needs the new artifacts from Maven Central, because the cache entry of master does not hold them yet. A red job with a `429` in its log is the signal for that case. Rerun the job.

The `ios-tests` job runs on macOS and keeps its own cache. Only the nightly run writes it.

### Accepted gaps

The cheap tier compiles Android and wasm, but it does not run their tests. A change in `commonMain` that breaks only the Android, browser or iOS behavior can therefore reach master. The nightly full run finds it within a day. This gap is a deliberate trade for a fast cheap tier.

## Secrets and agent branches

The agent pipeline opens pull requests from `agent/*` branches with code that an agent wrote. CI treats that code as untrusted:

- `jvm-tests` gets no `LICHESS_API_TOKEN`, so the live Lichess test skips itself.
- No Sonar job runs, and `All checks passed` expects `sonar-analysis` to be skipped.
- `[skip-tests]` has no effect, because the agent writes the title.
- PR benchmarks never run, because `benchmark-run.yml` inherits every secret.
- Owner Auto Approve and Auto Update Pull Requests ignore agent branches.

Owner Auto Approve uses `pull_request_target`. GitHub runs that workflow from the master copy of the file and never runs pull request code in it. Its approver token lives in the `owner-approval` environment, which only master can use.

GitHub blocks `pull_request_target` on public repositories by default. A repository Actions policy, "Allow pull_request_target for Owner Auto Approve", lifts that block for `owner_auto_approve.yml` only. The policy lists only `pull_request_target`, and its event list is an allowlist. Do not widen the policy to other workflows, because it will then block their `push`, `schedule` and `pull_request` runs. Without the policy, Owner Auto Approve stops with `startup_failure` and the owner's pull requests get no approval.

## On master

A merge to master starts three workflows:

- GitHub Pages builds the site and publishes it. The site holds the code provenance report at the root, the benchmark history under `benchmarks/` and these docs under `docs/`.
- Deploy server runs `:server:test`, builds the server Docker image and pushes it to `ghcr.io/axl-lvy/memorchess-server` with the `latest` tag and the short commit SHA. It then calls the deploy webhook of the production machine. A pull request that changes the `Dockerfile`, `.dockerignore` or `deploy.yml` only builds the image, without a push.
- Auto Update Pull Requests merges master into every pull request with auto-merge enabled, except Renovate and agent pull requests. The head of such a branch can therefore move without anyone pushing to it.

`Check code` uses `cancel-in-progress` for each branch. A new push, or a rerun of an old run, cancels the run in progress. Before you rerun a job, check that the run is for the current head of the branch.

## Every night

| Time (UTC) | Workflow | What it does |
|---|---|---|
| 00:00 | Check code | Runs the full tier on master. It updates the test badge in a Gist. It is also the only run that writes the iOS Gradle cache and the Kotlin/Native toolchain cache. |
| 03:00 | Performance benchmarks | Runs the macro and micro benchmarks and commits a summary to the `benchmark-data` branch. |
| 03:00 | Release Android | Publishes a signed release APK when master has commits since the last release tag. It skips the run when the master head already has a tag. |
| 03:00 | Catalog canary | Runs `TestRepertoireCatalogIntegration` against the production catalog. It fails if the test skips. |

The catalog canary is a separate workflow so that a production outage never fails a pull request.

## Benchmarks

Benchmark numbers on shared CI machines are only good for comparisons. The nightly run records each master result on the `benchmark-data` branch. To compare a pull request, tick `Run benchmarks` in its description. PR benchmarks then runs the same `benchmark-run.yml` and posts one comment that compares the result with the last 10 master baselines. The comment is advice only. It never blocks a merge. The [`benchmark/macro`](https://github.com/Axl-Lvy/MemorChess/tree/master/benchmark/macro) and [`benchmark/micro`](https://github.com/Axl-Lvy/MemorChess/tree/master/benchmark/micro) READMEs explain the benchmarks themselves.

## Dependency updates

Renovate opens dependency pull requests before 6 am (Paris time) every Monday, at most 5 at a time. Minor and patch updates of Gradle dependencies and GitHub Actions merge on their own after a release age of 3 days. Some dependencies are held below a version. Each hold is a `packageRules` entry in [`renovate.json`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/renovate.json), and its `description` says why. A missing Renovate pull request does not mean that a dependency is current. Read `renovate.json` first.

## Known failures

- A job can fail before any test runs with `Received status code 429 from server: Too Many Requests` from Maven Central. This happens when a pull request changes a dependency version that the Gradle cache does not hold yet (see [The Gradle cache](#the-gradle-cache)). Rerun the job.
- `ios-tests` can fail when no macOS runner is free. If the log shows that no test ran, rerun the job.
