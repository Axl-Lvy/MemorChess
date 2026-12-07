import com.ncorti.ktfmt.gradle.tasks.KtfmtBaseTask
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import org.jetbrains.compose.reload.gradle.ComposeHotRun
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpack
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig

plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.androidKmpLibrary)
  alias(libs.plugins.composeMultiplatform)
  alias(libs.plugins.composeCompiler)
  alias(libs.plugins.kotlinX.serialization.plugin)
  alias(libs.plugins.ktfmt)
  alias(libs.plugins.room)
  alias(libs.plugins.ksp)
  alias(libs.plugins.composeHotReload)
  alias(libs.plugins.kover)
  id("jacoco")
}

jacoco { toolVersion = "0.8.16" }

composeCompiler {
  stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

kotlin {
  // Android configuration
  androidLibrary {
    namespace = "proj.memorchess.axl.library"
    compileSdk {
      version =
        release(libs.versions.android.compileSdk.get().toInt()) {
          minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }
    minSdk = libs.versions.android.minSdk.get().toInt()
    compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
    // Package Compose Multiplatform resources into the AAR (CMP-9547). Without this the
    // resources are missing from the final APK and the app crashes at runtime.
    androidResources.enable = true
  }

  // JVM/Desktop configuration
  jvm {
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    mainRun { mainClass.set("proj.memorchess.axl.MainKt") }
    // Dev-only launcher (devRun): its own compilation, so none of it is in the main artifact.
    // Associated with main to use internal APIs, and the tests are associated with it in turn.
    val main = compilations.getByName("main")
    val devLaunch = compilations.create("devLaunch") { associateWith(main) }
    compilations.getByName("test").associateWith(devLaunch)
  }

  // iOS configuration
  listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
    iosTarget.binaries.framework {
      baseName = "ComposeApp"
      isStatic = true
    }
  }

  // WebAssembly configuration
  @OptIn(ExperimentalWasmDsl::class)
  wasmJs {
    outputModuleName = "composeApp"
    browser {
      commonWebpackConfig {
        outputFileName = "composeApp.js"
        devServer =
          (devServer ?: KotlinWebpackConfig.DevServer()).apply {
            // Serve sources to debug inside browser
            static(project.rootDir.path)
            static(project.projectDir.path)
            open = false
          }
      }
      testTask { useKarma { useFirefoxHeadless() } }
    }
    binaries.executable()
  }

  // Hierarchy template configuration. withAndroidTarget() only matches the legacy
  // KotlinAndroidTarget, so the new AGP provided androidLibrary target is matched by
  // platform type instead.
  @OptIn(ExperimentalKotlinGradlePluginApi::class)
  applyDefaultHierarchyTemplate {
    common {
      group("debug") {
        withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
        withJvm()
      }
      group("nonJs") {
        withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
        withJvm()
        group("ios") { withIos() }
      }
    }
  }

  // Source sets configuration
  sourceSets {
    commonMain.dependencies {
      // Code shared with the server: chess engine core, PositionKey, PGN parsing.
      // api, not implementation: these types appear in composeApp's own public signatures
      // (TreeStore returns PositionKey), so androidApp and the test source sets need them
      // transitively.
      api(projects.shared)

      // Compose dependencies
      implementation(libs.compose.runtime)
      implementation(libs.compose.foundation)
      implementation(libs.compose.material3)
      implementation(libs.compose.ui)
      implementation(libs.compose.components.resources)
      implementation(libs.compose.components.ui.tooling.preview)

      // Lifecycle dependencies
      implementation(libs.androidx.lifecycle.viewmodel)
      implementation(libs.androidx.lifecycle.runtime.compose)

      // Kotlin extensions
      implementation(libs.kotlinx.datetime)
      implementation(libs.kotlinx.serialization.json)

      // Navigation and UI
      implementation(libs.navigation.compose)
      implementation(libs.material.icons)
      implementation(libs.xfeather.z)
      implementation(libs.material3.adaptive)
      implementation(libs.markdown.renderer.m3)

      // Chess engine
      implementation(libs.chess.core)
      implementation(libs.stockfish.multiplatform)

      // File picker
      implementation(libs.filekit.dialogs.compose)

      // Utilities
      implementation(libs.multiplatform.settings)
      implementation(libs.kermit.logging)

      // Dependency injection
      implementation(libs.koin.core)
      implementation(libs.koin.compose)
      implementation(libs.koin.compose.viewmodel)
      implementation(libs.koin.compose.viewmodel.navigation)

      // Networking
      implementation(libs.ktor.client.core)
      implementation(libs.ktor.client.content.negotiation)
      implementation(libs.ktor.serialization.kotlinx.json)
    }

    // Debug source set configuration
    val debugMain by getting {
      dependencies {
        // Hot Preview
        implementation(libs.hotpreview)
      }
    }

    @SuppressWarnings("unused")
    val nonJsMain by getting {
      dependencies {
        implementation(libs.androidx.room.runtime)
        implementation(libs.sqlite.bundled)
      }
      configurations.named("nonJsMainImplementation") {
        exclude(group = "org.jetbrains", module = "annotations")
      }
    }

    androidMain.dependencies {
      implementation(libs.compose.ui.tooling.preview)
      implementation(libs.androidx.activity.compose)
      implementation(libs.androidx.material3.android)
      implementation(libs.androidx.browser)
      implementation(libs.ktor.client.cio)
    }

    jvmMain.dependencies {
      implementation(compose.desktop.currentOs)
      implementation(libs.slf4j.api)
      implementation(libs.ktor.client.cio)
    }

    iosMain.dependencies { implementation(libs.ktor.client.darwin) }

    wasmJsMain.dependencies {
      implementation(libs.indexeddb)
      implementation(libs.ktor.client.js)
      // Satisfies the tslib@2 peer dependency declared by memfs (via webpack-dev-server),
      // which yarn otherwise reports as unmet on every install.
      implementation(devNpm("tslib", "2.8.1"))
    }

    commonTest.dependencies {
      implementation(libs.kotlin.test)
      implementation(libs.compose.ui.test)
      implementation(libs.kotest.assertions)
      implementation(libs.ktor.client.mock)
      implementation(projects.testPositions)
    }

    jvmTest.dependencies { implementation(libs.androidx.room.testing) }

    sourceSets.all {
      languageSettings.optIn("kotlin.uuid.ExperimentalUuidApi")
      languageSettings.optIn("kotlin.time.ExperimentalTime")
    }
  }

  compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
}

// Code formatting configuration
ktfmt { googleStyle() }

tasks.withType<KtfmtBaseTask> { exclude("**/generated/**") }

// Room database configuration
room { schemaDirectory("$projectDir/schemas") }

dependencies {
  // KSP processors for Room on different platforms
  add("kspAndroid", libs.androidx.room.compiler)
  add("kspIosSimulatorArm64", libs.androidx.room.compiler)
  add("kspIosArm64", libs.androidx.room.compiler)
  add("kspJvm", libs.androidx.room.compiler)

  // Pull :shared into this module's Kover report. Most of the chess engine is exercised
  // through composeApp's tests, and Kover only reports classes of the projects listed here,
  // so without this the engine reads as uncovered.
  kover(project(":shared"))
}

tasks.withType<ComposeHotRun>().configureEach { mainClass = "proj.memorchess.axl.MainKt" }

// Disable the jacoco plugin agent on JVM tests — Kover attaches its own JaCoCo agent via
// useJacoco(), and two JaCoCo agents on the same JVM crash at class definition time.
tasks.named<Test>("jvmTest") { extensions.configure<JacocoTaskExtension> { isEnabled = false } }

// Skiko loads its native library through java.lang.System::load, which JDK 24+ flags as
// restricted and will block by default in a future release.
tasks.withType<Test>().configureEach { jvmArgs("--enable-native-access=ALL-UNNAMED") }

// The lite engine the engine tests install from: local files, so no test downloads at test time.
val stockfishTestFiles: Configuration by configurations.creating {
  isCanBeConsumed = false
  isTransitive = false
}

dependencies {
  stockfishTestFiles("stockfish-networks:nn-37f18f62d772:sf18@nnue")
  stockfishTestFiles("stockfish-web:stockfish-18-lite:18.0.5@js")
  stockfishTestFiles("stockfish-web:stockfish-18-lite:18.0.5@wasm")
}

val stockfishTestFilesRoot = layout.buildDirectory.dir("stockfish-test-files")

val syncStockfishTestFiles by
  tasks.registering(Sync::class) {
    from(stockfishTestFiles)
    into(stockfishTestFilesRoot.map { it.dir("stockfish-test") })
    // Gradle names a resolved file <artifact>-<version>.<ext>; the engine needs the bare name.
    rename("(.+)-(sf18|18\\.0\\.5)\\.(nnue|js|wasm)", "$1.$3")
  }

kotlin.sourceSets.named("wasmJsTest") {
  resources.srcDir(files(stockfishTestFilesRoot).builtBy(syncStockfishTestFiles))
}

// Tests install the engine into build/, never into the developer's home folder.
tasks.withType<Test>().configureEach {
  dependsOn(syncStockfishTestFiles)
  systemProperty(
    "memorchess.test.stockfishFiles",
    stockfishTestFilesRoot.get().dir("stockfish-test").asFile.absolutePath,
  )
  systemProperty(
    "stockfish-multiplatform.storageDirectory",
    layout.buildDirectory.dir("tmp/test-engine").get().asFile.absolutePath,
  )
}

tasks.withType<JavaExec>().configureEach { jvmArgs("--enable-native-access=ALL-UNNAMED") }

// Seeded per-worktree desktop launch: see proj.memorchess.axl.dev.DevMain.
val devDataDir = layout.buildDirectory.dir("dev-data")
val devSessionFile = rootProject.layout.buildDirectory.file("dev-server/session.properties")
val devReseed =
  tasks.register<Delete>("devReseed") {
    description = "Deletes this worktree's dev data so the next devRun seeds again."
    delete(devDataDir)
    // Locals, not script-level vals: onlyIf must not capture the build script.
    val reseedRequested = providers.gradleProperty("reseed").isPresent
    val sessionFile = devSessionFile.get().asFile
    val generationMarker = devDataDir.get().file("server-generation").asFile
    onlyIf { task ->
      val serverGeneration =
        sessionFile
          .takeIf { it.isFile }
          ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }
          ?.getProperty("generation")
      val clientGeneration = generationMarker.takeIf { it.isFile }?.readText()?.trim()
      val serverRestarted =
        serverGeneration != null && clientGeneration != null && serverGeneration != clientGeneration
      if (serverRestarted) {
        task.logger.lifecycle("Local dev server restarted: resetting dev client data")
      } else if (reseedRequested && serverGeneration != null) {
        task.logger.lifecycle(
          "Note: the local dev server still holds the previous seed; restart :server:devRun to clear it",
        )
      }
      reseedRequested || serverRestarted
    }
  }

