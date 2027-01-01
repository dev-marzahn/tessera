package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.existingPosition
import dev.marzahn.sankaku.features.post.openTagForLater
import dev.marzahn.sankaku.features.post.openedForLaterText
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LaterOrderTest {
  private var tabs = TabsController()

  private fun titles() = tabs.tabs.value.map { it.title }

  private fun tab(title: String) = tabs.tabs.value.single { it.title == title }

  private fun show(title: String) = tabs.activate(tab(title).id)

  private fun later(tag: String) = tabs.open(Route.Grid(listOf(tag)), background = true)

  private fun tapTag(tag: String) = tabs.search(Route.Grid(listOf(tag)))

  private fun sourceAWithKeptA1A2ThenB() {
    val a = tabs.openSource("artist_a")
    tabs.openSource("artist_b")
    tabs.keepInto(a, "a1")
    tabs.keepInto(a, "a2")
    assertEquals(listOf("Browse", "Artist A", "a1", "a2", "Artist B"), titles())
  }

  @Test
  fun unwindingANowSearchPassesTheLaterOpensMadeFromInsideIt() {
    sourceAWithKeptA1A2ThenB()
    show("a2")
    tapTag("artist_t")
    later("artist_d")
    assertEquals("Artist T", tabs.activeTab.title)

    val path = List(3) { tabs.next().let { tabs.activeTab.title } }

    assertEquals(listOf("Artist D", "a2", "Artist B"), path)
  }

  @Test
  fun aLaterOpenMovedToTheFrontMovesOnToTheNextItemAndLeavesTheWayBack() {
    sourceAWithKeptA1A2ThenB()
    show("a2")
    tapTag("artist_t")
    later("artist_d")
    tabs.showAtStart(tab("Artist D").id)
    assertEquals(listOf("Artist D", "Browse", "Artist T", "Artist A", "a1", "a2", "Artist B"), titles())

    tabs.next()
    assertEquals("Browse", tabs.activeTab.title)
    show("Artist T")
    tabs.next()

    assertEquals("a2", tabs.activeTab.title)
  }

  @Test
  fun aClosedSearchReopenedNowKeepsItsWayBack() {
    sourceAWithKeptA1A2ThenB()
    show("a2")
    tapTag("artist_t")
    tabs.keep("t1")
    tabs.close(tab("Artist T").id)
    show("t1")

    tapTag("artist_t")
    assertEquals(listOf("Browse", "Artist T", "t1", "Artist A", "a1", "a2", "Artist B"), titles())
    tabs.next()
    assertEquals("t1", tabs.activeTab.title)
    tabs.next()

    assertEquals("a2", tabs.activeTab.title)
  }

  @Test
  fun anUndoneCloseKeepsTheLaterOrder() {
    tabs.openSource("artist_a")
    show("Artist A")
    later("artist_b")
    later("artist_c")
    val closed = tabs.close(tab("Artist B").id)!!
    tabs.reopen(closed)
    show("Artist A")

    later("artist_d")

    assertEquals(listOf("Browse", "Artist A", "Artist B", "Artist C", "Artist D"), titles())
  }

  @Test
  fun afterARowTapBringsABlockToTheFrontItsNextLaterOpenGoesAfterItsEarlierOnes() {
    tabs.openSource("artist_x")
    tabs.openSource("artist_a")
    show("Artist A")
    later("artist_b")
    assertEquals(listOf("Browse", "Artist X", "Artist A", "Artist B"), titles())
    tabs.showAtStart(tab("Artist A").id)

    later("artist_d")

    val order = titles()
    assertEquals("Artist A", order.first())
    assertEquals(order.indexOf("Artist B") + 1, order.indexOf("Artist D"))
  }

  private fun laterBAndCFromAThenBClosedWithKeptB1() {
    tabs.openSource("artist_a")
    show("Artist A")
    later("artist_b")
    later("artist_c")
    tabs.keepInto(tab("Artist B"), "b1")
    tabs.close(tab("Artist B").id)
    assertEquals(listOf("Browse", "Artist A", "b1", "Artist C"), titles())
  }

  private fun laterDFromAAtTheFront() {
    tabs.showAtStart(tab("Artist A").id)
    later("artist_d")
  }

  @Test
  fun aLaterOpenClosedWithItsKeptPostsLeftStaysItsOpenersAfterRecentlyClosedIsForgotten() {
    laterBAndCFromAThenBClosedWithKeptB1()
    tabs.forgetClosed()

    laterDFromAAtTheFront()

    assertEquals(listOf("Artist A", "b1", "Artist C", "Artist D", "Browse"), titles())
  }

  @Test
  fun aLaterOpenClosedWithItsKeptPostsLeftStaysItsOpenersAfterLaterClosesPushItOutOfRecentlyClosed() {
    laterBAndCFromAThenBClosedWithKeptB1()
    repeat(TabsController.REOPENABLE) { n ->
      val other = Route.Grid(listOf("other_$n"))
      tabs.open(other, background = true)
      tabs.close(tabs.tabs.value.single { it.top == other }.id)
    }
    assertTrue(tabs.closed.value.none { closed -> closed.title == "Artist B" })

    laterDFromAAtTheFront()

    assertEquals(listOf("Artist A", "b1", "Artist C", "Artist D", "Browse"), titles())
  }

  @Test
  fun theLaterOrderHoldsAcrossARelaunchWithTheSavedFormatUnchanged() {
    tabs.openSource("artist_a")
    show("Artist A")
    later("artist_b")
    later("artist_c")
    val file = InMemoryTextFile()
    FileTabStateStore(file).save(tabs.saved())
    val saved = file.read()

    tabs = TabsController(FileTabStateStore(file))
    FileTabStateStore(file).save(tabs.saved())
    assertEquals(saved, file.read())
    show("Artist A")
    later("artist_d")

    assertEquals(listOf("Browse", "Artist A", "Artist B", "Artist C", "Artist D"), titles())
  }

  @Test
  fun aNowSearchWhoseWayBackIsUsedUpStaysANowSearchAcrossARelaunch() {
    sourceAWithKeptA1A2ThenB()
    show("a2")
    tapTag("artist_t")
    tabs.showAtStart(tab("Artist A").id)
    show("a2")
    assertEquals(listOf("Artist A", "a1", "a2", "Browse", "Artist T", "Artist B"), titles())
    val file = InMemoryTextFile()
    FileTabStateStore(file).save(tabs.saved())

    tabs = TabsController(FileTabStateStore(file))
    show("Artist A")
    later("artist_d")

    assertEquals(listOf("Artist A", "a1", "a2", "Artist D", "Browse", "Artist T", "Artist B"), titles())
  }

  private fun closedCatPostsBeforeAWithA1ThenB() {
    val cat = tabs.openSource("artist_cat")
    tabs.keepInto(cat, "c1")
    tabs.keepInto(cat, "c2")
    val a = tabs.openSource("artist_a")
    tabs.openSource("artist_b")
    tabs.keepInto(a, "a1")
    tabs.close(cat.id)
    assertEquals(listOf("Browse", "c1", "c2", "Artist A", "a1", "Artist B"), titles())
    show("Artist A")
  }

  @Test
  fun aClosedSearchOpenedForLaterLandsAtTheLaterPlaceWithItsKeptPosts() {
    closedCatPostsBeforeAWithA1ThenB()

    later("artist_cat")

    assertEquals(listOf("Browse", "Artist A", "a1", "Artist Cat", "c1", "c2", "Artist B"), titles())
    assertTrue(
      tabs.tabs.value.filter { it.title in setOf("c1", "c2") }
        .all { it.block == tab("Artist Cat").id && it.closedSource == null },
    )
    show("a1")
    tabs.next()
    assertEquals("Artist Cat", tabs.activeTab.title)
  }

  @Test
  fun aClosedSearchOpenedForLaterFromItsOwnKeptPostTakesItBackInPlace() {
    closedCatPostsBeforeAWithA1ThenB()
    show("c1")

    later("artist_cat")

    assertEquals(listOf("Browse", "Artist Cat", "c1", "c2", "Artist A", "a1", "Artist B"), titles())
    assertEquals("c1", tabs.activeTab.title)
    assertEquals(tab("Artist Cat").id, tab("c1").block)
  }

  @Test
  fun theLineNamesTheItemTheLaterOpenLandsAt() = runTest(UnconfinedTestDispatcher()) {
    val messages = Messages()
    val shown = mutableListOf<Message>()
    backgroundScope.launch { messages.messages.collect { shown += it } }
    closedCatPostsBeforeAWithA1ThenB()
    val route = Route.Grid(listOf("artist_cat"))

    openTagForLater(
      TagDto(name = "Artist Cat", tagName = "artist_cat"),
      route,
      TabsNavigator(tabs, messages),
      tabs,
      messages,
    )

    val all = tabs.tabs.value
    val position = existingPosition(all, all.indexOf(tab("Artist Cat")))
    assertTrue(position > existingPosition(all, all.indexOf(tab("a1"))))
    assertEquals(listOf(openedForLaterText("Artist Cat", position, "Artist A")), shown.map { it.text })
  }
}
