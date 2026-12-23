package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import io.kotest.property.Arb
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.set
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LaterOpensTest {
  private enum class Item { Source, Kept, SearchInABlock }

  private object NoHost : TabHost {
    override val tagNames: TagNameLookup = NoTagNames

    override val observer: TabObserver = TabObserver.None

    override fun knownTitle(postId: String): String? = null

    override fun onMaterialized(tab: TabState) = Unit
  }

  private class CountedReads(private val items: List<TabState>) : AbstractList<TabState>() {
    var reads = 0
      private set

    override val size: Int get() = items.size

    override fun get(index: Int): TabState {
      reads++
      return items[index]
    }
  }

  private fun id(index: Int) = TabId("t$index")

  private fun search(index: Int, foundOn: Int? = null, block: Int? = null) = TabState(
    id = id(index),
    initial = TabData(
      routes = listOf(Route.Grid(listOf(id(index).value))),
      foundOn = foundOn?.let { FoundOn(listOf(id(it).value)) },
      block = block?.let(::id),
    ),
    host = NoHost,
    startLive = false,
  )

  private fun allFoundOnTheFirst(finds: Int) = List(finds + 1) { search(it, foundOn = if (it == 0) null else 0) }

  private fun eachFoundOnTheOneBefore(finds: Int) =
    List(finds + 1) { search(it, foundOn = if (it == 0) null else it - 1) }

  private fun openerIn(queue: List<TabState>): (FoundOn) -> TabState? {
    val byId = queue.associateBy { it.id.value }
    return { byId[it.search.single()] }
  }

  private class WalkedOpens(private val queue: List<TabState>) {
    private val openers = mutableMapOf<TabId, TabId>()

    fun openersOf(id: TabId): Set<TabId> = generateSequence(openers[id]) { openers[it] }.toSet()

    fun opened(id: TabId, from: TabId) {
      openers[id] = from
    }

    fun runEnd(start: Int): Int {
      val opener = queue[start].head
      var end = blockEnd(queue, start)
      while (end < queue.lastIndex && opener in openersOf(queue[end + 1].head)) end = blockEnd(queue, end + 1)
      return end
    }

    fun wayOut(end: Int, wayBackOf: (TabId) -> TabState?): Pair<TabState, TabState>? {
      val head = queue[end].head
      val (start, wayBack) = (listOf(head) + openersOf(head)).firstNotNullOfOrNull { opener ->
        startOfRunReaching(end, opener)?.let { start -> wayBackOf(opener)?.let { start to it } }
      } ?: return null
      return (queue[start] to wayBack).takeIf { runEnd(start) == end }
    }

    private fun startOfRunReaching(end: Int, opener: TabId): Int? {
      val found = queue.indexOfFirst { it.id == opener }.takeIf { it in 0..end }
      val start = found ?: end.takeIf { opener == queue[end].head }
      return start?.takeIf { runEnd(it) >= end }
    }

    fun rebuild(openerOf: (FoundOn) -> TabState?) = queue.forEachIndexed { index, tab ->
      val opener = tab.takeIf { it.head == it.id }?.foundOn?.let(openerOf) ?: return@forEachIndexed
      val start = queue.indexOf(opener)
      if (start in 0 until index && runEnd(start) + 1 == index) opened(tab.id, opener.id)
    }
  }

  private fun LaterOpens.openersOf(id: TabId, queue: List<TabState>): Set<TabId> {
    fun alone(source: TabId) = TabState(source, listOf(Route.Grid(listOf(source.value))))
    return queue.map { it.id }.filterTo(mutableSetOf()) { it != id && runEnd(listOf(alone(it), alone(id)), 0) == 1 }
  }

  private fun describe(queue: List<TabState>) =
    queue.joinToString { "${it.id.value} in ${it.head.value} on ${it.foundOn?.search}" }

  private fun RandomSource.chance(percent: Int) = random.nextInt(100) < percent

  private fun queues(): Arb<List<TabState>> = arbitrary { source ->
    val items = List(source.random.nextInt(1, 14)) {
      if (source.chance(60)) Item.Source else if (source.chance(80)) Item.Kept else Item.SearchInABlock
    }
    val gone = items.size
    val heads = items.indices.filter { items[it] == Item.Source } + gone
    val searches = items.indices.filter { items[it] != Item.Kept } + gone
    fun List<Int>.oftenJustBefore(index: Int): Int {
      val justBefore = filter { it < index }.takeLast(3)
      return (if (justBefore.isNotEmpty() && source.chance(75)) justBefore else this).random(source.random)
    }
    items.mapIndexed { index, item ->
      when (item) {
        Item.Source -> search(index, foundOn = if (source.chance(85)) searches.oftenJustBefore(index) else null)
        Item.Kept -> TabState(id(index), listOf(keptPost("$index")), block = id(heads.oftenJustBefore(index)))
        Item.SearchInABlock ->
          search(index, foundOn = searches.oftenJustBefore(index), block = heads.oftenJustBefore(index))
      }
    }
  }

  @Test
  fun restoringAQueueFindsTheOpenersThatWalkingBackFinds() = runTest {
    checkAll(5_000, queues()) { queue ->
      val walked = WalkedOpens(queue).apply { rebuild(openerIn(queue)) }
      val restored = LaterOpens().apply { rebuild(queue, openerIn(queue)) }
      assertEquals(
        queue.map { walked.openersOf(it.id) },
        queue.map { restored.openersOf(it.id, queue) },
        describe(queue),
      )
    }
  }

  private fun openedWhereverPlaced(queue: List<TabState>): Pair<WalkedOpens, LaterOpens> {
    val walked = WalkedOpens(queue)
    val opens = LaterOpens()
    queue.forEachIndexed { index, tab ->
      val opener = tab.foundOn?.let(openerIn(queue.take(index))) ?: return@forEachIndexed
      walked.opened(tab.id, opener.id)
      opens.opened(tab.id, opener.id)
    }
    return walked to opens
  }

  @Test
  fun aRunOfFindsEndsWhereWalkingEachFindBackEndsItWhereverTheFindsWerePlaced() = runTest {
    checkAll(5_000, queues()) { queue ->
      val (walked, opens) = openedWhereverPlaced(queue)
      assertEquals(queue.indices.map(walked::runEnd), queue.indices.map { opens.runEnd(queue, it) }, describe(queue))
    }
  }

  @Test
  fun theWayOutIsTheOneThatWalkingEachOpenersRunFinds() = runTest {
    checkAll(5_000, queues(), Arb.set(Arb.int(0..13), 0..10)) { queue, withAWayBack ->
      val (walked, opens) = openedWhereverPlaced(queue)
      val wayBackOf = { head: TabId -> queue.first().takeIf { head in withAWayBack.map(::id) } }
      assertEquals(
        queue.indices.map { walked.wayOut(it, wayBackOf) },
        queue.indices.map { end -> opens.wayOut(queue, end, wayBackOf)?.let { it.opener to it.to } },
        "${describe(queue)}, ways back for $withAWayBack",
      )
    }
  }

  @Test
  fun leavingAChainOfFindsReadsEachItemAFixedNumberOfTimes() {
    val finds = eachFoundOnTheOneBefore(1_000)
    val opens = LaterOpens().apply { rebuild(finds, openerIn(finds)) }
    val queue = CountedReads(finds)

    val wayOut = opens.wayOut(queue, finds.lastIndex) { head -> finds[1].takeIf { head == finds[0].id } }

    assertSame(finds[0], wayOut?.opener)
    assertTrue(queue.reads <= 8 * finds.size, "${queue.reads} reads of ${finds.size} items")
  }

  private fun assertLeavingAnInterruptedChainReadsEachItemAtMostEightTimes(interruptionFoundOn: Int?) {
    val chain = eachFoundOnTheOneBefore(1_000)
    val interruption = search(chain.size, foundOn = interruptionFoundOn)
    val last = search(chain.size + 1, foundOn = chain.lastIndex)
    val finds = chain + interruption + last
    val (_, opens) = openedWhereverPlaced(finds)
    val queue = CountedReads(finds)

    val wayOut = opens.wayOut(queue, finds.lastIndex) { head -> finds[0].takeIf { head != last.id } }

    assertSame(interruptionFoundOn?.let(finds::get), wayOut?.opener)
    assertTrue(queue.reads <= 8 * finds.size, "${queue.reads} reads of ${finds.size} items")
  }

  @Test
  fun leavingAChainInterruptedByAnUnrelatedSearchReadsEachItemAFixedNumberOfTimes() =
    assertLeavingAnInterruptedChainReadsEachItemAtMostEightTimes(interruptionFoundOn = null)

  @Test
  fun leavingAChainInterruptedByAFindOnItsFirstSearchReadsEachItemAFixedNumberOfTimes() =
    assertLeavingAnInterruptedChainReadsEachItemAtMostEightTimes(interruptionFoundOn = 0)

  @Test
  fun aSearchKeptForLaterFromItsOwnFindIsLeftByTheWayBackOfTheFind() {
    val tabs = TabsController()
    val findOnA = Route.Grid(listOf("artist_b"))
    fun titles() = tabs.tabs.value.map { it.title }
    fun show(title: String) = tabs.activate(tabs.tabs.value.single { it.title == title }.id)
    tabs.openSource("artist_a")
    tabs.openSource("artist_c")
    show("Artist A")
    val a = tabs.activeTab.id
    tabs.open(findOnA, background = true)
    show("Artist C")
    tabs.open(findOnA, background = false)
    assertEquals("Artist B", tabs.activeTab.title)

    tabs.keepForLater(assertNotNull(tabs.close(a)))

    assertEquals(listOf("Browse", "Artist B", "Artist A", "Artist C"), titles())
    show("Artist A")
    tabs.next()
    assertEquals("Artist C", tabs.activeTab.title)
  }

  private fun assertRestoringReadsEachItemAtMostFourTimes(finds: List<TabState>) {
    val queue = CountedReads(finds)
    LaterOpens().rebuild(queue, openerIn(finds))
    assertTrue(queue.reads <= 4 * finds.size, "${queue.reads} reads of ${finds.size} items")
  }

  @Test
  fun restoringManyFindsOnOneSearchReadsEachItemAFixedNumberOfTimes() =
    assertRestoringReadsEachItemAtMostFourTimes(allFoundOnTheFirst(3_000))

  @Test
  fun restoringAChainOfFindsReadsEachItemAFixedNumberOfTimes() =
    assertRestoringReadsEachItemAtMostFourTimes(eachFoundOnTheOneBefore(1_000))
}
