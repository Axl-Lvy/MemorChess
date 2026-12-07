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
    // Engine files the tests install from, resolved and cached like dependencies, so no test
    // downloads at test time.
    exclusiveContent {
      forRepository {
        ivy {
          name = "StockfishNetworks"
          url = uri("https://data.stockfishchess.org/nn/")
          patternLayout { artifact("[artifact].[ext]") }
          metadataSources { artifact() }
        }
      }
      filter { includeGroup("stockfish-networks") }
    }
    exclusiveContent {
      forRepository {
        ivy {
          name = "StockfishWeb"
          url = uri("https://unpkg.com/")
          patternLayout { artifact("stockfish@[revision]/bin/[artifact].[ext]") }
          metadataSources { artifact() }
        }
      }
      filter { includeGroup("stockfish-web") }
    }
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