fun JavaExec.configureDevLaunch() {
  group = "application"
  dependsOn(devReseed)
  mainClass.set("proj.memorchess.axl.dev.DevMainKt")
  systemProperty("memorchess.dev.dataDir", devDataDir.get().asFile.absolutePath)
  systemProperty("memorchess.dev.sessionFile", devSessionFile.get().asFile.absolutePath)
}

tasks.register<JavaExec>("devRun") {
  description = "Runs the desktop app on this worktree's seeded dev data (-Preseed to reset)."
  configureDevLaunch()
  // Only here: ComposeHotRun brings its own classpath, with the hot reload runtime on it.
  val devLaunch = kotlin.jvm().compilations.getByName("devLaunch")
  classpath = files(devLaunch.output.allOutputs, devLaunch.runtimeDependencyFiles)
}

tasks.register<ComposeHotRun>("devRunHot") {
  description = "Like devRun, with Compose hot reload."
  configureDevLaunch()
  compilation.set(kotlin.jvm().compilations.getByName("devLaunch"))
}

// Disable configuration cache for all tasks involving wasmJs
tasks.withType<KotlinWebpack>().configureEach {
  notCompatibleWithConfigurationCache("Kotlin/JS Webpack tasks store Project references")
}

tasks.withType<KotlinJsTest>().configureEach {
  notCompatibleWithConfigurationCache(
    "Kotlin/JS testing tasks store Project references and use non-serializable types.",
  )
}

