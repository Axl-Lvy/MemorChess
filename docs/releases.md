# Android releases and updates

A nightly workflow publishes a signed release APK as a GitHub release. The release build updates itself from those releases.

## Nightly releases

[`release-android.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/workflows/release-android.yml) runs at 03:00 UTC and on demand. It always releases the head of `master`.

- [`plan_android_release.sh`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/scripts/plan_android_release.sh) stops the run when `master` has no commit since the latest `v*` tag.
- The run fails when a signing secret is missing, so an unsigned APK is never published.
- The run tags the commit `v0.1.N` and attaches `memorchess-0.1.N.apk`. The notes list the merged pull requests ([`.github/release.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/release.yml)).

## Version numbering

| Value | Release build | Local build |
|---|---|---|
| `versionName` | `<prefix>.<N>`, for example `0.1.14` | `<prefix>.0-dev` |
| `versionCode` | `git rev-list --count HEAD` | `1` |

The prefix is `memorchess.versionPrefix` in `gradle.properties`. `N` is the number of existing `v<prefix>.*` tags. To start a new series, change the prefix in a pull request.

## Build types

Each build type has its own application id and OAuth redirect scheme, so all three install side by side.

| Build type | Application id | Redirect URI |
|---|---|---|
| `release` | `proj.memorchess.axl` | `app.memorchess://oauth` |
| `debug` | `proj.memorchess.axl.debug` | `app.memorchess.debug://oauth` |
| `benchmark` | `proj.memorchess.axl.benchmark` | `app.memorchess.benchmark://oauth` |

The sign-in issuer accepts only the redirect URIs in [`ClientRegistry.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/server/src/main/kotlin/proj/memorchess/axl/server/auth/issuer/ClientRegistry.kt). It registers the `release` and `debug` URIs for the `memorchess-android` client. Sign-in does not work in the benchmark build.

## Signing

The release build is signed only when `ANDROID_KEYSTORE_PATH` is set. Without it, `assembleRelease` produces an unsigned APK. The workflow reads four GitHub secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`.

```sh
keytool -genkeypair -v -keystore ~/memorchess-release.jks -alias memorchess \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=MemorChess"
base64 -w0 ~/memorchess-release.jks | gh secret set ANDROID_KEYSTORE_BASE64
gh secret set ANDROID_KEYSTORE_PASSWORD
gh secret set ANDROID_KEY_ALIAS --body memorchess
gh secret set ANDROID_KEY_PASSWORD
```

A PKCS12 keystore uses one password for the keystore and the key. Back up the keystore. Android refuses an update signed with another key.

A phone with the old debug build (package `proj.memorchess.axl`) must uninstall it before the first release APK. The signing keys differ.

## In-app updates

Only a nightly build checks for updates. Its `versionName` has the form `<major>.<minor>.<build>` and the build is not debuggable. Other builds and other platforms never check.

- [`GithubReleaseClient`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/update/GithubReleaseClient.kt) reads the latest GitHub release and its `.apk` asset.
- [`UpdateChecker`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/update/UpdateChecker.kt) compares the numeric parts of the versions.
- The release body becomes the update notes. The client removes the author credits, the "New Contributors" section, and the "Full Changelog" link. The dialog renders the remaining markdown.
- The check at start runs at most once every 6 hours. "Check now" in Settings ignores that limit.
- "Later" hides the dialog for that version only.
- A failed check at start shows nothing. A failed "Check now" or download shows a toast.
- [`AppUpdatePlatform.android.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/androidMain/kotlin/proj/memorchess/axl/core/update/AppUpdatePlatform.android.kt) downloads the APK to `cacheDir/updates/`. It then opens the Android installer through a `FileProvider`. Android always asks the user to confirm.

To test an update, install release `0.1.N`, then run `release-android.yml` by hand after a new commit on `master`.
