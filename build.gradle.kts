import info.solidsoft.gradle.pitest.PitestPluginExtension
import info.solidsoft.gradle.pitest.PitestTask
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
  alias(libs.plugins.androidApplication) apply false
  alias(libs.plugins.androidMultiplatformLibrary) apply false
  alias(libs.plugins.composeMultiplatform) apply false
  alias(libs.plugins.composeCompiler) apply false
  alias(libs.plugins.kotlinJvm) apply false
  alias(libs.plugins.kotlinMultiplatform) apply false
  alias(libs.plugins.kotlinx.serialization) apply false
  alias(libs.plugins.koin.compiler) apply false
  alias(libs.plugins.aboutlibraries) apply false
  alias(libs.plugins.pitest) apply false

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

fun configureIsolatedTestAppData(target: Project, testTask: TaskProvider<Test>) {
  val dataDir = target.layout.buildDirectory.dir("test-app-data")
  testTask.configure {
    jvmArgumentProviders += AppDataDir(dataDir.get().asFile)
    doFirst { dataDir.get().asFile.deleteRecursively() }
  }
}

val defaultBuildSlotCpus = 2
val testJvmMaxHeap = "768m"
val pitestMinionMaxHeap = "1g"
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

subprojects {
  val forkCap = parallelTestForkCaps[path]
  tasks.withType<Test>().configureEach {
    maxHeapSize = testJvmMaxHeap
    if (forkCap != null) {
      maxParallelForks = buildSlotCpus.coerceAtMost(forkCap)
    }
  }
}

val mutationModules = listOf(
  projects.sharedLogic.path,
  projects.sharedUI.path,
  projects.demo.path,
  projects.desktopApp.path,
)

fun listFromEnvironment(name: String): Provider<List<String>> =
  providers.environmentVariable(name)
    .map { raw -> raw.split(',').map(String::trim).filter(String::isNotEmpty).distinct() }
    .orElse(emptyList())

val mutationTargets = listFromEnvironment("MUTATION_TARGETS")
val chosenMutationTests = listFromEnvironment("MUTATION_TESTS")
val chosenMutationModules = listFromEnvironment("MUTATION_MODULES")

val pitestDefaultsWithoutNullReturns = setOf(
  "CONDITIONALS_BOUNDARY",
  "EMPTY_RETURNS",
  "FALSE_RETURNS",
  "INCREMENTS",
  "INVERT_NEGS",
  "MATH",
  "NEGATE_CONDITIONALS",
  "PRIMITIVE_RETURNS",
  "TRUE_RETURNS",
  "VOID_METHOD_CALLS",
)

fun pitestJvmArgs(target: Project, testTask: TaskProvider<Test>, pitestDataDir: Provider<Directory>): Provider<List<String>> =
  target.providers.provider {
    val test = testTask.get()
    val usesAppDataDir = test.jvmArgumentProviders.any { it is AppDataDir }
    val inheritedProviders = test.jvmArgumentProviders
      .filterNot { it is AppDataDir }
      .flatMap { it.asArguments() }
    val pitestAppDataArg = if (usesAppDataDir) AppDataDir(pitestDataDir.get().asFile).asArguments() else emptyList()
    listOf("-Xmx$pitestMinionMaxHeap") +
      test.jvmArgs.orEmpty() +
      test.systemProperties.map { (key, value) -> "-D$key=$value" } +
      inheritedProviders +
      pitestAppDataArg
  }

