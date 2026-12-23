import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import com.android.build.api.dsl.Lint
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import kotlin.time.Duration.Companion.minutes

plugins {
  base
  id("conventions.kmp-library") apply false
  id("conventions.android-app") apply false
  id("conventions.android-smoke") apply false
  id("conventions.android-smoke-test") apply false
  id("conventions.kotlin-jvm") apply false
  id("conventions.affected-check")
  alias(conventions.plugins.compose.multiplatform) apply false
  alias(conventions.plugins.kotlin.compose) apply false
  alias(conventions.plugins.kotlin.serialization) apply false
  alias(conventions.plugins.koin.compiler) apply false
  alias(libs.plugins.aboutlibraries) apply false

  alias(libs.plugins.ben.manes.versions)
  alias(libs.plugins.version.catalog.update)
}

tasks.wrapper {
  gradleVersion = conventions.versions.gradle.get()
}

private val preRelease = Regex("""(?i)[.-](alpha|beta|rc|cr|m|eap|dev|snapshot|compat)[.\d-]*""")

private fun isPreRelease(version: String) = preRelease.containsMatchIn(version)

private fun minorOf(version: String) = version.split('.').take(2).joinToString(".")

private val composeVersion = conventions.versions.compose.multiplatform.get()

private fun skipsUpdate(candidate: ModuleComponentIdentifier, currentVersion: String): Boolean {
  val isMaterial3 = candidate.group == "org.jetbrains.compose.material3" && candidate.module == "material3"
  return if (isMaterial3) {
    minorOf(candidate.version) != minorOf(composeVersion)
  } else {
    isPreRelease(candidate.version) && !isPreRelease(currentVersion)
  }
}

versionCatalogUpdate {
  sortByKey = false
  versionSelector(
    object : nl.littlerobots.vcu.plugin.resolver.ModuleVersionSelector {
      override fun select(candidate: nl.littlerobots.vcu.plugin.resolver.ModuleVersionCandidate) =
        !skipsUpdate(candidate.candidate, candidate.currentVersion)
    },
  )
}

tasks.named<com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask>("dependencyUpdates") {
  rejectVersionIf { skipsUpdate(candidate, currentVersion) }
}
val releaseVersion = libs.versions.tessera.get()
val releaseDir = layout.buildDirectory.dir("release")

fun missingProperties(names: List<String>) = names.filter { providers.gradleProperty(it).orNull.isNullOrBlank() }

fun registerPropertyCheck(name: String, problem: Provider<String>) = tasks.register(name) {
  doLast {
    check(problem.get().isEmpty()) {
      "release: ${problem.get()} in ~/.gradle/gradle.properties (see CONTRIBUTING.md's Releases section)"
    }
  }
}

fun registerReleaseCopy(name: String, files: Map<String, String>, keep: List<String>, configure: Sync.() -> Unit) =
  tasks.register<Sync>(name) {
    group = "distribution"
    configure()
    files.forEach { (release, built) -> from(layout.projectDirectory.file(built)) { rename { release } } }
    into(releaseDir)
    preserve { include(keep) }
    val out = releaseDir
    val expected = files.keys
    doLast {
      val missing = expected.filterNot { out.get().file(it).asFile.exists() }
      check(missing.isEmpty()) { "release: ${missing.joinToString()} not built" }
    }
  }

val androidSigningEnv = listOf(
  "ANDROID_KEYSTORE_FILE",
  "ANDROID_KEYSTORE_PASSWORD",
  "ANDROID_KEY_ALIAS",
  "ANDROID_KEY_PASSWORD",
)

val checkAndroidReleaseProperties = tasks.register("checkAndroidReleaseProperties") {
  val missing = providers.provider {
    androidSigningEnv.filter { providers.environmentVariable(it).orNull.isNullOrBlank() }
  }
  doLast {
    val absent = missing.get()
    check(absent.isEmpty()) {
      "release: set ${absent.joinToString()} in the environment (see CONTRIBUTING.md's Releases section)"
    }
  }
}

