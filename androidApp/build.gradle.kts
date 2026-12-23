import com.android.build.api.artifact.SingleArtifact
import com.android.tools.profgen.Apk
import com.android.tools.profgen.ArtProfile
import com.android.tools.profgen.ObfuscationMap
import com.android.tools.profgen.dumpProfile
import java.util.zip.ZipFile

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
  releaseImplementation(conventions.kotlinx.coroutines.swing)
  "smokeImplementation"(projects.demo)

  implementation(conventions.androidx.activity.compose)
  implementation(conventions.koin.android)

  implementation(conventions.compose.ui.tooling.preview)
  debugImplementation(conventions.compose.ui.tooling)
}

val signedDebug = providers.gradleProperty("tessera.signedDebug").map(String::toBoolean).getOrElse(false)
val recordsProfile = providers.gradleProperty("tessera.recordProfile").map(String::toBoolean).getOrElse(false)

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
      if (recordsProfile) {
        isMinifyEnabled = false
        isShrinkResources = false
        signingConfig = signingConfigs.getByName("debug")
      }
    }
  }
  buildFeatures {
    compose = true
  }
}

abstract class CheckApkProfile : DefaultTask() {
  @get:InputDirectory
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val apkDir: DirectoryProperty

  @get:Input
  abstract val appPackage: Property<String>

  @get:OutputFile
  abstract val shippedProfile: RegularFileProperty

  @TaskAction
  fun check() {
    val apk = apkDir.get().asFileTree.matching { include("*.apk") }.singleFile
    val profile = ZipFile(apk).use { zip ->
      zip.getEntry("assets/dexopt/baseline.prof")?.let { ArtProfile(zip.getInputStream(it)) }
    }
    checkNotNull(profile) { "${apk.name} has no readable baseline profile" }
    val shipped = shippedProfile.get().asFile
    dumpProfile(shipped, profile, Apk(apk), ObfuscationMap.Empty)

    val appClassWithKeptName = "L${appPackage.get().replace('.', '/')}/"
    check(shipped.useLines { rules -> rules.any { it.startsWith(appClassWithKeptName) } }) {
      "The baseline profile in ${apk.name} has none of the app's own classes: check src/release/baselineProfiles"
    }
  }
}

if (!recordsProfile) {
  androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    val checkReleaseApkProfile = tasks.register<CheckApkProfile>("checkReleaseApkProfile") {
      group = "verification"
      description = "Fails if the release APK's baseline profile has none of the app's own classes."
      apkDir = variant.artifacts.get(SingleArtifact.APK)
      appPackage = variant.namespace
      shippedProfile = layout.buildDirectory.file("outputs/baseline-profile/release.txt")
    }
    tasks.named { it == "assembleRelease" }.configureEach { dependsOn(checkReleaseApkProfile) }
  }
}

tasks.named("lint") {
  dependsOn("lintRelease")
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
  mustRunAfter(
    ":checkAndroidReleaseProperties",
    ":checkReleaseIsNotAProfileRecording",
    ":checkMacReleaseProperties",
  )
}