fun configurePitestTask(target: Project, task: PitestTask, testTask: TaskProvider<Test>) {
  val targets = mutationTargets
  val pitestDataDir = target.layout.buildDirectory.dir("pitest-app-data")
  val usesAppDataDir = target.providers.provider {
    testTask.get().jvmArgumentProviders.any { it is AppDataDir }
  }
  task.targetClasses.set(targets)
  task.targetTests.set(chosenMutationTests.zip(targets) { tests, classes -> tests.ifEmpty { classes } })
  task.outputFormats.set(setOf("XML"))
  task.timestampedReports.set(false)
  task.failWhenNoMutations.set(false)
  task.threads.set(buildSlotCpus)
  task.reportDir.set(target.layout.buildDirectory.dir("reports/pitest"))
  task.useAdditionalClasspathFile.set(true)
  task.additionalClasspathFile.set(target.layout.buildDirectory.file("pitestClasspath"))
  task.defaultFileForHistoryData.set(target.layout.buildDirectory.file("pitHistory.txt"))
  task.enableDefaultIncrementalAnalysis.set(false)
  task.mutators.set(pitestDefaultsWithoutNullReturns)
  task.avoidCallsTo.set(
    setOf(
      "kotlin.jvm.internal",
      "kotlin.ResultKt",
      "kotlinx.coroutines",
      "kotlin.coroutines",
      "java.util.logging",
      "org.slf4j",
      "org.apache.log4j",
      "org.apache.logging.log4j",
      "org.apache.commons.logging",
    ),
  )
  task.excludedClasses.set(setOf("*\$\$serializer", "*\$\$inlined\$*"))
  task.excludedMethods.set(
    setOf(
      "component*",
      "copy",
      "equals",
      "hashCode",
      "toString",
      "*\$default",
      "write\$Self*",
    ),
  )
  task.childProcessJvmArgs.set(pitestJvmArgs(target, testTask, pitestDataDir))
  task.doFirst {
    check(targets.get().isNotEmpty()) {
      "Set MUTATION_TARGETS to comma-separated class globs (for example, MUTATION_TARGETS='dev.marzahn.sankaku.data.OutboxSender*')."
    }
    if (usesAppDataDir.get()) {
      pitestDataDir.get().asFile.deleteRecursively()
    }
  }
  task.outputs.upToDateWhen { false }
}

fun configureMutation(target: Project) {
  val pitestVersionProvider = libs.versions.pitest.asProvider()
  target.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
    target.pluginManager.apply("info.solidsoft.pitest")
    target.dependencies.addProvider("pitest", pitestVersionProvider.map { "org.pitest:pitest-command-line:$it" })
    val kmp = target.extensions.getByType<KotlinMultiplatformExtension>()
    kmp.targets.matching { it.name == "jvm" }.configureEach {
      val jvmTest = target.tasks.named<Test>("jvmTest")
      if (target.path in isolatedAppDataModules) {
        configureIsolatedTestAppData(target, jvmTest)
      }
      val mainCompilation = compilations.getByName("main")
      val testCompilation = compilations.getByName("test")
      target.tasks.register<PitestTask>("pitest") {
        group = "verification"
        description = "Run PIT mutation analysis for JVM tests."
        mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
        rootDir = target.projectDir
        launchClasspath.from(target.configurations.named("pitest"))
        mutableCodePaths.from(mainCompilation.output.classesDirs)
        additionalClasspath.from(
          mainCompilation.output.allOutputs,
          testCompilation.output.allOutputs,
          testCompilation.runtimeDependencyFiles,
        )
        sourceDirs.from(mainCompilation.allKotlinSourceSets.map { it.kotlin.srcDirs })
        configurePitestTask(target, this, jvmTest)
      }
    }
  }
  target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
    val testTask = target.tasks.named<Test>("test")
    if (target.path in isolatedAppDataModules) {
      configureIsolatedTestAppData(target, testTask)
    }
    target.pluginManager.apply("info.solidsoft.pitest")
    target.extensions.configure<PitestPluginExtension> {
      pitestVersion.set(pitestVersionProvider)
    }
    target.tasks.named<PitestTask>("pitest") {
      configurePitestTask(target, this, testTask)
    }
  }
}

mutationModules.forEachIndexed { index, modulePath ->
  val target = project(modulePath)
  configureMutation(target)
  val earlierPitestTasks = mutationModules.take(index).map { "$it:pitest" }
  target.tasks.withType<PitestTask>().configureEach {
    mustRunAfter(earlierPitestTasks)
  }
}

subprojects {
  if (path !in mutationModules) {
    tasks.withType<PitestTask>().configureEach {
      error("$path configures pitest outside mutationModules; add it to mutationModules so pitest tasks run one at a time")
    }
  }
}

tasks.register("mutation") {
  group = "verification"
  description = "Runs PIT mutation testing in the JVM test modules MUTATION_MODULES names, or all of them (filter with MUTATION_TARGETS)."
  val chosen = chosenMutationModules.get()
  dependsOn(mutationModules.filter { chosen.isEmpty() || it in chosen }.map { "$it:pitest" })
}
