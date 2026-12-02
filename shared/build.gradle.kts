import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.androidKmpLibrary)
  alias(libs.plugins.kotlinX.serialization.plugin)
  alias(libs.plugins.ktfmt)
  alias(libs.plugins.kover)
}

kotlin {
  androidLibrary {
    namespace = "proj.memorchess.axl.shared"
    compileSdk {
      version =
        release(libs.versions.android.compileSdk.get().toInt()) {
          minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }
    minSdk = libs.versions.android.minSdk.get().toInt()
    compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
  }

  jvm()

  iosArm64()
  iosSimulatorArm64()

  @OptIn(ExperimentalWasmDsl::class) wasmJs { browser() }

  sourceSets {
    commonMain.dependencies {
      // api, not implementation: GameEngine exposes chess-core types in its signatures.
      api(libs.chess.core)
      implementation(libs.kermit.logging)
      implementation(libs.kotlinx.serialization.json)
    }

    commonTest.dependencies {
      implementation(libs.kotlin.test)
      implementation(libs.kotest.assertions)
      implementation(projects.testPositions)
    }

    sourceSets.all { languageSettings.optIn("kotlin.time.ExperimentalTime") }
    sourceSets
      .matching { it.name.endsWith("Test") }
      .all { languageSettings.optIn("proj.memorchess.axl.core.data.UncheckedPositionKey") }
  }
}

ktfmt { googleStyle() }

// Must match composeApp's engine: Kover refuses to merge reports produced by different engines.
kover { useJacoco("0.8.14") }
