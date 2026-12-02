import com.ncorti.ktfmt.gradle.tasks.KtfmtCheckTask
import com.ncorti.ktfmt.gradle.tasks.KtfmtFormatTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.androidApplication)
  alias(libs.plugins.composeCompiler)
  alias(libs.plugins.ktfmt)
  id("jacoco")
}

jacoco { toolVersion = "0.8.16" }

android {
  namespace = "proj.memorchess.axl"
  compileSdk {
    version =
      release(libs.versions.android.compileSdk.get().toInt()) {
        minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
      }
  }

  defaultConfig {
    applicationId = "proj.memorchess.axl"
    minSdk = libs.versions.android.minSdk.get().toInt()
    targetSdk = libs.versions.android.targetSdk.get().toInt()
    versionCode = providers.gradleProperty("memorchess.versionCode").orNull?.toInt() ?: 1
    versionName =
      providers.gradleProperty("memorchess.versionName").orNull
        ?: "${providers.gradleProperty("memorchess.versionPrefix").get()}.0-dev"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }

  // The release key only exists on CI. Without it the release APK is built unsigned.
  val releaseSigning =
    System.getenv("ANDROID_KEYSTORE_PATH")?.let { keystorePath ->
      signingConfigs.create("release") {
        storeFile = file(keystorePath)
        storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("ANDROID_KEY_ALIAS")
        keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
      }
    }

  buildTypes {
    // Each build type has its own application id and OAuth redirect scheme, so the apps install
    // side by side and a sign-in returns to the app that started it.
    getByName("release") {
      isMinifyEnabled = false
      signingConfig = releaseSigning
      manifestPlaceholders["oauthScheme"] = "app.memorchess"
    }
    getByName("debug") {
      enableAndroidTestCoverage = true
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-debug"
      manifestPlaceholders["oauthScheme"] = "app.memorchess.debug"
    }
    // Build measured by the :macrobenchmark module. Initialized from release so the numbers
    // are representative, signed with the debug config so it installs on any device, and kept
    // explicitly not debuggable because Macrobenchmark rejects debuggable targets.
    create("benchmark") {
      initWith(getByName("release"))
      signingConfig = signingConfigs.getByName("debug")
      matchingFallbacks += listOf("release")
      isDebuggable = false
      applicationIdSuffix = ".benchmark"
      manifestPlaceholders["oauthScheme"] = "app.memorchess.benchmark"
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_21) } }

ktfmt { googleStyle() }

// The ktfmt plugin does not detect source sets compiled by the Kotlin support built into
// AGP 9, so the Kotlin sources of this module are wired up manually.
val ktfmtFormatAndroidSources =
  tasks.register<KtfmtFormatTask>("ktfmtFormatAndroidSources") {
    source = fileTree("src") { include("**/*.kt") }
  }

val ktfmtCheckAndroidSources =
  tasks.register<KtfmtCheckTask>("ktfmtCheckAndroidSources") {
    source = fileTree("src") { include("**/*.kt") }
  }

tasks.named("ktfmtFormat") { dependsOn(ktfmtFormatAndroidSources) }

tasks.named("ktfmtCheck") { dependsOn(ktfmtCheckAndroidSources) }

tasks.register<JacocoReport>("jacocoAndroidTestReport") {
  dependsOn("compileDebugKotlin")
  dependsOn(":composeApp:compileAndroidMain")
  dependsOn(":shared:compileAndroidMain")
  group = "verification"
  description =
    "Generate test coverage reports for Android instrumented tests across androidApp, composeApp and shared"

  reports {
    xml.required.set(true)
    html.required.set(true)
  }

  val fileFilter =
    listOf(
      "**/R.class",
      "**/Res.class",
      "**/BuildConfig.*",
      "**/Manifest*.*",
      "**/*Test*.*",
      "android/**/*.*",
      "**/generated/**",
      "**/build/**",
      "**/tmp/**",
    )

  val appClasses =
    fileTree(
      "${layout.buildDirectory.get()}/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes",
    ) {
      exclude(fileFilter)
    }
  val libraryClasses =
    fileTree("${rootProject.projectDir}/composeApp/build/classes/kotlin/android/main") {
      exclude(fileFilter)
    }
  val sharedClasses =
    fileTree("${rootProject.projectDir}/shared/build/classes/kotlin/android/main") {
      exclude(fileFilter)
    }

  val composeAppSrc = "${rootProject.projectDir}/composeApp/src"

  sourceDirectories.setFrom(
    files(
      "$composeAppSrc/commonMain/kotlin",
      "$composeAppSrc/androidMain/kotlin",
      "$composeAppSrc/nonJsMain/kotlin",
      "$composeAppSrc/debugMain/kotlin",
      "${project.projectDir}/src/main/kotlin",
      "${rootProject.projectDir}/shared/src/commonMain/kotlin",
    ),
  )
  classDirectories.setFrom(files(appClasses, libraryClasses, sharedClasses))

  // Use both possible locations for coverage execution data
  executionData.setFrom(
    fileTree(layout.buildDirectory.get()) { include("outputs/code_coverage/**/*.ec") },
  )

  // Only run if coverage data exists
  onlyIf { executionData.files.any { it.exists() } }
}

dependencies {
  implementation(project(":composeApp"))
  implementation(libs.compose.runtime)
  implementation(libs.compose.foundation)
  implementation(libs.compose.ui)
  implementation(libs.androidx.activity.compose)
  implementation(libs.filekit.dialogs.compose)

  // Makes the Compose runtime emit per composable trace sections in the benchmark build so
  // the :macrobenchmark TraceSectionMetric can measure board composition. Benchmark variant
  // only: release and debug builds are unaffected.
  "benchmarkImplementation"(libs.compose.runtime.tracing)

  // Ships the Perfetto SDK native library inside the benchmark APK. Without it the
  // benchmark library sideloads the (older) binary it bundles, which the app's
  // tracing-perfetto runtime rejects with a checksum verification error.
  "benchmarkImplementation"(libs.androidx.tracing.perfetto.binary)

  androidTestImplementation(libs.kotlin.test.junit)
  androidTestImplementation(projects.testPositions)
  androidTestImplementation(libs.androidx.room.runtime)
  androidTestImplementation(libs.androidx.ui.test.junit4.android)
  androidTestImplementation(libs.androidx.espresso.intents)
  debugImplementation(libs.androidx.ui.test.manifest)
}
