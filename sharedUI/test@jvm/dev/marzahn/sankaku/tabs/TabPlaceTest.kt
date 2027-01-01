package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.BooksPlace
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TabPlaceTest {
  private val file = InMemoryTextFile(null)
  private val store = FileTabStateStore(file)
  private val tabs = TabsController(store)
  private val books = Route.Books()
  private val a = Route.Grid(listOf("artist_a"))
  private val deep = GridPlace("p9", cursor = "c5", page = 5, time = 1_761_739_200)

  private fun openA(): TabState {
    tabs.open(a, background = false)
    return tabs.activeTab
  }

  @Test
  fun thePlaceIsSavedAndRestoredWithItsTab() {
    openA().reportPlace(a, deep)
    store.save(tabs.saved())

    val after = TabsController(store)

    val restored = after.tabs.value.single { it.top == a }
    assertEquals(deep, restored.place)
    assertEquals(deep, restored.placeFor(a))
    assertTrue(file.read()!!.contains(""""place":{"post":"p9","cursor":"c5","page":5,"time":1761739200}"""))
  }

  @Test
  fun aPlaceOnTheFirstPageSavesOnlyItsPost() {
    openA().reportPlace(a, GridPlace("p2", time = null))
    store.save(tabs.saved())

    assertTrue(file.read()!!.contains(""""place":{"post":"p2"}"""))
    assertEquals(GridPlace("p2"), TabsController(store).tabs.value.single { it.top == a }.place)
  }

  @Test
  fun goingToTheTopClearsThePlace() {
    val tab = openA()
    tab.reportPlace(a, deep)
    tab.reportPlace(a, null)
    store.save(tabs.saved())

    assertFalse(file.read()!!.contains("place"))
    assertNull(TabsController(store).tabs.value.single { it.top == a }.place)
  }

  @Test
  fun thePlaceBelongsToTheGridItWasReportedFor() {
    val tab = openA()
    tab.reportPlace(a, deep)
    tab.backStack.add(Route.Grid(listOf("artist_b")))

    assertNull(tab.place)
    store.save(tabs.saved())
    assertFalse(file.read()!!.contains("place"))
  }

  @Test
  fun aClosedTabReopensWithItsPlace() {
    val tab = openA()
    tab.reportPlace(a, deep)

    tabs.close(tab.id)
    tabs.reopenClosed()

    assertEquals(deep, tabs.activeTab.place)
  }

  @Test
  fun aBooksPlaceStaysThroughStartsThatDontShowIt() {
    tabs.open(books, background = false)
    tabs.activeTab.reportBooksPlace(books, BooksPlace("book-b50", 3))
    openA()
    store.save(tabs.saved())
    val first = file.read()!!
    assertTrue(first.contains(""""booksPlace":{"item":"book-b50","page":3}"""), first)

    store.save(TabsController(store).saved())

    val restored = TabsController(store).tabs.value.single { it.top == books }
    assertEquals(BooksPlace("book-b50", 3), restored.booksPlaceFor(books))
    assertNull(restored.place, "a grid's place is a grid's")
  }

  @Test
  fun aBooksPlaceBelongsToTheListItWasReportedFor() {
    tabs.open(books, background = false)
    val tab = tabs.activeTab
    tab.reportBooksPlace(books, BooksPlace("book-b50", 3))
    val newest = Route.Books(listOf("order:date"))

    tab.replaceTop(newest)
    tab.reportBooksPlace(books, BooksPlace("book-b51", 3))
    assertNull(tab.booksPlaceFor(books))
    tab.replaceTop(books)

    assertNull(tab.booksPlaceFor(books), "the list starts at its top again")
  }

  @Test
  fun clearingTheStoreForgetsEveryPlace() {
    openA().reportPlace(a, deep)
    store.save(tabs.saved())

    store.clear()

    assertTrue(TabsController(store).tabs.value.none { it.place != null })
  }
}
