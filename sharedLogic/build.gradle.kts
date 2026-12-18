import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.androidMultiplatformLibrary)
  alias(libs.plugins.kotlinx.serialization)
}

val generateAppVersion by tasks.registering {
  val version = providers.gradleProperty("tessera.versionLabel").orElse(libs.versions.tessera)
  val outDir = layout.buildDirectory.dir("generated/appVersion/kotlin")
  inputs.property("version", version)
  outputs.dir(outDir)
  doLast {
    val file = outDir.get().file("dev/marzahn/sankaku/AppVersion.kt").asFile
    file.parentFile.mkdirs()
    file.writeText(
      "package dev.marzahn.sankaku\n\n" +
        "const val APP_VERSION: String = \"${version.get()}\"\n",
    )
  }
}

kotlin {
  applyDefaultHierarchyTemplate {
    common {
      group("jvmAndAndroid") {
        withCompilations { it.platformType in setOf(KotlinPlatformType.jvm, KotlinPlatformType.androidJvm) }
      }
    }
  }

  jvm()

  android {
    namespace = "dev.marzahn.sankaku.logic"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    minSdk = libs.versions.android.minSdk.get().toInt()

    compilerOptions {
      jvmTarget = JvmTarget.JVM_11
    }
    withHostTest {}
    withDeviceTest {
      instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
  }

  compilerOptions {
    allWarningsAsErrors = true
  }

  sourceSets {
    commonMain {
      kotlin.srcDir(generateAppVersion)
    }
    commonMain.dependencies {
      api(libs.ktor.client.core)
      api(libs.ktor.client.auth)
      implementation(libs.ktor.client.content.negotiation)
      implementation(libs.ktor.serialization.kotlinx.json)
      api(libs.kotlinx.serialization.json)
      api(libs.kotlinx.coroutines.core)
      implementation(libs.kotlinx.datetime)
      api(libs.androidx.paging.common)
    }
    jvmMain.dependencies {
      implementation(libs.ktor.client.okhttp)
      implementation(libs.java.keyring)
    }
    androidMain.dependencies {
      implementation(libs.ktor.client.okhttp)
      implementation(libs.androidx.datastore.preferences)
      implementation(libs.tink.android)
    }
    commonTest.dependencies {
      implementation(libs.kotlin.test)
      implementation(libs.ktor.client.mock)
      implementation(libs.kotlinx.coroutines.test)
      implementation(libs.turbine)
      implementation(libs.androidx.paging.testing)
      implementation(libs.kotest.property)
    }
    jvmTest.dependencies {
      implementation(libs.kotlin.test.junit5)
    }
    getByName("androidHostTest").dependencies {
      implementation(libs.kotlin.test.junit5)
    }
    getByName("androidDeviceTest").dependencies {
      implementation(libs.kotlin.test)
      implementation(libs.androidx.test.runner)
      implementation(libs.androidx.test.ext.junit)
    }
  }
}
