package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.data.SavedJson
import kotlin.test.assertEquals

internal fun block(source: String, vararg kept: String): List<PathItem> =
  listOf(PathItem(TabId(source), isSource = true)) + kept.map { PathItem(TabId(it), TabId(source)) }

internal class PathWalker(items: List<PathItem>, base: PathBase, at: String) {
  private var items = items
    set(value) {
      field = value
      queue = PathQueue(value)
    }
  private var itemsWithClosed = items
  private val later = mutableSetOf<TabId>()

  var path = QueuePath(base, TabId(at))

  var queue = PathQueue(items)
    private set

  val shown: String get() = path.shown.value

  fun toCome(): List<String> = path.toCome(queue).map { it.id.value }

  fun toComeFrom(): List<String> = path.toCome(queue).map { find ->
    val from = find.foundOn.first()
    "${find.id.value} ${if (from == find.afterPostsOf) "after" else "on"} ${from.value}"
  }

  fun opens(id: String) = moves { it.opened(TabId(id), queue) }

  fun keeps(vararg ids: String) = ids.forEach { id -> moves { it.kept(TabId(id), queue) } }

  fun opensForLater(id: String) = moves { it.openedForLater(TabId(id), queue) }

  fun chooses(id: String, base: PathBase = path.base) = moves { it.placeChosen(TabId(id), base) }

  fun choosesFind(id: String) = moves { path ->
    val listed = path.toCome(queue).map { it.id }
    path.findChosen(QueueChange.FindChosen(TabId(id), listed, AfterFind.BaseGoesOn()), queue)
  }

  fun swipesOn(): String? = path.forward(queue)?.let {
    path = it
    shown
  }

  fun swipesBack(): String? = path.swipeBack(queue)?.let {
    path = it
    shown
  }

  fun back(): PathBack = path.back(queue)

  fun goesBack(): String? = (back() as? PathBack.GoesTo)?.let {
    path = it.path
    shown
  }

  fun swipesOnThrough(vararg ids: String) = assertEquals(ids.toList(), ids.map { swipesOn() })

  fun swipesBackThrough(vararg ids: String) = assertEquals(ids.toList(), ids.map { swipesBack() })

  fun swipesOnToTheEnd(): List<String> = generateSequence { swipesOn() }.take(200).toList()

  fun loses(vararg ids: String) {
    val before = queue
    items = items.filter { it.id.value !in ids }
    moves { it.itemsLeft(before, queue) }
  }

  fun undoesClosing(id: String, newId: String = id) {
    fun TabId.now() = if (value == id) TabId(newId) else this
    val present = items.associateBy { it.id }
    itemsWithClosed = itemsWithClosed.map { it.copy(id = it.id.now(), head = it.head.now()) }
    items = itemsWithClosed.mapNotNull { item ->
      if (item.id.value == newId) item else present[item.id]?.copy(head = item.head)
    }
    moves { it.reopened(mapOf(TabId(id) to TabId(newId)), TabId(newId)) }
  }

  fun decided(): Set<String> {
    val queue = queue
    return itemsWithClosed.map { it.id }.filter { path.isDecided(it, queue) }.mapTo(HashSet()) { it.value }
  }

  fun hides(vararg ids: String) {
    items = items.map { it.copy(hidden = it.id.value in ids) }
  }

  fun relaunches() {
    later += path.swipedPast
    val reopenable = itemsWithClosed.map { it.id }.filterNotTo(HashSet()) { it in queue }
    val saved = SavedJson.encodeToString(path.saved(queue, reopenable, later))
    path = SavedJson.decodeFromString<SavedPath>(saved).restored(queue, later)
  }

  private fun moves(move: (QueuePath) -> QueuePath) {
    path = move(path)
  }
}

internal object WorkedExample {
  private val unseen = (1..48).map { "U$it" }

  val items: List<PathItem> =
    block("S", *unseen.take(5).toTypedArray()) +
      block("A", "a1", "a2", "a3") +
      block("B", "b1") +
      block("C", "c1") +
      block("D") +
      block("T", *unseen.drop(5).toTypedArray()) +
      listOf("r1", "r2").map { PathItem(TabId(it), TabId("S")) }

  fun run(at: String = "U3") = PathWalker(items, PathBase.Run(unseen.map(::TabId)), at)

  fun queue(at: String = "U3") = PathWalker(items, PathBase.Queue, at)

  fun toU4(): PathWalker = run().apply {
    opens("A")
    keeps("a1", "a2")
    swipesOnThrough("a1", "a2")
    opens("B")
    keeps("b1")
    swipesOnThrough("b1", "a2", "U3", "U4")
  }
}
