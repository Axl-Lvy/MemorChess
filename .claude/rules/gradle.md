---
paths:
  - "**/*.gradle.kts"
  - "gradle/**"
---

# Gradle

- `composeApp`'s Android target uses `com.android.kotlin.multiplatform.library`: configure it in `kotlin.androidLibrary {}`, there is no `android {}` block.
- A new module that runs Testcontainers sets `systemProperty("api.version", System.getenv("DOCKER_API_VERSION") ?: "1.40")` on each task that starts containers, as `server/build.gradle.kts` does. Without it every container test fails with "no valid Docker environment".
- Adding `wasmJs` to a module fails the first build on `:kotlinWasmStoreYarnLock`. Run `./gradlew kotlinWasmUpgradeYarnLock` once, then rebuild.
