# In-app updates

A release build on Android updates itself from GitHub Releases. At start, the app looks for a newer release, shows its notes, downloads the APK, and opens the Android installer. Android always asks the user to confirm the install. Desktop, iOS, and the web app never update themselves.

## Which builds check

Only a nightly release takes part: its `versionName` is exactly `<major>.<minor>.<build>` (for example `0.1.14`, see [Android releases](releases.md#version-numbering)) and the build is not debuggable. A debug build ends in `-debug` and is debuggable, and a local or benchmark build ends in `-dev`, so none of them checks. On every other platform [`NoAppUpdatePlatform`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/update/AppUpdatePlatform.kt) reports no installed version, which turns the feature off.

## The check

[`GithubReleaseClient`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/update/GithubReleaseClient.kt) reads `https://api.github.com/repos/Axl-Lvy/MemorChess/releases/latest` without authentication. It takes the release tag (`v0.1.N`) as the version and the asset whose name ends in `.apk` as the download. A release without an APK asset counts as no release.

The release body becomes the notes. GitHub generates that body from [`.github/release.yml`](https://github.com/Axl-Lvy/MemorChess/blob/master/.github/release.yml) as markdown for developers. The client removes the HTML comment, the `by @author in <pull request URL>` credit of each line, the "New Contributors" section, and the "Full Changelog" link. The update dialog renders the remaining markdown with [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) in the Kinetic text styles.

[`UpdateChecker`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/update/UpdateChecker.kt) compares versions by their numeric parts, so `0.1.10` is newer than `0.1.9` and `0.2.0` is newer than `0.1.99`.

- The check at start sends at most one request every 6 hours. The time of the last successful check is stored in the settings under `update.lastCheck`, and the release it found under `update.release.*`. A start within those 6 hours answers from the stored release, so a known update still shows. A failed request does not start the 6 hours.
- "Check now" in Settings > About ignores that limit.
- "Later" stores the release version under `update.dismissedVersion`. The dialog stays hidden for that version and comes back for a newer one. Settings still offers the dismissed version.

## Failures

A network error, a GitHub `403` (rate limit) or `404` (no release yet), or a malformed response is logged with Kermit. The check at start then shows nothing. "Check now" shows a toast, because the user asked for it. A failed download also shows a toast and offers the release again, so the user can retry.

## Download and install

[`AppUpdateController`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/update/AppUpdateController.kt) drives the dialog and the Settings row. On Android, [`AppUpdatePlatform.android.kt`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/androidMain/kotlin/proj/memorchess/axl/core/update/AppUpdatePlatform.android.kt) does the rest:

1. When the app may not install packages, "Download" opens the system "Install unknown apps" setting instead.
2. It clears `cacheDir/updates/`, then streams the APK into `memorchess-<version>.apk.part` with [`downloadApk`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/update/ApkDownload.kt), reporting progress from the `Content-Length` header. A body shorter or longer than that header fails. The finished file is renamed to `memorchess-<version>.apk`.
3. It opens the installer with `ACTION_VIEW` on a `FileProvider` URI with the authority `<applicationId>.updates`.

After the download, the dialog offers the release again. Android blocks the installer when the app went to the background during the download, so the user can tap "Download" once more. A complete `memorchess-<version>.apk`, whose size matches the release asset, then opens the installer without a new download.

The `composeApp` Android manifest declares the `REQUEST_INSTALL_PACKAGES` permission and that `FileProvider`. Its paths are in `res/xml/update_paths.xml`.

## Testing an update on a phone

Install release `0.1.N` on the phone. Publish `0.1.N+1` by running [`release-android.yml`](releases.md#nightly-releases) by hand after a new commit on `master`. Start the app and follow the dialog to the installer.