val checkReleaseIsNotAProfileRecording = registerPropertyCheck(
  "checkReleaseIsNotAProfileRecording",
  providers.gradleProperty("tessera.recordProfile").map(String::toBoolean).orElse(false).map { recordsProfile ->
    if (recordsProfile) "unset tessera.recordProfile, on the command line or" else ""
  },
)

val macSigning = listOf("tessera.mac.signingIdentity", "tessera.mac.notaryProfile")
val checkMacReleaseProperties = registerPropertyCheck(
  "checkMacReleaseProperties",
  providers.provider {
    missingProperties(macSigning).singleOrNull()?.let { "set $it too, or neither Mac property" } ?: ""
  },
)

fun projectsReachedFrom(root: ResolvedComponentResult): Set<String> {
  val reached = mutableSetOf<ResolvedComponentResult>()
  val next = ArrayDeque(listOf(root))
  while (next.isNotEmpty()) {
    val component = next.removeFirst()
    if (reached.add(component)) next += component.dependencies.filterIsInstance<ResolvedDependencyResult>().map { it.selected }
  }
  return reached.mapNotNull { (it.id as? ProjectComponentIdentifier)?.projectPath }.toSet()
}

fun registerNoDemoCheck(app: Project, name: String, classpath: String, shipped: String): TaskProvider<Task> {
  val demo = projects.demo.path
  val guard = app.tasks.register(name) {
    group = "verification"
    description = "Fails if the $shipped's classpath contains $demo."
    val shippedProjects = app.configurations.named(classpath).flatMap { files ->
      files.incoming.resolutionResult.rootComponent.map { root -> projectsReachedFrom(root) }
    }
    doLast { check(demo !in shippedProjects.get()) { "$demo is on the $shipped's classpath" } }
  }
  app.tasks.named { it == "check" || it == "fastCheck" }.configureEach { dependsOn(guard) }
  return guard
}

val releaseApkHasNoDemo =
  registerNoDemoCheck(project(projects.androidApp.path), "checkReleaseApkHasNoDemo", "releaseRuntimeClasspath", "release APK")

val dmgHasNoDemo = registerNoDemoCheck(project(projects.desktopApp.path), "checkDmgHasNoDemo", "runtimeClasspath", "DMG")

val releaseApk = registerReleaseCopy(
  "releaseApk",
  mapOf(
    "Tessera-$releaseVersion.apk" to "androidApp/build/outputs/apk/release/androidApp-release.apk",
    "Tessera-$releaseVersion-mapping.txt" to "androidApp/build/outputs/mapping/release/mapping.txt",
  ),
  keep = listOf("*.dmg"),
) {
  description = "Builds the signed, R8-minified release APK and its mapping into build/release/."
  dependsOn(
    checkAndroidReleaseProperties,
    checkReleaseIsNotAProfileRecording,
    releaseApkHasNoDemo,
    ":androidApp:assembleRelease",
  )
}

val releaseMac = registerReleaseCopy(
  "releaseMac",
  mapOf("Tessera-$releaseVersion.dmg" to "desktopApp/build/release-dmg/Tessera-$releaseVersion.dmg"),
  keep = listOf("*.apk", "*-mapping.txt"),
) {
  description = "Builds the release DMG (notarized when configured) into build/release/."
  dependsOn(checkMacReleaseProperties, dmgHasNoDemo, ":desktopApp:releaseDmg")
  mustRunAfter(releaseApk)
}

tasks.register("release") {
  group = "distribution"
  description = "Builds the signed release APK and the DMG (notarized when configured) into build/release/."
  dependsOn(releaseApk, releaseMac)
}

class AppDataDir(@get:Internal val dir: File) : CommandLineArgumentProvider {
  override fun asArguments() = listOf("-Dsankaku.debug.dataDir=$dir")
}

val isolatedAppDataModules = setOf(
  projects.demo.path,
  projects.desktopApp.path,
)

val defaultBuildSlotCpus = 2
val testJvmMaxHeap = "768m"
val parallelTestForkCaps = mapOf(
  projects.sharedUI.path to 3,
)

