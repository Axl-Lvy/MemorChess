# Android releases

A nightly workflow publishes a signed release APK of the Android app as a GitHub release. This page explains when a release happens, how it is numbered, and how the signing key is set up.

## Nightly releases

[`release-android.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/release-android.yml) runs every night at 03:00 UTC, and on demand from the Actions tab. It always releases the head of `master`, even when it is started from another branch.

1. [`plan_android_release.sh`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/scripts/plan_android_release.sh) compares the head of `master` with the commit of the latest `v*` tag. When they are the same, nothing changed since the last release, and the workflow stops there.
2. The workflow fails when one of the four signing secrets is missing, so an unsigned APK is never published.
3. It builds `:androidApp:assembleRelease` with the version passed as Gradle properties and the key decoded into a temporary file.
4. It creates the tag `v0.1.N` on that commit and a release titled `0.1.N (YYYY-MM-DD)` with the asset `memorchess-0.1.N.apk`. The notes list the pull requests merged since the previous tag, grouped by their Conventional Commits label ([`.github/release.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/release.yml)).

## Version numbering

| Value | Release build | Local build |
|---|---|---|
| `versionName` | `<prefix>.<N>`, for example `0.1.14` | `<prefix>.0-dev` |
| `versionCode` | `git rev-list --count HEAD` | `1` |

- The prefix is `memorchess.versionPrefix` in `gradle.properties`.
- `N` is the number of tags `v<prefix>.*` that already exist, so the first release of a prefix is `<prefix>.0`.
- The workflow passes `-Pmemorchess.versionName` and `-Pmemorchess.versionCode` to Gradle. Pass the same properties to reproduce a release build locally.

To start a new series, change `memorchess.versionPrefix` in a pull request. The next nightly release is `<new prefix>.0`. `versionCode` keeps growing, so the update installs over the previous one.

## Build types

Each build type has its own application id and OAuth redirect scheme, so all three install side by side on one phone.

| Build type | Application id | Redirect URI | Label |
|---|---|---|---|
| `release` | `proj.memorchess.axl` | `app.memorchess://oauth` | MemorChess |
| `debug` | `proj.memorchess.axl.debug` | `app.memorchess.debug://oauth` | MemorChess debug |
| `benchmark` | `proj.memorchess.axl.benchmark` | `app.memorchess.benchmark://oauth` | MemorChess |

The scheme is a manifest placeholder set per build type in `androidApp/build.gradle.kts`. The app derives the matching redirect URI from its package name at runtime, because `composeApp` has no build types. Logto accepts only registered redirect URIs, so `app.memorchess://oauth` and `app.memorchess.debug://oauth` must both be registered on the Logto Android application for sync sign-in. Sign-in is not supported in the benchmark build.

## Signing secrets

The release build is signed only when `ANDROID_KEYSTORE_PATH` is set. Without it, `assembleRelease` still succeeds and produces `androidApp-release-unsigned.apk`. The repository never contains the keystore or its passwords.

| GitHub secret | Content |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | The keystore file, base64 encoded on one line |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore password |
| `ANDROID_KEY_ALIAS` | The key alias, `memorchess` in the commands below |
| `ANDROID_KEY_PASSWORD` | The key password |

Create the keystore once, outside the repository. `keytool` prompts for the password, so it stays out of the shell history. A PKCS12 keystore (the default since JDK 9) uses the keystore password for the key too, so `ANDROID_KEY_PASSWORD` is the same value as `ANDROID_KEYSTORE_PASSWORD`.

```sh
keytool -genkeypair -v \
  -keystore ~/memorchess-release.jks \
  -alias memorchess \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=MemorChess"
base64 -w0 ~/memorchess-release.jks > ~/memorchess-release.jks.b64
```

Then add the four secrets to the repository. `gh secret set` prompts for the value when it is not piped in.

```sh
gh secret set ANDROID_KEYSTORE_BASE64 < ~/memorchess-release.jks.b64
gh secret set ANDROID_KEYSTORE_PASSWORD
gh secret set ANDROID_KEY_ALIAS --body memorchess
gh secret set ANDROID_KEY_PASSWORD
rm ~/memorchess-release.jks.b64
```

Keep a backup of `~/memorchess-release.jks` and its password. Android refuses an update signed with another key, so losing the key means every phone has to uninstall the app before it can install the next release.

## First install on a phone

A phone that runs the old debug build (package `proj.memorchess.axl`, signed with the debug key) cannot update it to a release APK, because the signing keys differ. Sync or export the repertoire first, uninstall the old app once, then install the first release APK from the GitHub release page. Debug builds install as the separate app `proj.memorchess.axl.debug`.
