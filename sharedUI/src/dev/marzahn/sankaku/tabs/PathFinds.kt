@file:UseSerializers(TabIdSerializer::class)

package dev.marzahn.sankaku.tabs

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

internal object TabIdSerializer : KSerializer<TabId> {
  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("dev.marzahn.sankaku.tabs.TabId", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: TabId) = encoder.encodeString(value.value)

  override fun deserialize(decoder: Decoder): TabId = TabId(decoder.decodeString())
}

@Serializable
internal sealed interface PathBase {
  @Serializable
  @SerialName("queue")
  data object Queue : PathBase

  @Serializable
  @SerialName("run")
  data class Run(val ids: List<TabId>) : PathBase {
    @Transient
    private val positions = ids.withIndex().associate { (position, id) -> id to position }

    fun positionOf(id: TabId): Int? = positions[id]
  }

  @Serializable
  @SerialName("source")
  data class Source(val head: TabId) : PathBase
}

@Serializable
internal data class Spot(val id: TabId, val find: Int? = null)

@Serializable
internal data class Visit(
  val step: Int,
  val spot: Spot,
  val baseItem: TabId,
  val placeChosenAt: Int? = null,
  val addedByClose: Boolean = false,
) {
  val id: TabId get() = spot.id

  val isPlace: Boolean get() = placeChosenAt != null

  val isOnBase: Boolean get() = spot.find == null && id == baseItem
}

@Serializable
internal enum class FindKind {
  OpenedSearch,
  OpenedAlone,
  KeptInSource,
  KeptOnPost,
  ForLater,
  ;

  companion object {
    fun opened(search: Boolean) = if (search) OpenedSearch else OpenedAlone

    fun kept(inSource: Boolean) = if (inSource) KeptInSource else KeptOnPost
  }
}

@Serializable
internal data class Find(
  val key: Int,
  val id: TabId,
  val kind: FindKind,
  val on: Spot,
  val baseItem: TabId,
  val round: Int,
  val shownAt: Int? = null,
  val left: Boolean = false,
) {
  val spot: Spot get() = Spot(id, key)

  val isToCome: Boolean get() = shownAt == null

  val isOpened: Boolean get() = kind == FindKind.OpenedSearch || kind == FindKind.OpenedAlone

  val isSearch: Boolean get() = kind == FindKind.OpenedSearch || kind == FindKind.ForLater

  val sourceWaitedFor: TabId? get() = on.id.takeIf { kind == FindKind.ForLater }

  val returnsToItsItem: Boolean get() = isOpened || kind == FindKind.KeptOnPost

  fun movedTo(spot: Spot): Find {
    val hangsOnTheBase = spot.find == null && kind != FindKind.ForLater
    return copy(on = spot, baseItem = if (hangsOnTheBase) spot.id else baseItem)
  }
}

internal interface FindIndex {
  val byKey: Map<Int, Find>

  operator fun get(spot: Spot): Find? = byKey[spot.find]

  fun outward(spot: Spot): Sequence<Spot> = generateSequence(spot) { this[it]?.on }
}

@Serializable
internal data class Finds(val all: List<Find> = emptyList()) : FindIndex {
  @Transient
  override val byKey: Map<Int, Find> = all.associateBy { it.key }

  operator fun plus(find: Find) = Finds(all + find)

  fun shown(visit: Visit) =
    Finds(all.map { if (it.isToCome && it.id == visit.id) it.copy(shownAt = visit.step) else it })

  fun toComeAgain(step: Int) =
    Finds(all.map { if (it.shownAt == step && !it.isOpened) it.copy(shownAt = null) else it })

  fun left(keys: Set<Int>) = Finds(all.map { if (it.key in keys) it.copy(left = true) else it })

  fun stillUsedBy(trail: List<Visit>): Finds {
    val spots = trail.map { it.spot } + all.filter { it.isToCome }.map { it.spot }
    val used = HashSet<Spot>()
    for (spot in spots) used += outward(spot).takeWhile { it !in used }
    return Finds(all.filter { it.spot in used })
  }
}

internal data class FindToCome(
  val id: TabId,
  val foundOn: List<TabId>,
  val waitsFor: TabId?,
  val afterPostsOf: TabId?,
)
