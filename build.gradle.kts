import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
  // this is necessary to avoid the plugins to be loaded multiple times
  // in each subproject's classloader
  alias(libs.plugins.androidApplication) apply false
  alias(libs.plugins.androidKmpLibrary) apply false
  alias(libs.plugins.androidTest) apply false
  alias(libs.plugins.composeMultiplatform) apply false
  alias(libs.plugins.composeCompiler) apply false
  alias(libs.plugins.kotlinMultiplatform) apply false
  alias(libs.plugins.kotlinJvm) apply false
  alias(libs.plugins.kotlinAllopen) apply false
  alias(libs.plugins.kotlinxBenchmark) apply false
  alias(libs.plugins.ksp) apply false
  alias(libs.plugins.composeHotReload) apply false
  alias(libs.plugins.sonar)
}

// Load properties from local.properties
val localProperties = java.util.Properties()
val localPropertiesFile = rootProject.file("local.properties")

if (localPropertiesFile.exists()) {
  localProperties.load(localPropertiesFile.inputStream())
}

// Downloads every external artifact of every resolvable configuration, so that the CI job that
// writes the shared Gradle dependency cache stores artifacts that no test task resolves, such as
// the ktfmt classpath. Each project resolves its own configurations to hold its own lock.
allprojects {
  tasks.register("resolveAllDependencies") {
    group = "help"
    description = "Downloads the external dependencies of this project into the Gradle cache."
    notCompatibleWithConfigurationCache("It resolves the configurations of the project.")

    doLast {
      var fileCount = 0
      val failures = mutableListOf<String>()
      configurations
        .filter { it.isCanBeResolved }
        .forEach { configuration ->
          try {
            fileCount +=
              configuration.incoming
                .artifactView { componentFilter { it is ModuleComponentIdentifier } }
                .files
                .files
                .size
          } catch (e: Exception) {
            failures += "${configuration.name}: ${e.message?.lineSequence()?.firstOrNull()}"
          }
        }
      logger.lifecycle("Resolved $fileCount dependency files in ${project.path}")
      if (failures.isNotEmpty()) {
        throw GradleException(
          "Could not resolve ${failures.size} configuration(s) in ${project.path}:\n" +
            failures.joinToString("\n")
        )
      }
    }
  }
}

sonar {
  properties {
    property("sonar.projectKey", "Axl-Lvy_MemorChess")
    property("sonar.organization", "axl-lvy")
    property("sonar.host.url", "https://sonarcloud.io")

    // Coverage configuration - using absolute path from project root
    property(
      "sonar.coverage.jacoco.xmlReportPaths",
      "${projectDir}/androidApp/build/reports/jacoco/jacocoAndroidTestReport/jacocoAndroidTestReport.xml," +
        "${projectDir}/composeApp/build/reports/kover/reportJvm.xml," +
        // :shared is merged into composeApp's report through kover(project(":shared")). :server
        // is not a dependency of composeApp, so it needs its own entry. The file name has no Jvm
        // suffix: that suffix only exists on multiplatform modules.
        "${projectDir}/server/build/reports/kover/report.xml",
    )

    property(
      "sonar.sources",
      "src/commonMain/kotlin,src/androidMain/kotlin,src/nonJsMain/kotlin,src/wasmJsMain/kotlin,src/jvmMain/kotlin,src/iosMain/kotlin",
    )

    property("sonar.tests", "src/commonTest/kotlin,src/androidTest/kotlin")

    // Exclusions for source files - exclude generated files but NOT test directories (already
    // handled by sonar.tests)
    property(
      "sonar.exclusions",
      "**/build/**,**/generated/**,**/*.gradle.kts,**/R.java,**/BuildConfig.java,**/*Manifest*.xml,**/debugMain/**,**/main.kt",
    )

    property(
      "sonar.coverage.exclusions",
      // wasmJsMain and iosMain are excluded from coverage because Kover does not support
      // Kotlin/JS or Kotlin/Native instrumentation (kotlinx-kover#293). Files in these
      // source sets are still analyzed for code quality (bugs, smells, vulnerabilities).
      // ui/** is excluded because @Composable functions emit synthetic branches that
      // JaCoCo can't filter, inflating uncovered-condition counts on otherwise covered code.
      // macrobenchmark/microbenchmark are measurement harnesses verified by running them,
      // not by unit tests; they stay analyzed for code quality but are exempt from coverage.
      // **/Main.kt (capital M, distinct from composeApp's lowercase **/main.kt above) is
      // :server's entrypoint: it wires a real Postgres/S3/Netty stack and is never invoked
      // directly by a test, which always calls syncModule/repertoireModule/staticFrontendModule
      // instead. Still analyzed for code quality, exempt from coverage only.
      // **/dev/DevMain.kt is the `devRun` entry point, the same kind of wiring as main.kt: it
      // starts Koin and opens the window, and its logic lives in the tested DevData.kt.
      "**/build/**,**/generated/**,**/*.gradle.kts,**/R.java,**/BuildConfig.java,**/*Manifest*.xml,**/debugMain/**,**/wasmJsMain/**,**/iosMain/**,**/ui/**,**/main.kt,**/Main.kt,**/dev/DevMain.kt,**/core/auth/OAuthLauncher.*.kt,**/core/auth/LichessOAuthRedirectActivity.kt,**/core/auth/LichessRedirectUri.*.kt,**/core/auth/SyncClientId.*.kt,**/macrobenchmark/**,**/microbenchmark/**,**/testpositions/**",
    )

    // PL/SQL specific configuration for SQL files
    property("sonar.plsql.file.suffixes", ".sql")
  }
}
