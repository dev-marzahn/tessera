plugins {
  id("conventions.android-smoke-test")
}

android {
  namespace = "dev.marzahn.tessera.walk"
  targetProjectPath = projects.androidApp.path

  defaultConfig {
    minSdk = libs.versions.android.minSdk.get().toInt()
  }
}

dependencies {
  implementation(conventions.androidx.test.ext.junit)
  implementation(conventions.androidx.test.runner)
  implementation(conventions.androidx.test.uiautomator)
}

tasks.register("fastCheck") {
  group = "verification"
  description = "Compiles the walk without running it."
  dependsOn("compileSmokeSources")
}
