package dev.marzahn.sankaku.toolchain

import kotlinx.serialization.json.Json
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

@TaskAction
fun listLicences(
  moduleName: String,
  @Input dependencyFiles: List<Path>,
  @Input licences: Path,
  resourcesPackage: String,
  @Output resources: Path,
) {
  val dependencies = resolvedDependencies(moduleName)
  requireEveryModuleFile(dependencies.modules, dependencyFiles)

  val published = PublishedLibraries.inCacheOfThisBuild().licenceList(dependencies.librariesByPlatform)
  val list = published.completedWith(
    libraries = readAll<ListedLibrary>(licences.resolve("libraries")),
    texts = readAll<LicenceText>(licences.resolve("licenses")),
  )
  resources.resolve("composeResources/$resourcesPackage/files").createDirectories()
    .resolve("aboutlibraries.json").writeText(Json.encodeToString(list))
}

private fun requireEveryModuleFile(modules: Set<String>, dependencyFiles: List<Path>) {
  val listed = dependencyFiles.filter { it.name == "module.yaml" }.map { it.parent.name }
  val missing = modules - listed.toSet()
  check(missing.isEmpty()) {
    "Add the module.yaml of ${missing.joinToString()} to dependencyFiles in sharedUI/licenceList/plugin.yaml. " +
      "Without it, a change to its dependencies doesn't reach the list of licences."
  }
}

private inline fun <reified T> readAll(folder: Path): List<T> =
  folder.listDirectoryEntries("*.json").sorted().map { LenientJson.decodeFromString<T>(it.readText()) }

internal val LenientJson = Json { ignoreUnknownKeys = true }
