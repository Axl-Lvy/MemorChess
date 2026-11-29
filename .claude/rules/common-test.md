---
paths:
  - "**/src/commonTest/**"
---

# commonTest

No commas in backtick test names. Kotlin/Native turns the name into an Objective-C selector and fails `compileTestKotlinIosSimulatorArm64` with "Name contains illegal characters". JVM and wasmJs accept it, so only the iOS CI job breaks.

A UI test whose Composable loads over HTTP in a `LaunchedEffect` hangs on wasm under `runComposeUiTest`: Ktor resumes on `Dispatchers.Default`, and the Compose waits (`waitForIdle`, `awaitIdle`, `waitUntil*`) only pump the test clock, never the JS event loop. Poll with `withContext(Dispatchers.Default) {}` then `awaitIdle()` between checks, as `waitUntilBoardAppears` in `UiTestUtils.kt` does; the `runComposeUiTest` block must take a `suspend` lambda.
