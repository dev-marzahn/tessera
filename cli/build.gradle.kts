plugins {
  id("conventions.kotlin-jvm")
  alias(conventions.plugins.kotlin.serialization)
  application
}

dependencies {
  implementation(projects.sharedLogic)
  implementation(conventions.ktor.client.okhttp)
  runtimeOnly(libs.slf4j.nop)
  testImplementation(conventions.ktor.client.mock)
}

application {
  mainClass = "dev.marzahn.sankaku.cli.MainKt"
}

tasks.named<JavaExec>("run") {
  workingDir = rootProject.projectDir
}
