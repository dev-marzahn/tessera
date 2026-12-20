package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.alreadySpoken
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class UsedSourceTest {
  private val tabs = TabsController()
  private val messages = Messages()
  private val navigator = TabsNavigator(tabs, messages)
  private val undo = ClosedTabUndo(tabs, messages = messages)
  private val deck = SortDeck(tabs, undo)
  private val finds = BlockFinds(tabs, deck)
  private val browse = Route.Grid(emptyList())
  private val cat = Route.Grid(listOf("cat"))
  private val catPopular = Route.Grid(listOf("order:popularity", "cat"))
  private val catHidingMine = Route.Grid(listOf("-fav:me", "cat"))
  private val scenery = Route.Grid(listOf("scenery"))

  private fun post(id: String) = Route.Post(id, "m$id", cat.tags, label = id)

  private fun keep(id: String) = tabs.openInBlock(listOf(Route.Grid(cat.tags, at = id), post(id)))

  private fun tops() = tabs.tabs.value.map { it.top }

  private fun item(route: Route) = tabs.tabs.value.single { it.top == route }

  @Test
  fun aClosedSourceReopenedForLaterAndMovedOnToStaysWhenASearchIsSubmittedOnIt() {
    tabs.open(cat, background = false)
    keep("p1")
    keep("p2")
    tabs.close(item(cat).id)
    tabs.activate(item(browse).id)
    navigator.openInNewTab(cat)
    assertTrue(tabs.next())
    assertSame(item(cat), tabs.activeTab)

    navigator.goToTyped(scenery)

    assertSame(item(scenery), tabs.activeTab)
    assertEquals(listOf(browse, scenery, cat, post("p1"), post("p2")), tops())
    assertEquals(listOf<Route>(cat), item(cat).backStack.toList())
    assertEquals(2, tabs.keptPostsOf(item(cat)))
  }

  @Test
  fun aPlaceIsForgottenWhenTheOrderChangesAndComesBack() {
    tabs.open(cat, background = false)
    val source = tabs.activeTab
    source.reportPlace(cat, GridPlace("p30", time = null))

    navigator.goToTyped(catPopular)
    navigator.goToTyped(cat)

    assertEquals(listOf<Route>(cat), source.backStack.toList())
    assertNull(source.place)
    assertNull(source.placeFor(cat))
    assertTrue(source.topIsTouchedGrid)
  }

  @Test
  fun searchingOnlyTheSourcesOwnTagLeavesItAndSaysSo() = runTest {
    val topCat = Route.Grid(listOf("order:quality", "cat"))
    tabs.open(topCat, background = false)
    val source = tabs.activeTab
    val count = tabs.tabs.value.size
    val said = async(start = CoroutineStart.UNDISPATCHED) { messages.messages.first() }

    navigator.goTo(catPopular)

    assertEquals("Already searching Cat", said.await().text)
    assertSame(source, tabs.activeTab)
    assertEquals(count, tabs.tabs.value.size)
    assertEquals(listOf<Route>(topCat), source.backStack.toList())
  }

  @Test
  fun aTagTappedElsewhereFindsTheSourceHidingMyFavourites() = runTest {
    tabs.open(cat, background = false)
    val source = tabs.activeTab
    navigator.goToTyped(catHidingMine)
    tabs.open(scenery, background = false)
    val count = tabs.tabs.value.size
    val said = async(start = CoroutineStart.UNDISPATCHED) { messages.messages.first() }

    navigator.goTo(catPopular)

    assertSame(source, tabs.activeTab)
    assertEquals(count, tabs.tabs.value.size)
    assertEquals(listOf<Route>(catHidingMine), source.backStack.toList())
    assertEquals(
      "${alreadySpoken(tabs.tabs.value.indexOf(source) + 1)} · newest · hiding my favourites",
      said.await().text,
    )
  }

  @Test
  fun hidingMyFavouritesTypedElsewhereJumpsToTheSourceAndSaysItShowsThem() = runTest {
    tabs.open(cat, background = false)
    val source = tabs.activeTab
    tabs.open(scenery, background = false)
    val said = async(start = CoroutineStart.UNDISPATCHED) { messages.messages.first() }

    navigator.goToTyped(catHidingMine)

    assertSame(source, tabs.activeTab)
    assertEquals(listOf<Route>(cat), source.backStack.toList())
    assertEquals("${alreadySpoken(tabs.tabs.value.indexOf(source) + 1)} · showing my favourites", said.await().text)
  }

  @Test
  fun aScrolledSourceStaysTouchedInAnotherOrder() {
    tabs.open(cat, background = false)
    tabs.activeTab.markTouched(cat)
    tabs.open(Route.Grid(listOf("dog")), background = true)

    navigator.goToTyped(catPopular)

    val source = tabs.activeTab
    assertEquals(listOf<Route>(catPopular), source.backStack.toList())
    assertTrue(source.topIsTouchedGrid)
    assertFalse(source in newSources(tabs.tabs.value))
    assertFalse(source in finds.newFinds(listOf("dog")))
    navigator.goToTyped(scenery)
    assertEquals(listOf(browse, scenery, catPopular, Route.Grid(listOf("dog"))), tops())
  }

  @Test
  fun aSourceWithAPlaceStaysTouchedInAnotherRatingAndStartsAtTheTop() {
    tabs.open(cat, background = false)
    tabs.activeTab.reportPlace(cat, GridPlace("p30", time = null))

    navigator.goToTyped(Route.Grid(listOf("rating:s", "cat")))

    assertTrue(tabs.activeTab.topIsTouchedGrid)
    assertNull(tabs.activeTab.place)
  }

  @Test
  fun aPostTappedOnAClosedBlocksKeptPostJoinsThatBlock() {
    tabs.open(cat, background = false)
    keep("p1")
    tabs.close(item(cat).id)
    tabs.activate(item(post("p1")).id)

    navigator.goTo(post("r"))

    val r = item(post("r"))
    assertEquals(cat.tags, r.closedSource)
    assertEquals(item(post("p1")).head, r.head)
    val rows = queueRows(tabs.tabs.value, tabs.closed.value, inline = null, query = null, gOnly = false) { null }
    assertEquals(
      listOf("from Cat (closed)" to 2),
      rows.filterIsInstance<QueueRow.ClosedBlock>().map { it.title to it.count },
    )
  }

  @Test
  fun settingsChangedAfterAJumpLeaveOneBackStepToWhereTheJumpCameFrom() {
    val a = Route.Grid(listOf("artist_a"))
    tabs.open(a, background = false)
    tabs.open(cat, background = true)
    val from = tabs.activeTab

    navigator.goTo(cat)
    navigator.goToTyped(catPopular)
    navigator.goToTyped(cat)
    navigator.goToTyped(catHidingMine)
    val source = tabs.activeTab
    assertEquals(listOf<Route>(catHidingMine), source.backStack.toList())

    navigator.goBack()

    assertSame(from, tabs.activeTab)
  }

  @Test
  fun aJumpToASourceInAnotherOrderNamesItsOrder() = runTest {
    tabs.open(cat, background = true)
    val said = async(start = CoroutineStart.UNDISPATCHED) { messages.messages.first() }

    navigator.goTo(catPopular)

    assertEquals("${alreadySpoken(2)} · newest", said.await().text)
    assertEquals(listOf<Route>(cat), tabs.activeTab.backStack.toList())
  }

  @Test
  fun aJumpToASourceInTheAskedOrderSaysOnlyWhereItIs() = runTest {
    tabs.open(catPopular, background = true)
    val said = async(start = CoroutineStart.UNDISPATCHED) { messages.messages.first() }

    navigator.goTo(catPopular)

    assertEquals(alreadySpoken(2), said.await().text)
  }

  @Test
  fun tappingTheSourcesOwnTagWhileHidingMyFavouritesLeavesItAsItIs() {
    tabs.open(catHidingMine, background = false)
    val source = tabs.activeTab

    navigator.goTo(catPopular)

    assertSame(source, tabs.activeTab)
    assertEquals(listOf<Route>(catHidingMine), source.backStack.toList())
  }
}
