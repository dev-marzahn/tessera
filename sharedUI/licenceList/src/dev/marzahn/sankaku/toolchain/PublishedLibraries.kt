package dev.marzahn.sankaku.toolchain

import com.mikepenz.aboutlibraries.plugin.mapping.License
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.apache.maven.model.Model
import org.apache.maven.model.io.xpp3.MavenXpp3Reader
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.toPath

internal class PublishedLibraries(private val cache: Path) {
  fun licenceList(librariesByPlatform: Map<String, Set<LibraryVersion>>): LicenceList {
    val platforms = librariesByPlatform.flatMap { (platform, libraries) -> libraries.map { it to platform } }
      .groupBy({ (library, _) -> library }, { (_, platform) -> platform })
    val published = platforms.keys.associateWith(::licencesOf)
    val rootLibraries = platforms.keys.flatMap { root -> platformArtifacts(root).map { it to root } }.toMap()
    val libraries = platforms.keys.groupBy { rootLibraries[it] ?: it }.map { (root, artifacts) ->
      ListedLibrary(
        uniqueId = "${root.group}:${root.artifact}",
        artifactVersion = root.version,
        name = nameOf(root),
        licences = artifacts.flatMap { published.getValue(it) }.map { it.id }.toSet(),
        targets = artifacts.flatMap { platforms.getValue(it) }.toSortedSet(),
      )
    }
    return LicenceList(libraries, published.values.flatten().associate { it.id to Licence(it.name) })
  }

  private fun nameOf(library: LibraryVersion): String =
    pomAndParents(library).firstNotNullOfOrNull { it.name }.orEmpty()
      .replace($$"${project.artifactId}", library.artifact)

  private fun licencesOf(library: LibraryVersion): List<License> =
    pomAndParents(library).map { it.licenses }.firstOrNull { it.isNotEmpty() }.orEmpty()
      .map { License(it.name.orEmpty(), it.url) }

  private fun pomAndParents(library: LibraryVersion): Sequence<Model> =
    generateSequence(readPom(file(library, "pom"))) { child -> cachedParent(child)?.let(::readPom) }

  private fun cachedParent(child: Model): Path? =
    child.parent?.let { file(LibraryVersion(it.groupId, it.artifactId, it.version), "pom") }?.takeIf { it.exists() }

  private fun readPom(file: Path): Model = file.inputStream().use { MavenXpp3Reader().read(it) }

  private fun platformArtifacts(root: LibraryVersion): List<LibraryVersion> {
    val metadata = file(root, "module")
    if (!metadata.exists()) return emptyList()
    return LenientJson.decodeFromString<GradleMetadata>(metadata.readText()).variants.mapNotNull { it.availableAt }
      .map { LibraryVersion(it.group, it.module, it.version) }
  }

  private fun file(library: LibraryVersion, extension: String): Path = with(library) {
    cache.resolve("${group.replace('.', '/')}/$artifact/$version/$artifact-$version.$extension")
  }

  companion object {
    fun inCacheOfThisBuild(): PublishedLibraries {
      val jar = Model::class.java.protectionDomain.codeSource.location.toURI().toPath()
      return PublishedLibraries(generateSequence(jar) { it.parent }.first { it.name == ".m2.cache" })
    }
  }
}

private val License.id: String get() = spdxId ?: hash

@Serializable
private data class GradleMetadata(val variants: List<Variant> = emptyList())

@Serializable
private data class Variant(@SerialName("available-at") val availableAt: AvailableAt? = null)

@Serializable
private data class AvailableAt(val group: String, val module: String, val version: String)
