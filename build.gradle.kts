import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget
import java.util.concurrent.Callable

plugins {
  base
  alias(libs.plugins.androidApplication) apply false
  alias(libs.plugins.androidMultiplatformLibrary) apply false
  alias(libs.plugins.composeMultiplatform) apply false
  alias(libs.plugins.composeCompiler) apply false
  alias(libs.plugins.kotlinJvm) apply false
  alias(libs.plugins.kotlinMultiplatform) apply false
  alias(libs.plugins.kotlinx.serialization) apply false
  alias(libs.plugins.koin.compiler) apply false
  alias(libs.plugins.aboutlibraries) apply false

  alias(libs.plugins.ben.manes.versions)
  alias(libs.plugins.version.catalog.update)
}

private val preRelease = Regex("""(?i)[.-](alpha|beta|rc|cr|m|eap|dev|snapshot|compat)[.\d-]*""")

private fun isPreRelease(version: String) = preRelease.containsMatchIn(version)

private fun minorOf(version: String) = version.split('.').take(2).joinToString(".")

private val composeVersion = libs.versions.composeMultiplatform.get()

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
      "release: ${problem.get()} in ~/.gradle/gradle.properties (see the README's Releases section)"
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

val androidSigning = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")

fun androidSigningEnv(name: String) = "TESSERA_SIGNING_" + name.replace(Regex("([A-Z])"), "_$1").uppercase()

val checkAndroidReleaseProperties = registerPropertyCheck(
  "checkAndroidReleaseProperties",
  providers.provider {
    androidSigning.filter {
      providers.gradleProperty("tessera.signing.$it").orNull.isNullOrBlank() &&
        providers.environmentVariable(androidSigningEnv(it)).orNull.isNullOrBlank()
    }.let { missing ->
      if (missing.isEmpty()) "" else "set ${missing.joinToString { "tessera.signing.$it (or ${androidSigningEnv(it)})" }}"
    }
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
  app.tasks.named { it == "check" }.configureEach { dependsOn(guard) }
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
  dependsOn(checkAndroidReleaseProperties, releaseApkHasNoDemo, ":androidApp:assembleRelease")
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

val heavyTestKindTags = arrayOf("e2e", "ui", "screenshot")

val heavyTest = tasks.register("heavyTest") {
  group = "verification"
  description = "Runs the heavy test tier (e2e, ui, screenshot, and Android device tests) across every module."
}

val heavyHostTest = tasks.register("heavyHostTest") {
  group = "verification"
  description = "Runs the JVM and Android host heavy tests across every module."
}

val heavyDeviceTest = tasks.register("heavyDeviceTest") {
  group = "verification"
  description = "Runs the Android device heavy tests across every module."
}

fun moduleHeavyTest(module: Project): TaskProvider<Task> =
  if ("heavyTest" in module.tasks.names) {
    module.tasks.named("heavyTest")
  } else {
    module.tasks.register("heavyTest") {
      group = "verification"
      description = "Runs the heavy test tier in ${module.path}."
    }.also { registered ->
      heavyTest.configure { dependsOn(registered) }
    }
  }

fun wireHeavyTest(module: Project, fastTaskName: String, heavyTaskName: String) {
  val heavy = module.tasks.register<Test>(heavyTaskName) {
    group = "verification"
    description = "Runs tests tagged with ${heavyTestKindTags.joinToString()} from ${module.path}:$fastTaskName."
    useJUnitPlatform {
      includeTags(*heavyTestKindTags)
    }
    failOnNoDiscoveredTests = false
    testClassesDirs = module.files(Callable { module.tasks.named<Test>(fastTaskName).get().testClassesDirs })
    classpath = module.files(Callable { module.tasks.named<Test>(fastTaskName).get().classpath })
  }
  moduleHeavyTest(module).configure { dependsOn(heavy) }
  heavyHostTest.configure { dependsOn(heavy) }
}

subprojects {
  val forkCap = parallelTestForkCaps[path]
  val isolateAppData = path in isolatedAppDataModules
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
    if (!name.startsWith("heavy")) {
      useJUnitPlatform {
        excludeTags(*heavyTestKindTags)
      }
    }
  }

  plugins.withId("org.jetbrains.kotlin.multiplatform") {
    extensions.configure<KotlinMultiplatformExtension> {
      targets.withType<KotlinJvmTarget>().configureEach {
        if (file("src/jvmTest").exists() || file("src/commonTest").exists()) {
          wireHeavyTest(this@subprojects, "jvmTest", "heavyJvmTest")
        }
      }
    }
  }

  plugins.withId("com.android.kotlin.multiplatform.library") {
    extensions.configure<KotlinMultiplatformAndroidComponentsExtension> {
      onVariants { variant ->
        if (variant.hostTests.isNotEmpty()) {
          wireHeavyTest(this@subprojects, "testAndroidHostTest", "heavyAndroidHostTest")
        }
        if (variant.deviceTests.isNotEmpty()) {
          moduleHeavyTest(this@subprojects).configure {
            dependsOn("connectedAndroidDeviceTest")
          }
          heavyDeviceTest.configure {
            dependsOn("${this@subprojects.path}:connectedAndroidDeviceTest")
          }
        }
      }
    }
  }

  plugins.withId("org.jetbrains.kotlin.jvm") {
    if (file("src/test").exists()) {
      wireHeavyTest(this@subprojects, "test", "heavyJvmTest")
    }
  }

  plugins.withId("com.android.application") {
    if (file("src/test").exists()) {
      extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants(selector().withBuildType("debug")) { variant ->
          if (variant.hostTests.isNotEmpty()) {
            wireHeavyTest(this@subprojects, "testDebugUnitTest", "heavyDebugUnitTest")
          }
        }
      }
    }
  }
}

