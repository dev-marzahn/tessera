rootProject.name = "sankaku-app"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
  repositories {
    exclusiveContent {
      forRepository {
        maven(
          if (providers.gradleProperty("conventionsRepo").orNull == "jitpack") {
            "https://jitpack.io"
          } else {
            "https://dev-marzahn.github.io/conventions/maven"
          },
        )
      }
      filter { includeGroup("com.github.dev-marzahn.conventions") }
    }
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
  resolutionStrategy {
    eachPlugin {
      if (requested.id.namespace == "conventions") {
        useModule("com.github.dev-marzahn.conventions:plugins:106.0.0")
      }
    }
  }
}

plugins {
  id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
  repositories {
    exclusiveContent {
      forRepository {
        maven(
          if (providers.gradleProperty("conventionsRepo").orNull == "jitpack") {
            "https://jitpack.io"
          } else {
            "https://dev-marzahn.github.io/conventions/maven"
          },
        )
      }
      filter { includeGroup("com.github.dev-marzahn.conventions") }
    }
    google {
      mavenContent {
        includeGroupAndSubgroups("androidx")
        includeGroupAndSubgroups("com.android")
        includeGroupAndSubgroups("com.google")
      }
    }
    mavenCentral()
  }
  versionCatalogs {
    create("conventions") {
      from("com.github.dev-marzahn.conventions:catalog:106.0.0")
      library("kotlin-test-junit5", "org.jetbrains.kotlin", "kotlin-test-junit5").versionRef("kotlin")
      library("kotlinx-coroutines-android", "org.jetbrains.kotlinx", "kotlinx-coroutines-android")
        .versionRef("kotlinx-coroutines")
      library("ktor-client-auth", "io.ktor", "ktor-client-auth").versionRef("ktor")
      library("ktor-client-mock", "io.ktor", "ktor-client-mock").versionRef("ktor")
      library("compose-ui-tooling", "org.jetbrains.compose.ui", "ui-tooling").versionRef("compose-multiplatform")
      library("compose-ui-tooling-preview", "org.jetbrains.compose.ui", "ui-tooling-preview")
        .versionRef("compose-multiplatform")
      library("coil-gif", "io.coil-kt.coil3", "coil-gif").versionRef("coil")
      library("coil-network-ktor3", "io.coil-kt.coil3", "coil-network-ktor3").versionRef("coil")
    }
  }
}

include(":sharedLogic")
include(":sharedUI")
include(":desktopApp")
include(":androidApp")
include(":demo")
include(":smoke-test")
