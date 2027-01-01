import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
  id("conventions.kotlin-jvm")
  alias(conventions.plugins.compose.multiplatform)
  alias(conventions.plugins.kotlin.compose)
  alias(conventions.plugins.koin.compiler)
}

koinCompiler {
  strictSafety = true
}

val demoLauncher = sourceSets.create("demoLauncher") {
  compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
}

kotlin.sourceSets.named(demoLauncher.name) {
  kotlin.setSrcDirs(listOf("demoLauncher/src"))
}

dependencies {
  implementation(projects.sharedUI)
  implementation(compose.desktop.currentOs)
  implementation(conventions.kotlinx.coroutines.swing)
  implementation(conventions.jna)
  demoLauncher.implementationConfigurationName(projects.demo)
}

sourceSets.test {
  compileClasspath += demoLauncher.output
  runtimeClasspath += demoLauncher.output + demoLauncher.runtimeClasspath
}

tasks.register<JavaExec>("runDemo") {
  group = "compose desktop"
  description = "Runs the app in demo mode: bundled demo posts, no Sankaku connection, nothing stored."
  javaLauncher = tasks.named<JavaExec>("run").flatMap { it.javaLauncher }
  val appJvmArgs = tasks.named<JavaExec>("run").map { app ->
    app.jvmArgs.orEmpty() + app.systemProperties.map { (key, value) -> "-D$key=$value" }
  }
  dependsOn("prepareAppResources")
  mainClass = "dev.marzahn.sankaku.DemoMainKt"
  classpath(sourceSets.main.map { it.runtimeClasspath }, demoLauncher.output, demoLauncher.runtimeClasspath)
  jvmArgumentProviders += CommandLineArgumentProvider { appJvmArgs.get() }
}

tasks.withType<JavaExec>().configureEach {
  val forwarded = providers.systemPropertiesPrefixedBy("sankaku.")
  jvmArgumentProviders += CommandLineArgumentProvider {
    forwarded.get().map { (key, value) -> "-D$key=$value" }
  }
}

val lowestVersionMacOsAccepts = "1.0.0"

compose.desktop {
  application {
    mainClass = "dev.marzahn.sankaku.MainKt"
    jvmArgs += "-Xmx512m"

    nativeDistributions {
      targetFormats(TargetFormat.Dmg)
      packageName = "Tessera"
      packageVersion = providers.gradleProperty("conventionsPackageVersion").getOrElse(lowestVersionMacOsAccepts)
      modules("java.instrument", "java.management", "java.naming", "jdk.crypto.ec", "jdk.unsupported")
      macOS {
        bundleID = "dev.marzahn.tessera"
        iconFile = project.file("src/main/resources/icon.icns")
      }
    }
  }
}