// Renames the production build's fixed-name entry files ("composeApp.js", see `outputFileName`
// above, and "styles.css") to content-hashed names, the same trick already applied to the `.wasm`
// binaries. Without this, an intermediary that ignores the server's `Cache-Control: no-cache` on
// unhashed files (observed with Cloudflare's edge cache) can keep serving a previous deploy's file
// for hours after a new one lands, paired with the new deploy's `.wasm`/resources. A content hash
// sidesteps that: any change gets a brand new URL, so a cache still holding the old file is just
// holding something nobody references anymore.
// `StaticFrontendRoutes.HASHED_ASSET_PATTERN` (`:server`) must keep matching the names produced
// here.
val wasmJsProductionDist = layout.buildDirectory.dir("dist/wasmJs/productionExecutable")

val hashWasmJsBundle by tasks.registering {
  dependsOn("wasmJsBrowserDistribution")
  notCompatibleWithConfigurationCache(
    "reads and rewrites files wasmJsBrowserDistribution just wrote",
  )
  doLast {
    val distDir = wasmJsProductionDist.get().asFile

    // Hashes `distDir/fileName`, then rewrites its one reference in index.html (the
    // `htmlAttribute="fileName"` occurrence) to the hashed name.
    fun hashEntryFile(fileName: String, htmlAttribute: String) {
      val asset = File(distDir, fileName)
      if (!asset.exists()) {
        error("Expected $asset to exist; did the wasmJs output filename change?")
      }
      val hash =
        MessageDigest.getInstance("SHA-256")
          .digest(asset.readBytes())
          .joinToString("") { "%02x".format(it) }
          .take(20)
      val hashedName =
        "${fileName.substringBeforeLast('.')}.$hash.${fileName.substringAfterLast('.')}"
      asset.copyTo(File(distDir, hashedName), overwrite = true)
      asset.delete()

      val indexHtml = File(distDir, "index.html")
      val original = indexHtml.readText()
      val rewritten =
        original.replace("$htmlAttribute=\"$fileName\"", "$htmlAttribute=\"$hashedName\"")
      check(rewritten != original) { "$indexHtml did not reference $fileName" }
      indexHtml.writeText(rewritten)
    }

    hashEntryFile("composeApp.js", htmlAttribute = "src")
    hashEntryFile("styles.css", htmlAttribute = "href")
  }
}

tasks.named("wasmJsBrowserDistribution") { finalizedBy(hashWasmJsBundle) }

// Listing the source sets explicitly disables the scanner's Kotlin Multiplatform
// auto-detection, which keeps the indexed directories under our control after the
// androidApp module split.
extensions.configure<org.sonarqube.gradle.SonarExtension> {
  properties {
    property(
      "sonar.sources",
      listOf(
          "src/androidMain/kotlin",
          "src/commonMain/kotlin",
          "src/debugMain/kotlin",
          "src/iosMain/kotlin",
          "src/jvmDevLaunch/kotlin",
          "src/jvmMain/kotlin",
          "src/nonJsMain/kotlin",
          "src/wasmJsMain/kotlin",
        )
        .joinToString(","),
    )
    property("sonar.tests", listOf("src/commonTest/kotlin", "src/jvmTest/kotlin").joinToString(","))
  }
}

kover {
  useJacoco("0.8.14")

  reports {
    filters {
      excludes {
        files(
          "**/R.class",
          "**/Res.class",
          "**/BuildConfig.*",
          "**/Manifest*.*",
          "**/*Test*.*",
          "**/di/**",
          "**/generated/**",
        )
      }
    }
  }
}
