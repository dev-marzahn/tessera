plugins {
  id("conventions.kmp-library")
  alias(conventions.plugins.kotlin.serialization)
}

val generateAppVersion = tasks.register("generateAppVersion") {
  val version = providers.gradleProperty("conventionsVersion").orElse("0.0.0")
  val outDir = layout.buildDirectory.dir("generated/conventionsVersion/kotlin")
  inputs.property("version", version)
  outputs.dir(outDir)
  doLast {
    val file = outDir.get().file("dev/marzahn/conventions/version/AppVersion.kt").asFile
    file.parentFile.mkdirs()
    file.writeText(
      "package dev.marzahn.conventions.version\n\n" +
        "object AppVersion {\n" +
        "  const val NAME: String = \"${version.get()}\"\n" +
        "}\n",
    )
  }
}

kotlin {
  android {
    namespace = "dev.marzahn.sankaku.logic"
    minSdk = libs.versions.android.minSdk.get().toInt()

    withHostTest {}
    withDeviceTest {
      instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
  }

  sourceSets {
    commonMain {
      kotlin.srcDir(generateAppVersion)
    }
    commonMain.dependencies {
      api(conventions.ktor.client.core)
      api(conventions.ktor.client.auth)
      implementation(conventions.ktor.client.content.negotiation)
      implementation(conventions.ktor.serialization.kotlinx.json)
      api(conventions.kotlinx.serialization.json)
      api(conventions.kotlinx.coroutines.core)
      implementation(libs.kotlinx.datetime)
      api(libs.androidx.paging.common)
    }
    jvmMain.dependencies {
      implementation(conventions.ktor.client.okhttp)
      implementation(conventions.java.keyring)
    }
    androidMain.dependencies {
      implementation(conventions.ktor.client.okhttp)
      implementation(libs.androidx.datastore.preferences)
      implementation(conventions.tink.android)
    }
    commonTest.dependencies {
      implementation(conventions.kotlin.test)
      implementation(conventions.ktor.client.mock)
      implementation(conventions.kotlinx.coroutines.test)
      implementation(libs.turbine)
      implementation(libs.androidx.paging.testing)
      implementation(libs.kotest.property)
    }
    getByName("androidHostTest").dependencies {
      implementation(project.dependencies.platform(conventions.junit.bom))
      implementation(conventions.kotlin.test.junit5)
    }
    getByName("androidDeviceTest").dependencies {
      implementation(conventions.kotlin.test)
      implementation(conventions.androidx.test.runner)
      implementation(conventions.androidx.test.ext.junit)
    }
  }
}
