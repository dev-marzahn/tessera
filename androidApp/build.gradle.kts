plugins {
  id("conventions.android-app")
  id("conventions.android-smoke")
  alias(conventions.plugins.kotlin.compose)
  alias(conventions.plugins.koin.compiler)
}

koinCompiler {
  strictSafety = true
}

val appVersion = libs.versions.tessera.get()
val appVersionCode = appVersion.split('.').map { it.toIntOrNull() ?: -1 }.let { parts ->
  require(parts.size == 3 && parts[0] >= 0 && parts[1] in 0..99 && parts[2] in 0..99) {
    "The tessera version must be X.Y.Z with Y and Z below 100, for the versionCode; it's $appVersion"
  }
  parts[0] * 10000 + parts[1] * 100 + parts[2]
}

dependencies {
  implementation(projects.sharedUI)
  debugImplementation(projects.demo)
  "smokeImplementation"(projects.demo)

  implementation(conventions.androidx.activity.compose)
  implementation(conventions.koin.android)

  implementation(conventions.compose.ui.tooling.preview)
  debugImplementation(conventions.compose.ui.tooling)
}

val signedDebug = providers.gradleProperty("tessera.signedDebug").map(String::toBoolean).getOrElse(false)

android {
  namespace = "dev.marzahn.sankaku"

  defaultConfig {
    applicationId = "dev.marzahn.tessera"
    minSdk = libs.versions.android.minSdk.get().toInt()
    versionCode = appVersionCode
    versionName = providers.gradleProperty("tessera.versionLabel").getOrElse(appVersion)
  }
  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
  buildTypes {
    debug {
      if (signedDebug) {
        signingConfig = checkNotNull(buildTypes.getByName("release").signingConfig) {
          "tessera.signedDebug requires ANDROID_KEYSTORE_FILE, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS and ANDROID_KEY_PASSWORD in the environment"
        }
      }
    }
    release {
      proguardFiles("proguard-rules.pro")
    }
  }
  buildFeatures {
    compose = true
  }
}

tasks.named("lint") {
  dependsOn("lintRelease")
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
  mustRunAfter(":checkAndroidReleaseProperties", ":checkMacReleaseProperties")
}