fun resolveBuildSlotCpus(): Int {
  val raw = providers.environmentVariable("BUILD_SLOT_CPUS").orNull ?: return defaultBuildSlotCpus
  val parsed = raw.trim().toIntOrNull()
  require(parsed != null && parsed >= 1) {
    "BUILD_SLOT_CPUS must be a positive integer, was '$raw'"
  }
  return parsed
}

val buildSlotCpus = resolveBuildSlotCpus()

fun Test.isHeavyTier() = name == "heavyTest" || name.endsWith("Heavy")

val fastTestTimeLimit = 2.minutes
val runTestLimitAfterThreadDump = fastTestTimeLimit + 1.minutes

fun Test.failHangingTests() {
  systemProperty("junit.jupiter.execution.timeout.default", "${fastTestTimeLimit.inWholeSeconds} s")
  systemProperty("junit.jupiter.execution.timeout.mode", "disabled_on_debug")
  systemProperty("junit.jupiter.execution.timeout.thread.mode.default", "SEPARATE_THREAD")
  systemProperty("junit.jupiter.execution.timeout.threaddump.enabled", true)
  systemProperty("kotlinx.coroutines.test.default_timeout", runTestLimitAfterThreadDump.toString())
  testLogging { events.add(TestLogEvent.STANDARD_OUT) }
}

val kotlinAnalysisApiIsThreadSafe = false

fun Project.detektBaseline(analysis: String): RegularFile =
  layout.projectDirectory.file("detekt-baseline-${analysis.replaceFirstChar { it.lowercase() }}.xml")

val versionChecksLeftToRenovate = setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")

fun Lint.recordedIn(module: Project) {
  baseline = module.file("lint-baseline.xml")
  disable += versionChecksLeftToRenovate
}

subprojects {
  pluginManager.withPlugin("com.android.application") {
    extensions.configure<ApplicationExtension> { lint { recordedIn(this@subprojects) } }
  }
  pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
    extensions.configure<KotlinMultiplatformExtension> {
      targets.withType<KotlinMultiplatformAndroidLibraryTarget>().configureEach { lint { recordedIn(this@subprojects) } }
    }
  }

  pluginManager.withPlugin("dev.detekt") {
    val module = this@subprojects
    extensions.configure<DetektExtension> { parallel = kotlinAnalysisApiIsThreadSafe }
    tasks.withType<Detekt>().configureEach {
      val recorded = module.detektBaseline(name.removePrefix("detekt")).asFile
      baseline.fileProvider(module.providers.provider { recorded.takeIf { it.exists() } })
    }
    tasks.withType<DetektCreateBaselineTask>().configureEach {
      val buildRoot = module.layout.buildDirectory.get().asFile
      exclude { source -> source.file.startsWith(buildRoot) }
      baseline = module.detektBaseline(name.removePrefix("detektBaseline"))
    }
  }

  val modulePath = path
  val forkCap = parallelTestForkCaps[modulePath]
  val isolateAppData = modulePath in isolatedAppDataModules
  tasks.withType<Test>().configureEach {
    maxHeapSize = testJvmMaxHeap
    if (forkCap != null) {
      maxParallelForks = buildSlotCpus.coerceAtMost(forkCap)
    }
    if (isolateAppData) {
      val dataDir = layout.buildDirectory.dir("test-app-data/$name")
      jvmArgumentProviders += AppDataDir(dataDir.get().asFile)
      doFirst { dataDir.get().asFile.deleteRecursively() }
    }
    if (!isHeavyTier()) failHangingTests()
  }

  tasks.named { it == "fastCheck" }.configureEach {
    dependsOn(tasks.withType<Test>().named { it == "testAndroidHostTest" })
  }
}

val testCrashReportReader = tasks.register<Exec>("testCrashReportReader") {
  group = "verification"
  description = "Tests the script that translates an Android crash report."
  commandLine("bash", ".github/test-read-crash-report.sh")
}

tasks.register("fastCheck") {
  group = "verification"
  description = "Runs the fast checks that belong to no module: the crash report script's tests."
  dependsOn(testCrashReportReader)
}
