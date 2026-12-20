import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask

plugins {
  id("conventions.kmp-library")
  alias(conventions.plugins.compose.multiplatform)
  alias(conventions.plugins.kotlin.compose)
  alias(conventions.plugins.kotlin.serialization)
  alias(conventions.plugins.koin.compiler)
  alias(libs.plugins.aboutlibraries)
}

koinCompiler {
  strictSafety = false
}

val licencesFile = layout.buildDirectory.file("generated/aboutLibraries/aboutlibraries.json")
aboutLibraries {
  offlineMode = true
  collect {
    configPath = file("licences")
    includeTargets = true
  }
  export {
    outputFile = licencesFile
    excludeFields.addAll("developers", "funding", "organization", "scm")
  }
  library {
    duplicationMode = com.mikepenz.aboutlibraries.plugin.DuplicateMode.MERGE
    mergePlatformArtifacts = true
  }
}

val commonResourcesDir = layout.buildDirectory.dir("generated/commonResources")
val commonResources = tasks.register<Sync>("commonResources") {
  from("src/commonMain/composeResources")
  from(tasks.named("exportLibraryDefinitions")) {
    include("aboutlibraries.json")
    into("files")
  }
  into(commonResourcesDir)
}

compose.resources {
  packageOfResClass = "dev.marzahn.sankaku.resources"
  customDirectory(
    sourceSetName = "commonMain",
    directoryProvider = commonResources.map { commonResourcesDir.get() },
  )
}

kotlin {
  targets.configureEach {
    compilations.matching { it.name.endsWith("test", ignoreCase = true) }.configureEach {
      compileTaskProvider.configure { compilerOptions.allWarningsAsErrors = false }
    }
  }

  android {
    namespace = "dev.marzahn.sankaku.ui"
    minSdk = libs.versions.android.minSdk.get().toInt()

    androidResources {
      enable = true
    }
    withHostTest {
      isReturnDefaultValues = true
    }
  }

  sourceSets {
    commonMain.dependencies {
      api(projects.sharedLogic)
      implementation(conventions.compose.runtime)
      implementation(conventions.compose.foundation)
      implementation(conventions.compose.ui)
      implementation(conventions.compose.components.resources)
      implementation(conventions.compose.ui.tooling.preview)
      implementation(conventions.compose.material3)
      implementation(libs.jetbrains.material3.adaptiveNavigation3)
      implementation(libs.androidx.navigation3.runtime)
      implementation(conventions.jetbrains.navigation3.ui)
      implementation(conventions.jetbrains.lifecycle.viewmodel.compose)
      implementation(conventions.jetbrains.lifecycle.runtime.compose)
      implementation(conventions.jetbrains.lifecycle.viewmodel.navigation3)
      api(conventions.koin.core)
      implementation(conventions.koin.compose)
      implementation(conventions.koin.compose.viewmodel)
      implementation(conventions.koin.compose.navigation3)
      implementation(libs.androidx.paging.compose)
      implementation(conventions.coil.compose)
      implementation(conventions.coil.network.ktor3)
      implementation(libs.material.kolor)
      implementation(libs.zoomimage.compose.coil3)
      implementation(libs.kotlinx.datetime)
    }
    jvmMain.dependencies {
      implementation(compose.desktop.currentOs)
      implementation(libs.composemediaplayer)
      implementation(conventions.kotlinx.coroutines.swing)
      implementation(conventions.java.keyring)
      implementation(conventions.jna)
      implementation(libs.jetbrains.navigationevent.compose)
      runtimeOnly(libs.slf4j.nop)
    }
    androidMain.dependencies {
      implementation(conventions.kotlinx.coroutines.android)
      api(conventions.koin.android)
      implementation(conventions.androidx.activity.compose)
      implementation(conventions.coil.gif)
      implementation(libs.androidx.media3.exoplayer)
    }
    jvmTest.dependencies {
      implementation(conventions.compose.ui.test)
    }
    getByName("androidHostTest").dependencies {
      implementation(conventions.kotlin.test.junit5)
    }
    commonTest.dependencies {
      implementation(conventions.kotlin.test)
      implementation(conventions.kotlinx.coroutines.test)
      implementation(libs.turbine)
      implementation(conventions.ktor.client.mock)
      implementation(libs.kotest.property)
    }
  }
}

tasks.withType<Test>().configureEach {
  systemProperty("apple.awt.UIElement", "true")
}

tasks.withType<Detekt>().configureEach {
  exclude("**/com/google/fonts/**")
}
tasks.withType<DetektCreateBaselineTask>().configureEach {
  exclude("**/com/google/fonts/**")
}
