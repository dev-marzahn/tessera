import org.gradle.api.tasks.testing.logging.TestLogEvent
import java.time.Duration

plugins {
  id("conventions.kmp-library")
}

kotlin {
  android {
    namespace = "dev.marzahn.sankaku.demo"
    minSdk = libs.versions.android.minSdk.get().toInt()
  }

  sourceSets {
    commonMain.dependencies {
      implementation(projects.sharedUI)
      implementation(libs.androidx.navigation3.runtime)
      implementation(conventions.coil.compose)
      implementation(conventions.ktor.client.mock)
      implementation(libs.okio)
    }
    getByName("jvmSharedMain") {
      resources.srcDir("src/media")
    }
    androidMain.dependencies {
      implementation(libs.androidx.media3.exoplayer)
    }
    jvmTest.dependencies {
      implementation(libs.androidx.paging.testing)
      implementation(conventions.kotlinx.coroutines.test)
      implementation(conventions.java.keyring)
      implementation(conventions.jetbrains.lifecycle.viewmodel.compose)
    }
  }
}

tasks.withType<Test>().configureEach {
  systemProperty("sankaku.debug.safeOnly", "true")
  timeout.set(Duration.ofMinutes(3))
  testLogging { events.add(TestLogEvent.STARTED) }
}
