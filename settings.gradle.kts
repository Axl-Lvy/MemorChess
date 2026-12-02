rootProject.name = "MemorChess"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
  repositories {
    google {
      mavenContent {
        includeGroupAndSubgroups("androidx")
        includeGroupAndSubgroups("com.android")
        includeGroupAndSubgroups("com.google")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins {
  id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

val localProperties = java.util.Properties().apply {
  val file = file("local.properties")
  if (file.exists()) file.inputStream().use { load(it) }
}

dependencyResolutionManagement {
  repositories {
    google {
      mavenContent {
        includeGroupAndSubgroups("androidx")
        includeGroupAndSubgroups("com.android")
        includeGroupAndSubgroups("com.google")
      }
    }
    mavenCentral()
  }
}

include(":composeApp")

include(":androidApp")

include(":macrobenchmark")

project(":macrobenchmark").projectDir = file("benchmark/macro")

include(":microbenchmark")

project(":microbenchmark").projectDir = file("benchmark/micro")

include(":shared")

include(":server")

include(":e2e")
include(":testPositions")