val expectedHeavyHostTasks = mapOf(
  projects.androidApp.path to setOf("heavyDebugUnitTest"),
  projects.demo.path to setOf("heavyJvmTest"),
  projects.desktopApp.path to setOf("heavyJvmTest"),
  projects.sharedLogic.path to setOf("heavyJvmTest", "heavyAndroidHostTest"),
  projects.sharedUI.path to setOf("heavyJvmTest", "heavyAndroidHostTest"),
)

val expectedHeavyDeviceTasks = mapOf(
  projects.sharedLogic.path to setOf("connectedAndroidDeviceTest"),
)

val expectedHeavyTasks = (expectedHeavyHostTasks.keys + expectedHeavyDeviceTasks.keys).associateWith { path ->
  expectedHeavyHostTasks[path].orEmpty() + expectedHeavyDeviceTasks[path].orEmpty()
}

val checkTestTierWiring = tasks.register("checkTestTierWiring") {
  group = "verification"
  description = "Fails if fast/heavy test tag filters or heavyTest task dependencies regress."
  val expectedTags = heavyTestKindTags.toSet()
  val problems = buildList {
    val rootHeavyTask = heavyTest.get()
    val rootHeavyDeps = rootHeavyTask.taskDependencies.getDependencies(rootHeavyTask).map { it.path }.toSet()
    val expectedHostPaths = expectedHeavyHostTasks.flatMap { (modulePath, tasks) -> tasks.map { "$modulePath:$it" } }.toSet()
    val actualHostPaths = heavyHostTest.get().let { task -> task.taskDependencies.getDependencies(task).map { it.path }.toSet() }
    if (actualHostPaths != expectedHostPaths) {
      add(":heavyHostTest dependencies $actualHostPaths do not match expected $expectedHostPaths")
    }
    val expectedDevicePaths = expectedHeavyDeviceTasks.flatMap { (modulePath, tasks) -> tasks.map { "$modulePath:$it" } }.toSet()
    val actualDevicePaths = heavyDeviceTest.get().let { task -> task.taskDependencies.getDependencies(task).map { it.path }.toSet() }
    if (actualDevicePaths != expectedDevicePaths) {
      add(":heavyDeviceTest dependencies $actualDevicePaths do not match expected $expectedDevicePaths")
    }
    for (module in subprojects) {
      val expectedModuleTasks = expectedHeavyTasks[module.path].orEmpty()
      val hasHeavyTask = "heavyTest" in module.tasks.names
      if (expectedModuleTasks.isEmpty() && hasHeavyTask) {
        add("${module.path}:heavyTest should not be registered")
      }
      if (expectedModuleTasks.isNotEmpty()) {
        if (!hasHeavyTask) {
          add("${module.path}:heavyTest is missing")
        } else {
          val moduleHeavy = module.tasks.named("heavyTest").get()
          if (moduleHeavy.path !in rootHeavyDeps) {
            add(":heavyTest does not depend on ${moduleHeavy.path}")
          }
          val actualDeps = moduleHeavy.taskDependencies.getDependencies(moduleHeavy).map { it.name }.toSet()
          for (expected in expectedModuleTasks) {
            if (expected !in actualDeps) {
              add("${moduleHeavy.path} does not depend on $expected (actual: $actualDeps)")
            }
          }
        }
      }
      if ("check" in module.tasks.names) {
        val checkTask = module.tasks.named("check").get()
        val checkDeps = checkTask.taskDependencies.getDependencies(checkTask).map { it.name }.toSet()
        val leakedHeavy = checkDeps.filter { it == "heavyTest" || it.startsWith("heavy") || it == "connectedAndroidDeviceTest" }
        if (leakedHeavy.isNotEmpty()) {
          add("${checkTask.path} depends on heavy tasks: $leakedHeavy")
        }
      }
      module.tasks.withType<Test>().forEach { testTask ->
        val options = testTask.options as? JUnitPlatformOptions
        if (options == null) {
          add("${testTask.path} does not use JUnit Platform")
        } else if (testTask.name.startsWith("heavy")) {
          if (!options.includeTags.containsAll(expectedTags)) {
            add("${testTask.path} includeTags ${options.includeTags} does not contain $expectedTags")
          }
          val excluded = options.excludeTags.intersect(expectedTags)
          if (excluded.isNotEmpty()) {
            add("${testTask.path} excludes heavy tags: $excluded")
          }
        } else {
          if (!options.excludeTags.containsAll(expectedTags)) {
            add("${testTask.path} excludeTags ${options.excludeTags} does not contain $expectedTags")
          }
        }
      }
    }
  }
  doLast {
    check(problems.isEmpty()) {
      "Test tier wiring check failed:\n" + problems.joinToString("\n") { " - $it" }
    }
  }
}

tasks.named("check") {
  dependsOn(checkTestTierWiring)
}
