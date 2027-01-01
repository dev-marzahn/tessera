@file:UseSerializers(TabIdSerializer::class)

package dev.marzahn.sankaku.tabs

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

@Serializable
internal data class PathItem(
  val id: TabId,
  val head: TabId = id,
  val isSource: Boolean = false,
  val hidden: Boolean = false,
)

internal class PathQueue(private val items: List<PathItem>) {
  private val positions = items.withIndex().associate { (position, item) -> item.id to position }

  val size: Int get() = items.size

  operator fun get(position: Int): PathItem = items[position]

  fun getOrNull(position: Int): PathItem? = items.getOrNull(position)

  operator fun contains(id: TabId): Boolean = id in positions

  fun find(id: TabId): PathItem? = positions[id]?.let(items::get)

  fun positionOf(id: TabId): Int? = positions[id]

  fun isSource(id: TabId): Boolean = find(id)?.isSource == true

  fun shows(id: TabId): Boolean = find(id)?.hidden == false
}
