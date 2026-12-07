<h1 align="center">
  <br>
  Anki Chess (🚧in construction🏗️)
  <br>
</h1>

<p align="center">
  <img src="https://media.giphy.com/media/3o7TKtnuHOHHUjR38Y/giphy.gif" width="300" alt="Chess GIF" />
</p>

<p align="center">
  <a href="https://sonarcloud.io/summary/new_code?id=Axl-Lvy_MemorChess">
    <img src="https://sonarcloud.io/api/project_badges/measure?project=Axl-Lvy_MemorChess&metric=alert_status" alt="Quality gate" />
  </a>
  <a href="https://sonarcloud.io/summary/new_code?id=Axl-Lvy_MemorChess">
    <img src="https://sonarcloud.io/api/project_badges/measure?project=Axl-Lvy_MemorChess&metric=code_smells" alt="Code Smells" />
  </a>
  <a href="https://sonarcloud.io/summary/new_code?id=Axl-Lvy_MemorChess">
    <img src="https://sonarcloud.io/api/project_badges/measure?project=Axl-Lvy_MemorChess&metric=coverage" alt="Coverage" />
  </a>
  <a href="https://axl-lvy.github.io/MemorChess/">
    <img src="https://axl-lvy.github.io/MemorChess/badge.svg" alt="Code provenance" />
  </a>
  <a href="https://axl-lvy.github.io/MemorChess/benchmarks/">
    <img src="https://img.shields.io/badge/benchmarks-history-4f7df3" alt="Benchmark history" />
  </a>
  <a href="https://axl-lvy.github.io/MemorChess/docs/">
    <img src="https://img.shields.io/badge/docs-developer-4f7df3" alt="Developer docs" />
  </a>
  <a href="https://github.com/Axl-Lvy/MemorChess/actions/workflows/check.yml">
    <img src="https://gist.githubusercontent.com/Axl-Lvy/69f14a721eba3ba2b1d3b886b1923a8b/raw/badge.svg" alt="Test Results" />
  </a>
</p>

<h4 align="center">A simple application to memorize chess openings.</h4>

---

## 🏆 Motivation: The Anki Chess Story

Once upon a time, I fell in love with learning using Anki. The magic of spaced repetition made memorizing anything
feel like a superpower! But when it came to chess openings, flipping through static flashcards just wasn’t enough.
I wanted to practice my lines on a real chessboard, not just in my head.

So, I set out to build **Anki Chess**: a tool that combines the power of Anki’s algorithm with an interactive chess
interface. Now, you can learn and review chess openings just like you would with Anki—but with real moves, real
boards, and real fun! ♟️✨

---

## 🚀 Features

- Interactive chessboard for practicing openings
- Spaced repetition learning powered by the Anki algorithm
- Track your progress and review tricky lines
- Cross-platform: Feel the power of [Kotlin Multiplatform](https://www.jetbrains.com/kotlin-multiplatform/)
- Download pre-saved books then adjust to your wishes

---

## 📲 Install

The Android app is published as a signed APK on the [latest GitHub release](https://github.com/Axl-Lvy/MemorChess/releases/latest). A new release is built every night when `master` changed. The [release docs](https://axl-lvy.github.io/MemorChess/docs/releases/) explain the version numbering. Once installed, the app checks for new releases at start and offers to download and install them ([details](https://axl-lvy.github.io/MemorChess/docs/releases/#in-app-updates)).

---

## 🏗️ Architecture

MemorChess is a Kotlin Multiplatform client (Android, iOS, desktop, and web) backed by a small
Ktor sync server. Everything works fully offline first, since each client keeps its own local
database, and syncing is an optional layer on top.

```mermaid
flowchart LR
    subgraph Client["Client (Android / iOS / Desktop / Web)"]
        UI["Compose UI"]
        Engine["Chess engine & spaced repetition core"]
        LocalDB[("Room / IndexedDB\nlocal database")]
        UI --> Engine --> LocalDB
    end

    Lichess["Lichess\nopening explorer API"]
    Oidc["Sign-in issuer\n(sync server)"]
    Upstreams["Lichess, Google, GitHub\nsign-in"]
    Server["Sync server (Ktor)\n/v1/sync, /v1/me, /v1/repertoire"]
    Postgres[("Postgres\nsync rows, published repertoires")]

    Client -- "explore moves" --> Lichess
    Client -- "sign in, get a JWT" --> Oidc
    Client -- "JWT authenticated sync" --> Server
    Oidc -- "who is this user" --> Upstreams
    Server --> Postgres
```

- The **client** holds the source of truth locally (Room on Android/desktop/iOS, IndexedDB on
  web) and can be used without any account.
- The **sync server** is also its own OpenID Connect issuer. The user signs in with Lichess,
  Google or GitHub, and the issuer gives the client a JWT that the sync server verifies with its
  own key before it accepts a sync batch. Signing in with Lichess for the opening explorer is a
  separate, optional flow, not for sync.
- The server stores everything in **Postgres**: sync rows, and the published repertoires as move
  lists sharing the same position and move tables. A published version never changes, so its
  moves are served with an immutable cache header.

---

## 🛠️ Setting up environment

To setup the environment, please consult
these [instructions](https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-multiplatform-setup.html).

I personally recommend using [Android Studio](https://developer.android.com/kotlin/multiplatform/setup).

---

## 🤝 Contributing

We love contributions! Please see [CONTRIBUTING.md](CONTRIBUTING.md) for guidelines.

---

## 📜 License

This project is licensed under the GNU General Public License v3.0. See the [LICENSE](LICENSE) file for details.

---
