@file:UseSerializers(TabIdSerializer::class)

package dev.marzahn.sankaku.tabs

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

@Serializable
internal data class GoneItem(val item: PathItem, val after: TabId?)

internal data class BasePosition(val slot: Int, val inSlot: Int) : Comparable<BasePosition> {
  override fun compareTo(other: BasePosition): Int = compareValuesBy(this, other, { it.slot }, { it.inSlot })
}

internal sealed class BaseOrder {
  protected abstract val slots: IntRange

  protected abstract fun slot(index: Int): List<PathItem>

  protected abstract fun slotOf(id: TabId): Int?

  fun after(id: TabId): Sequence<PathItem> = sequence {
    val start = slotOf(id) ?: return@sequence
    yieldAll(slot(start).dropWhile { it.id != id }.drop(1))
    for (index in start + 1..slots.last) yieldAll(slot(index))
  }

  fun before(id: TabId): Sequence<PathItem> = sequence {
    val end = slotOf(id) ?: return@sequence
    yieldAll(slot(end).takeWhile { it.id != id }.asReversed())
    for (index in end - 1 downTo slots.first) yieldAll(slot(index).asReversed())
  }

  fun positionOf(id: TabId): BasePosition? {
    val index = slotOf(id) ?: return null
    val inSlot = slot(index).indexOfFirst { it.id == id }
    return if (inSlot < 0) null else BasePosition(index, inSlot)
  }
}

internal class RunOrder(
  private val run: PathBase.Run,
  private val queue: PathQueue,
  gone: List<GoneItem>,
) : BaseOrder() {
  private val goneItems = gone.associate { it.item.id to it.item }

  override val slots: IntRange get() = run.ids.indices

  override fun slot(index: Int): List<PathItem> {
    val id = run.ids[index]
    return listOf(queue.find(id) ?: goneItems[id] ?: PathItem(id, hidden = true))
  }

  override fun slotOf(id: TabId): Int? = run.positionOf(id)
}

internal class QueueOrder(
  private val queue: PathQueue,
  gone: List<GoneItem>,
  private val source: TabId? = null,
) : BaseOrder() {
  private val anchors = HashMap<TabId, TabId?>()
  private val goneAfter = HashMap<TabId?, MutableList<PathItem>>()

  init {
    for ((item, after) in gone.filter { it.item.id !in queue }) {
      val anchor = if (after in anchors) anchors[after] else after
      anchors[item.id] = anchor
      goneAfter.getOrPut(anchor) { mutableListOf() } += item
    }
  }

  override val slots: IntRange get() = 0..queue.size

  override fun slot(index: Int): List<PathItem> {
    val item = if (index == 0) null else queue[index - 1]
    return (listOfNotNull(item) + goneAfter[item?.id].orEmpty()).filter { source == null || it.head == source }
  }

  override fun slotOf(id: TabId): Int? {
    val anchor = if (id in anchors) anchors[id] else id
    return if (anchor == null) slots.first else queue.positionOf(anchor)?.plus(1)
  }

  fun all(): Sequence<PathItem> = slots.asSequence().flatMap(::slot)

  fun stretchesAround(ids: Collection<TabId>, reach: Int): List<BaseStretch> {
    val stretches = mutableListOf<IntRange>()
    for (held in ids.mapNotNull(::slotOf).sorted()) {
      val start = maxOf(held - reach, slots.first)
      val end = minOf(held + reach, slots.last)
      val previous = stretches.lastOrNull()
      if (previous == null || start > previous.last + 1) {
        stretches += start..end
      } else {
        stretches[stretches.lastIndex] = previous.first..end
      }
    }
    return stretches.map { BaseStretch(maxOf(it.first - 1, 0), it.flatMap(::slot)) }
  }
}

@Serializable
internal data class BaseStretch(val itemsBefore: Int, val items: List<PathItem>) {
  fun startIn(queue: PathQueue, atMost: Int): Int =
    items.firstNotNullOfOrNull { queue.positionOf(it.id) } ?: minOf(itemsBefore, atMost)
}
