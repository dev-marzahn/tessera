package dev.marzahn.sankaku.toolchain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class LicenceList(
  val libraries: List<ListedLibrary>,
  @SerialName("licenses") val licences: Map<String, Licence>,
) {
  fun completedWith(libraries: List<ListedLibrary>, texts: List<LicenceText>): LicenceList {
    val own = libraries.associateBy { it.uniqueId }
    val completed = this.libraries.map { library -> own[library.uniqueId]?.let(library::completedWith) ?: library }
    val added = own - this.libraries.map { it.uniqueId }.toSet()
    return LicenceList(
      libraries = (completed + added.values).sortedBy { it.uniqueId },
      licences = licences + texts.associate { it.id to Licence(it.name, it.content) },
    )
  }
}

@Serializable
internal data class ListedLibrary(
  val uniqueId: String,
  val artifactVersion: String? = null,
  val name: String = "",
  @SerialName("licenses") val licences: Set<String> = emptySet(),
  val targets: Set<String> = emptySet(),
) {
  fun completedWith(own: ListedLibrary): ListedLibrary = copy(
    artifactVersion = own.artifactVersion ?: artifactVersion,
    name = own.name.ifEmpty { name },
    licences = own.licences + licences,
  )
}

@Serializable
internal data class Licence(val name: String, val content: String? = null)

@Serializable
internal data class LicenceText(@SerialName("hash") val id: String, val name: String, val content: String)
