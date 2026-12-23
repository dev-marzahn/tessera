package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class NothingFadesTest {
  private val start = Instant.parse("2026-11-01T12:00:00Z")
  private var now = start
  private val clock = object : Clock {
    override fun now() = now
  }
  private val file = InMemoryTextFile()

  private fun grid(vararg tags: String) = Route.Grid(tags.toList())

  private fun post(id: String) = Route.Post(id, "md5$id", listOf("a"), label = "Post $id")

  private fun launch() = TabsController(FileTabStateStore(file), clock = clock)

  private fun saveUntouched() {
    val first = launch()
    first.open(grid("a"), background = false)
    first.openInBlock(listOf(post("p1")))
    first.open(grid("b"), background = true)
    first.activate(first.tabs.value.first().id)
    FileTabStateStore(file).save(first.saved())
  }

  @Test
  fun aLaunchAfterFourDaysFadesNoUntouchedSourceAndKeepsItsKeptPosts() {
    saveUntouched()

    now = start + 4.days
    val second = launch()

    assertEquals(listOf("Browse", "A", "Post p1", "B"), second.tabs.value.map { it.title })
    assertEquals(second.tabs.value[1].id, second.tabs.value[2].block)
    assertTrue(second.saved().faded.isEmpty())
  }

  @Test
  fun nothingIsDeletedHoweverLongTheAppWasClosed() {
    saveUntouched()

    now = start + 400.days
    val second = launch()

    assertEquals(listOf("Browse", "A", "Post p1", "B"), second.tabs.value.map { it.title })
  }

  private fun saved(
    id: String,
    vararg routes: Route,
    block: String? = null,
    keptAt: Long? = null,
    place: GridPlace? = null,
  ) =
    SavedTab(id, routes.toList(), block = block, place = place, keptAt = keptAt)

  private fun placeAt(post: String) = GridPlace(post, time = null)

  private fun savedPost(number: Long, block: String? = null, closedSource: String? = null) =
    saved("kept-$number", post("$number"), block = block, keptAt = number)
      .copy(closedSource = closedSource?.let(::listOf))

  private fun savedUntitledPost(number: Long, title: String) =
    saved("kept-$number", Route.Post("$number", "md5", listOf("a")), keptAt = number).copy(title = title)

  private fun fadedSource(tag: String, at: Long, vararg kept: SavedTab, place: GridPlace? = null) =
    SavedFaded(at, listOf(saved("$tag-$at", grid(tag), place = place)) + kept)

  private data class Item(
    val title: String,
    val block: String? = null,
    val keptAt: Long? = null,
    val place: String? = null,
  )

  private fun TabsController.items(): List<Item> {
    val titles = tabs.value.associate { it.id to it.title }
    return tabs.value.map { tab ->
      Item(tab.title, tab.block?.let { titles[it] ?: it.value }, tab.keptAt?.epochSeconds, tab.place?.post)
    }
  }

  @Test
  fun fadedSourcesComeBackAmongOpenSourcesAndPostsLeftFromClosedOnes() {
    FileTabStateStore(file).save(
      SavedTabs(
        activeIndex = 0,
        tabs = listOf(
          saved("browse", grid()),
          saved("open", grid("open"), place = placeAt("p0")),
          savedPost(1, block = "open"),
          savedPost(2, block = "closed", closedSource = "left"),
          savedPost(3, block = "closed", closedSource = "left"),
          savedPost(4, block = "other", closedSource = "other"),
        ),
        faded = listOf(
          fadedSource("twice", at = 60, savedPost(9), place = placeAt("p9")),
          fadedSource("alone", at = 50),
          fadedSource("left", at = 40, savedPost(8)),
          fadedSource("twice", at = 30, savedPost(7), place = placeAt("p7")),
          fadedSource("left", at = 20, savedUntitledPost(6, title = "Sixth")),
          fadedSource("open", at = 10, savedPost(5)),
          SavedFaded(at = 5, tabs = emptyList()),
        ),
      ),
    )

    assertEquals(
      listOf(
        Item("Browse"),
        Item("Open", place = "p0"),
        Item("Post 1", block = "Open", keptAt = 1),
        Item("Post 5", block = "Open", keptAt = 5),
        Item("Left"),
        Item("Sixth", block = "Left", keptAt = 6),
        Item("Post 2", block = "Left", keptAt = 2),
        Item("Post 3", block = "Left", keptAt = 3),
        Item("Post 8", block = "Left", keptAt = 8),
        Item("Post 4", block = "other", keptAt = 4),
        Item("Twice", place = "p7"),
        Item("Post 7", block = "Twice", keptAt = 7),
        Item("Post 9", block = "Twice", keptAt = 9),
        Item("Alone"),
      ),
      launch().items(),
    )
  }

  private fun queueChangesAtLaunch(faded: Int): Int {
    val blocks = List(faded) { fadedSource("tag_$it", at = it.toLong(), savedPost(it.toLong())) }
    FileTabStateStore(file).save(SavedTabs(activeIndex = 0, tabs = listOf(saved("browse", grid())), faded = blocks))
    val tabs = launch()
    assertEquals(1 + 2 * faded, tabs.tabs.value.size)
    return tabs.queueIndex().version
  }

  @Test
  fun theQueueChangesOnceHoweverManyFadedSourcesComeBack() {
    assertEquals(listOf(0, 1, 1), listOf(0, 1, 30).map(::queueChangesAtLaunch))
  }

  @Test
  fun aSavedFadedListComesBackAtTheEndTheOneThatFadedFirstFirstEachWithItsKeptPostsAsABlock() {
    val browse = saved("browse", grid())
    val open = saved("open", grid("open"))
    val late = SavedFaded(
      at = (start - 1.days).epochSeconds,
      tabs = listOf(
        saved("late", grid("late")),
        saved("late-kept", post("p2"), block = "late", keptAt = start.epochSeconds),
      ),
    )
    val early = SavedFaded(
      at = (start - 10.days).epochSeconds,
      tabs = listOf(
        saved("early", grid("early"), place = GridPlace("p9", time = null)),
        saved("early-kept-1", post("p3"), block = "early", keptAt = start.epochSeconds),
        saved("early-kept-2", post("p4"), block = "early", keptAt = start.epochSeconds),
      ),
    )
    FileTabStateStore(file).save(SavedTabs(activeIndex = 0, tabs = listOf(browse, open), faded = listOf(late, early)))

    val tabs = launch()

    val all = tabs.tabs.value
    assertEquals(listOf("Browse", "Open", "Early", "Post p3", "Post p4", "Late", "Post p2"), all.map { it.title })
    val earlySource = all[2]
    assertEquals(GridPlace("p9", time = null), earlySource.place)
    assertEquals(listOf(earlySource.id, earlySource.id), all.subList(3, 5).map { it.block })
    assertEquals(all[5].id, all[6].block)
    assertNull(all[5].block)
    assertEquals("Browse", tabs.activeTab.title)
    assertTrue(tabs.saved().faded.isEmpty())
    assertEquals(7, tabs.saved().tabs.size)
  }

  @Test
  fun aFadedSourceWhoseSearchIsOpenAgainBringsOnlyItsKeptPostsIntoThatSourcesBlock() {
    val browse = saved("browse", grid())
    val open = saved("open", grid("a"))
    val other = saved("other", grid("z"))
    val faded = SavedFaded(
      at = start.epochSeconds,
      tabs = listOf(
        saved("old-a", grid("a")),
        saved("old-kept", post("p5"), block = "old-a", keptAt = start.epochSeconds),
      ),
    )
    FileTabStateStore(file).save(SavedTabs(activeIndex = 0, tabs = listOf(browse, open, other), faded = listOf(faded)))

    val tabs = launch()

    assertEquals(listOf("Browse", "A", "Post p5", "Z"), tabs.tabs.value.map { it.title })
    assertEquals(tabs.tabs.value[1].id, tabs.tabs.value[2].block)
  }
}
