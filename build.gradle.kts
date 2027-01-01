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
  keep { keepUnusedVersions = true }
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

fun projectsReachedFrom(root: ResolvedComponentResult): Set<String> {
  val reached = mutableSetOf<ResolvedComponentResult>()
  val next = ArrayDeque(listOf(root))
  while (next.isNotEmpty()) {
    val component = next.removeFirst()
    if (reached.add(component)) next += component.dependencies.filterIsInstance<ResolvedDependencyResult>().map { it.selected }
  }
  return reached.mapNotNull { (it.id as? ProjectComponentIdentifier)?.projectPath }.toSet()
}

fun registerNoDemoCheck(app: Project, name: String, classpath: String, shipped: String, packagedBy: String) {
  val demo = projects.demo.path
  val guard = app.tasks.register(name) {
    group = "verification"
    description = "Fails if the $shipped's classpath contains $demo."
    val shippedProjects = app.configurations.named(classpath).flatMap { files ->
      files.incoming.resolutionResult.rootComponent.map { root -> projectsReachedFrom(root) }
    }
    doLast { check(demo !in shippedProjects.get()) { "$demo is on the $shipped's classpath" } }
  }
  app.tasks.named { it == "check" || it == "fastCheck" || it == packagedBy }.configureEach { dependsOn(guard) }
}

registerNoDemoCheck(
  app = project(projects.androidApp.path),
  name = "checkReleaseApkHasNoDemo",
  classpath = "releaseRuntimeClasspath",
  shipped = "release APK",
  packagedBy = "assembleRelease",
)

registerNoDemoCheck(
  app = project(projects.desktopApp.path),
  name = "checkDmgHasNoDemo",
  classpath = "runtimeClasspath",
  shipped = "DMG",
  packagedBy = "createDistributable",
)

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

val changedFilesDetekt = "detektChanged"
val nightlyFastCheck = "nightlyFastCheck"
val modulesWithOnlyNonDebugDetekt = setOf(projects.smokeTest.path)

val kotlinAnalysisApiIsThreadSafe = false

val baselinesInKotlinToolchainModules = mapOf(
  "deviceTestAndroid" to "deviceTest/detekt-baseline-main.xml",
  "demoLauncher" to "demoLauncher/detekt-baseline-main.xml",
)

fun Project.detektBaseline(analysis: String): RegularFile {
  val name = analysis.replaceFirstChar { it.lowercase() }
  return layout.projectDirectory.file(baselinesInKotlinToolchainModules[name] ?: "detekt-baseline-$name.xml")
}

val versionChecksLeftToRenovate = setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")

fun Lint.recordedIn(module: Project) {
  baseline = module.file("lint-baseline.xml")
  disable += versionChecksLeftToRenovate
}

class SourceSetFolders(val kotlin: String, val resources: String)

fun mainFolders(platform: String = "") = SourceSetFolders("src$platform", "resources$platform")

fun testFolders(platform: String = "") = SourceSetFolders("test$platform", "testResources$platform")

val multiplatformFolders = mapOf(
  "commonMain" to mainFolders(),
  "jvmMain" to mainFolders("@jvm"),
  "androidMain" to mainFolders("@android"),
  "commonTest" to testFolders(),
  "jvmTest" to testFolders("@jvm"),
  "androidHostTest" to testFolders("@android"),
  "androidDeviceTest" to SourceSetFolders("deviceTest/src", "deviceTest/resources"),
)

subprojects {
  pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
    extensions.configure<KotlinMultiplatformExtension> {
      sourceSets.named { it in multiplatformFolders }.configureEach {
        val folders = multiplatformFolders.getValue(name)
        kotlin.setSrcDirs(listOf(folders.kotlin))
        resources.setSrcDirs(listOf(folders.resources))
      }
    }
  }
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

  pluginManager.withPlugin("conventions.detekt") {
    tasks.named { it == "fastCheck" }.configureEach {
      setDependsOn(dependsOn - wholeModuleDetekt())
      dependsOn(changedFilesDetekt)
    }
    val detektWholeModule = tasks.register("detektWholeModule") {
      group = "verification"
      description = "Runs the typed detekt of check on the whole module."
      dependsOn(provider { tasks.getByName("check").wholeModuleDetekt() })
    }
    tasks.register(nightlyFastCheck) {
      group = "verification"
      description = "Runs the checks of fastCheck, with typed detekt on the whole module instead of the changed files."
      dependsOn(provider { tasks.getByName("fastCheck").dependsOn - changedFilesDetekt })
      dependsOn(detektWholeModule)
    }
  }
}

fun Task.wholeModuleDetekt(): Set<Any> {
  val wholeModule = dependsOn.filter { it is TaskCollection<*> && it.any { task -> task is Detekt } }.toSet()
  check(wholeModule.isNotEmpty() || project.path in modulesWithOnlyNonDebugDetekt) {
    "$path has no typed detekt among its direct dependencies. If the conventions now add it in another way, " +
      "adapt wholeModuleDetekt() in the root build.gradle.kts."
  }
  return wholeModule
}

val testCrashReportReader = tasks.register<Exec>("testCrashReportReader") {
  group = "verification"
  description = "Tests the script that translates an Android crash report."
  commandLine("bash", ".github/test-read-crash-report.sh")
}

val fastCheckOfNoModule = tasks.register("fastCheck") {
  group = "verification"
  description = "Runs the fast checks that belong to no module: the crash report script's tests."
  dependsOn(testCrashReportReader)
}

tasks.register(nightlyFastCheck) {
  group = "verification"
  description = "Runs the root project's fastCheck, which has no detekt to widen."
  dependsOn(fastCheckOfNoModule)
}
