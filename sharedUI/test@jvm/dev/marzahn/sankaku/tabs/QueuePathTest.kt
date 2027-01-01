package dev.marzahn.sankaku.tabs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueuePathTest {
  private fun inA(vararg kept: String) = WorkedExample.run().apply {
    opens("A")
    keeps(*kept)
  }

  @Test
  fun afterASwipeBackWhatIsFoundThereComesBeforeThePathGoesOn() {
    val user = WorkedExample.toU4()
    user.swipesBackThrough("U3", "a2")
    user.keeps("r1", "r2")
    assertEquals(listOf("r1 on a2", "r2 on a2"), user.toComeFrom())
    user.swipesOnThrough("r1", "r2", "a2", "U3", "U4", "U5")
  }

  @Test
  fun afterASwipeBackASearchForLaterComesWhereItsSourceEnds() {
    val user = WorkedExample.toU4()
    user.swipesBackThrough("U3", "a2", "b1", "B", "a2", "a1")
    user.opensForLater("C")
    user.swipesOnThrough("a2", "B", "b1", "a2", "C", "U3", "U4")

    val pastItsSource = WorkedExample.run()
    pastItsSource.swipesOnThrough("U4", "U5", "U6", "U7")
    pastItsSource.swipesBackThrough("U6", "U5", "U4")
    pastItsSource.opensForLater("C")
    pastItsSource.swipesOnThrough("U5", "C", "U6", "U7", "U8")
  }

  @Test
  fun afterASwipeBackASearchForLaterWaitsForItsSourceBeyondThePath() {
    val user = WorkedExample.run()
    user.swipesOnThrough("U4")
    user.swipesBackThrough("U3")
    user.opensForLater("C")
    user.swipesOnThrough("U4", "U5", "C", "U6")
  }

  @Test
  fun aFindOfTheItemShownComesBeforeItsSiblings() {
    val user = inA("a1", "a2")
    user.swipesOnThrough("a1")
    user.keeps("r1")
    user.swipesOnThrough("r1", "a1", "a2")
  }

  @Test
  fun theNextPostKeptInTheSameSearchComesBeforeTheReturn() {
    val user = inA("a1", "a2")
    user.swipesOnThrough("a1", "a2", "U3")
  }

  @Test
  fun searchesForLaterComeInTheOrderTheyWereOpenedBeforeTheReturn() {
    val user = WorkedExample.run()
    user.opens("A")
    user.opensForLater("C")
    user.opensForLater("D")
    user.swipesOnThrough("C", "D", "U3")
  }

  @Test
  fun theOtherFindsOfAnItemComeBeforeItShowsAgain() {
    val user = WorkedExample.run()
    user.keeps("r1")
    user.opens("A")
    user.keeps("a1")
    user.opensForLater("C")
    user.goesBack()
    user.opensForLater("D")
    user.opens("B")
    user.swipesOnThrough("r1", "a1", "C", "U3", "U4", "U5", "D", "U6")
  }

  @Test
  fun aSearchForLaterComesOnceItsSourceHasNoMoreItemsAhead() {
    val user = WorkedExample.run(at = "U5")
    user.opensForLater("C")
    user.opensForLater("D")
    user.swipesOnThrough("C", "D", "U6")
  }

  @Test
  fun theBasePassesOverWhatWasGoneThroughAsAFind() {
    val user = WorkedExample.run()
    user.opens("U4")
    user.swipesOnThrough("U3", "U5")

    user.chooses("U3")
    user.swipesOnThrough("U4", "U5")
  }

  @Test
  fun findsLeftBehindComeInTheOrderOfTheirItemsWithTheirOwnFinds() {
    val user = WorkedExample.run(at = "U7")
    user.keeps("r2")
    user.chooses("U3")
    user.opens("A")
    user.keeps("a1", "a2")
    user.swipesOnThrough("a1")
    user.opens("B")
    user.keeps("b1")
    user.goesBack()
    user.opensForLater("C")
    user.chooses("U47")
    assertEquals(listOf("b1 on a1", "a2 on U3", "C on U3", "r2 on U7"), user.toComeFrom())
    user.swipesOnThrough("U48", "b1", "a1", "a2", "C", "r2")
    assertNull(user.swipesOn())
  }

  @Test
  fun aSearchGoneBackIntoHasTheFindsKeptThereBefore() {
    val user = inA("a1")
    user.swipesOnThrough("a1")
    user.swipesBackThrough("A")
    user.keeps("a2", "a3")
    user.swipesOnThrough("a2")
    assertEquals(listOf("a3 on U3"), user.toComeFrom())
    user.opens("A")
    assertEquals(listOf("a3 on A"), user.toComeFrom())
  }

  @Test
  fun aSearchForLaterIsLeftBehindOnceItsSourceIsNoLongerAhead() {
    val user = WorkedExample.run()
    user.opensForLater("C")
    user.swipesOnThrough("U4")
    user.chooses("U47")
    user.swipesOnThrough("U48", "C")
    assertNull(user.swipesOn())
  }

  @Test
  fun aFindLeftBehindComesFromItsItemWhenThatIsChosenAgain() {
    val user = inA("a1")
    user.goesBack()
    user.chooses("U10")
    user.chooses("U3")
    user.swipesOnThrough("a1", "U3", "U4")
  }

  @Test
  fun aRunLeavesOlderFindsToTheQueueUnlessTheyAreOnItsPosts() {
    val run = WorkedExample.run().path.base
    val user = PathWalker(WorkedExample.items, PathBase.Queue, "U3")
    user.keeps("r1")
    user.opensForLater("C")
    user.chooses("A")
    user.keeps("a1")
    user.chooses("U3", run)
    user.swipesOnThrough("r1", "U3", "U4", "U5", "U6")
    user.chooses("U48")
    assertNull(user.swipesOn())
    user.chooses("r2", PathBase.Queue)
    user.swipesOnThrough("C", "a1")
    assertNull(user.swipesOn())
  }

  @Test
  fun aSourceGoneIntoFromSortEndsAfterItsPostsAndFinds() {
    val user = PathWalker(WorkedExample.items, PathBase.Source(TabId("A")), "A")
    user.keeps("a3")
    user.swipesOnThrough("a3", "a1")
    user.opensForLater("C")
    user.swipesOnThrough("a2", "C")
    assertNull(user.swipesOn())
  }

  @Test
  fun goingToTheItemAheadOnTheWayBackIsTheReturn() {
    val user = inA("a1", "a2")
    user.swipesOnThrough("a1")
    user.opens("B")
    user.keeps("b1")
    user.opens("U3")
    assertEquals(listOf("b1 on U3", "a2 on U3"), user.toComeFrom())
    user.swipesOnThrough("b1", "a2", "U3", "U4")
  }

  @Test
  fun backGoesTheWayTheUserCameAndLeavesThePathAsBeforeTheStep() {
    val user = WorkedExample.queue()
    user.opens("A")
    user.keeps("a1")
    user.swipesOnThrough("a1", "U3", "U4")
    user.swipesBackThrough("U3")
    assertEquals("U4", user.goesBack())
    assertEquals("U3", user.goesBack())
    assertEquals("a1", user.goesBack())
    assertEquals("A", user.goesBack())
    assertEquals(listOf("a1 on A"), user.toComeFrom())
    assertEquals("U3", user.goesBack())
    assertEquals(PathBack.HasNowhereToGo, user.back())
    user.swipesOnThrough("a1", "U3", "U4")
  }

  @Test
  fun backOnARunsOwnPostEndsTheRun() {
    val user = inA("a1")
    assertEquals("U3", user.goesBack())
    user.swipesOnThrough("a1", "U3", "U4")
    assertEquals(PathBack.EndsRun, user.back())
  }

  @Test
  fun backOnAFindOfARunWithNothingBeforeItLeavesTheRunGoing() {
    val user = inA("a1")
    user.hides("U3")
    assertEquals(PathBack.HasNowhereToGo, user.back())
  }

  @Test
  fun aPostBackReturnsToThatWasKeptAgainComesOnlyOnce() {
    val user = WorkedExample.queue()
    user.keeps("r1")
    user.swipesOnThrough("r1", "U3")
    user.keeps("r1")
    assertEquals("r1", user.goesBack())
    user.loses("r1")
    assertEquals("U3", user.shown)
    user.undoesClosing("r1")
    assertEquals("r1", user.shown)
    user.swipesOnThrough("U3", "U4", "U5")
  }

  @Test
  fun backGoesToAnItemThatIsAheadAfterASwipeBack() {
    val closing = WorkedExample.run()
    closing.opens("B")
    closing.opens("r2")
    closing.swipesBackThrough("B")
    closing.opens("C")
    closing.loses("B")
    assertEquals("r2", closing.goesBack())
    closing.swipesOnThrough("U3", "U4")

    val hiding = WorkedExample.run()
    hiding.opens("r2")
    hiding.opens("U2")
    hiding.swipesBackThrough("r2")
    hiding.opens("B")
    hiding.hides("r2")
    assertEquals("U2", hiding.goesBack())
    hiding.swipesOnThrough("U3", "U4")
  }

  @Test
  fun aPostIsDecidedOnceTheUserSwipesOnPastItOrClosesIt() {
    val user = WorkedExample.queue()
    user.opens("A")
    user.keeps("a1", "a2")
    fun decided() = user.decided() - "A" - "B"
    user.swipesOnThrough("a1", "a2")
    assertEquals(setOf("a1"), decided())
    user.opens("B")
    user.keeps("b1")
    user.goesBack()
    user.swipesOnThrough("b1")
    assertEquals(setOf("a1"), decided())
    user.swipesOnThrough("a2", "U3")
    assertEquals(setOf("a1", "b1", "a2"), decided())
    user.keeps("r1")
    user.swipesOnThrough("r1", "U3")
    assertTrue("U3" !in decided())
    user.swipesOnThrough("U4")
    assertTrue("U3" in decided())
    user.goesBack()
    assertTrue("U3" !in decided())
    user.loses("U3")
    assertEquals("U4", user.shown)
    assertTrue("U3" in decided())
    user.undoesClosing("U3")
    assertTrue("U3" !in decided())
  }

  @Test
  fun undoLeavesAPostDecidedThatWasDecidedBeforeItsClose() {
    val closedBehind = WorkedExample.run()
    closedBehind.swipesOnThrough("U4")
    closedBehind.loses("U3")
    closedBehind.undoesClosing("U3", newId = "U3 again")
    assertEquals(setOf("U3 again"), closedBehind.decided())

    val closedWhileShown = WorkedExample.run()
    closedWhileShown.swipesOnThrough("U4")
    closedWhileShown.swipesBackThrough("U3")
    closedWhileShown.loses("U3")
    closedWhileShown.undoesClosing("U3")
    assertEquals(setOf("U3"), closedWhileShown.decided())
  }

  @Test
  fun whatARunDecidedStaysDecidedOnceItEnds() {
    val run = WorkedExample.run(at = "U47")
    run.swipesOnThrough("U48")
    run.path = run.path.movedOnToTheEnd()
    run.chooses("S", PathBase.Queue)
    assertEquals(setOf("U47", "U48"), run.decided())
  }

  @Test
  fun anItemBetweenTwoShowingsOfAnotherLeavesNoSwipeToTheSameItem() {
    val user = WorkedExample.run()
    user.keeps("r1")
    user.swipesOnThrough("r1", "U3")
    user.loses("r1")
    user.swipesBackThrough("U2")
    user.swipesOnThrough("U3", "U4")
  }

  @Test
  fun backFromAChosenPlaceReturnsToThePath() {
    val user = WorkedExample.queue()
    user.opens("A")
    user.keeps("a1")
    user.chooses("U10")
    assertEquals("A", user.goesBack())
    user.swipesOnThrough("a1", "U3", "U4")
  }

  @Test
  fun swipingBackStopsAtTheChosenPlaceAndGoesOnInTheBase() {
    val user = inA("a1")
    user.chooses("U10")
    user.swipesOnThrough("U11")
    user.swipesBackThrough("U10", "U9", "U8")
    user.swipesOnThrough("U9", "U10", "U11", "U12")

    val first = WorkedExample.run(at = "U1")
    assertNull(first.swipesBack())
  }

  @Test
  fun closingAFindLandsOnWhatFollowsItAndUndoPutsItBack() {
    val user = inA("a1", "a2")
    user.swipesOnThrough("a1")
    user.keeps("r1")
    user.loses("a1")
    assertEquals("r1", user.shown)
    user.undoesClosing("a1")
    assertEquals("a1", user.shown)
    user.swipesOnThrough("r1", "a1", "a2", "U3")
  }

  @Test
  fun closingASearchLeavesItsPostsToComeAndUndoPutsItBack() {
    val user = inA("a1", "a2")
    user.loses("A")
    assertEquals("a1", user.shown)
    user.undoesClosing("A", newId = "A again")
    assertEquals("A again", user.shown)
    user.swipesOnThrough("a1", "a2", "U3", "U4")
    user.swipesBackThrough("U3", "a2", "a1", "A again", "U3")
  }

  @Test
  fun closingTheBasesItemKeepsItsFindsInItsPlaceAndUndoPutsItBack() {
    for (base in listOf(PathBase.Queue, WorkedExample.run().path.base)) {
      val user = PathWalker(WorkedExample.items, base, "U3")
      user.keeps("r1")
      user.loses("U3")
      assertEquals("r1", user.shown)
      user.swipesOnThrough("U4")
      user.undoesClosing("U3", newId = "U3 again")
      assertEquals("U3 again", user.shown)
      user.swipesOnThrough("r1")
    }
  }

  @Test
  fun undoReturnsToThePathBeforeAPlaceChosenSinceTheClose() {
    for (user in listOf(WorkedExample.run(), WorkedExample.queue())) {
      user.loses("U3")
      user.chooses("U10")
      user.undoesClosing("U3")
      assertEquals("U3", user.shown)
      user.swipesBackThrough("U2")
      user.swipesOnThrough("U3", "U4", "U5")
    }
  }

  @Test
  fun undoOfACloseAfterASwipeBackKeepsWhatIsAhead() {
    val keptThere = WorkedExample.run()
    keptThere.swipesOnThrough("U4")
    keptThere.swipesBackThrough("U3")
    keptThere.keeps("r1")
    keptThere.loses("U3")
    keptThere.undoesClosing("U3")
    assertEquals(listOf("r1 on U3"), keptThere.toComeFrom())

    val goneInto = WorkedExample.run()
    goneInto.opens("B")
    goneInto.opens("D")
    goneInto.swipesBackThrough("B", "U3")
    goneInto.loses("U3")
    assertEquals("B", goneInto.shown)
    goneInto.undoesClosing("U3")
    goneInto.swipesOnThrough("B", "D", "B", "U3", "U4")
  }

  @Test
  fun undoTakesTheItemTheCloseLandedOnOffThePath() {
    val user = WorkedExample.queue()
    user.keeps("U7")
    user.opens("r1")
    user.swipesOnThrough("U7")
    user.opens("A")
    user.keeps("r1")
    assertEquals("U7", user.goesBack())
    user.swipesBackThrough("r1")
    user.hides("U7")
    user.loses("r1")
    assertEquals("U3", user.shown)
    user.undoesClosing("r1")
    user.swipesOnThrough("U3", "U4", "U5")
  }

  @Test
  fun aFindThatWasFoundAgainOnItsOwnFindLeavesThePathWithAnEnd() {
    for (user in listOf(WorkedExample.run(), WorkedExample.queue())) {
      user.opens("D")
      user.opens("C")
      user.goesBack()
      user.swipesBack()
      user.swipesOn()
      user.keeps("a1")
      user.swipesOn()
      user.opens("A")
      user.opensForLater("D")
      user.goesBack()
      user.goesBack()
      user.opens("A")
      val listed = user.toCome()
      assertEquals(listed, user.swipesOnToTheEnd().filter { it in listed }.distinct())
    }
  }

  @Test
  fun aFindOfTwoHiddenItemsLeavesThePathWithAnEnd() {
    for (user in listOf(WorkedExample.run(), WorkedExample.queue())) {
      user.opens("A")
      user.keeps("a1")
      user.swipesOn()
      user.keeps("r1")
      user.opensForLater("C")
      user.goesBack()
      user.hides("a1", "r1")
      user.swipesOn()
      user.hides()
      user.opens("A")
      user.swipesOn()
      val listed = user.toCome()
      assertEquals(listed, user.swipesOnToTheEnd().filter { it in listed }.distinct())
    }
  }

  @Test
  fun aLongStretchOfClosedPostsKeepsItsPlace() {
    val posts = List(5_000) { "p$it" }
    val queue = PathQueue(block("S") + block("Next"))
    val gone = posts.mapIndexed { index, post ->
      GoneItem(PathItem(TabId(post), TabId("S"), hidden = true), TabId(posts.getOrElse(index - 1) { "S" }))
    }
    val path = QueuePath(PathBase.Queue, TabId("p4000")).copy(gone = gone)
    assertEquals(TabId("Next"), path.forward(queue)?.shown)
    assertEquals(TabId("S"), path.swipeBack(queue)?.shown)
  }

  @Test
  fun clearViewedKeepsAFindInThePlaceOfItsItem() {
    val user = PathWalker(WorkedExample.items, PathBase.Queue, "U4")
    user.keeps("r1")
    user.chooses("U1")
    user.loses("U1", "U2", "U4")
    assertEquals("U3", user.shown)
    user.swipesOnThrough("r1", "U5", "A")
  }

  @Test
  fun aHiddenItemIsPassedOverBothWaysAndComesOnceShownAgain() {
    val user = inA("a1", "a2")
    user.swipesOnThrough("a1")
    user.keeps("r1")
    user.hides("r1", "a2", "U4")
    assertEquals(emptyList(), user.toCome())
    user.swipesOnThrough("U3", "U5")
    user.hides("U3", "a1")
    user.swipesBackThrough("A", "U2")
    user.hides()
    assertEquals(setOf("r1", "a2"), user.toCome().toSet())
    assertEquals(setOf("r1", "a2"), user.swipesOnToTheEnd().filter { it == "r1" || it == "a2" }.toSet())
  }

  @Test
  fun theFindsOfAHiddenItemStandInItsPlace() {
    val user = WorkedExample.run(at = "U4")
    user.keeps("r1")
    user.chooses("U2")
    user.hides("U4")
    user.swipesOnThrough("U3", "r1", "U5")
  }

  @Test
  fun aSavedPathGoesOnAsBeforeAndPassesOverWhatIsGone() {
    val user = WorkedExample.toU4()
    user.keeps("r1", "r2")
    user.opensForLater("C")
    val before = user.path
    user.relaunches()
    assertEquals(before, user.path)
    user.loses("r1", "a2", "U5")
    user.relaunches()
    user.swipesOnThrough("r2", "U4", "C", "U6")
    user.swipesBackThrough("C", "U4", "r2", "U4", "U3", "b1")
  }

  @Test
  fun aFindKeepsThePlaceOfItsClosedItemAfterARelaunch() {
    val user = WorkedExample.queue(at = "U10")
    user.keeps("r1")
    user.chooses("U3")
    user.chooses("U8")
    user.loses("U10")
    user.relaunches()
    user.swipesOnThrough("U9", "r1", "U11")
  }

  @Test
  fun aPlaceWhoseItemsAroundItAreClosedIsFoundAgainAfterARelaunch() {
    fun posts(range: IntRange) = range.map { "p$it" }.toTypedArray()
    val items = block("S", *posts(0..399)) + block("R", "r1")
    for (gone in listOf(100..200, 200..300, 100..300)) {
      val user = PathWalker(items, PathBase.Queue, "p200")
      user.keeps("r1")
      user.chooses("p50")
      user.loses(*posts(gone))
      user.relaunches()
      user.chooses("p${gone.first - 1}")
      user.swipesOnThrough("r1", "p${gone.last + 1}")
    }
  }

  @Test
  fun aSavedPathHoldsOnlyWhatIsNeededToGoOnAndASwipeBackShowsTheSameItems() {
    val posts = List(5_000) { "p$it" }
    val items = block("S", *posts.toTypedArray()) + block("R", "r1", "r2")
    for (base in listOf(PathBase.Queue, PathBase.Run(posts.map(::TabId)))) {
      val user = PathWalker(items, base, "p0")
      repeat(2_000) { user.swipesOn() }
      user.keeps("r1", "r2")
      repeat(3_001) { user.swipesOn() }
      val shown = user.shown
      val reached = user.path
      val back = generateSequence { user.swipesBack() }.toList()
      user.path = reached

      val saved = user.path.saved(user.queue, reopenable = emptySet(), later = user.path.swipedPast)
      assertTrue(saved.path.trail.size < 100, "${saved.path.trail.size} items saved")
      user.relaunches()
      assertEquals(shown, user.shown)
      assertEquals(back, generateSequence { user.swipesBack() }.toList())
    }
  }

  @Test
  fun anItemPassedOverWhileHiddenStaysPassedOverAfterARelaunch() {
    val posts = List(200) { "p$it" }
    for (base in listOf(PathBase.Queue, PathBase.Run(posts.map(::TabId)))) {
      val user = PathWalker(block("S", *posts.toTypedArray()), base, "p0")
      user.hides("p50", "p51", "p90")
      repeat(190) { user.swipesOn() }
      user.relaunches()
      user.hides()
      val back = generateSequence { user.swipesBack() }.takeWhile { it != "p0" }.toList()
      assertEquals((posts.subList(1, 193) - setOf("p50", "p51", "p90")).asReversed(), back)
    }
  }

  @Test
  fun aStepReadsAQueueOf5000ItemsAtMostOnce() {
    val posts = List(4_999) { "p$it" }
    val all = block("S", *posts.toTypedArray())
    val runIds = CountedReads(posts.map(::TabId))
    for (base in listOf(PathBase.Queue, PathBase.Source(TabId("S")), PathBase.Run(runIds))) {
      var items = CountedReads(all)
      var queue = PathQueue(items)
      var path = QueuePath(base, TabId("p2000"))
      fun <T> reading(name: String, step: () -> T): T {
        items.reads = 0
        runIds.reads = 0
        val result = step()
        assertTrue(items.reads <= all.size, "$name read ${items.reads} items")
        assertTrue(runIds.reads <= runIds.size, "$name read ${runIds.reads} ids of the run")
        return result
      }
      fun moving(name: String, step: () -> QueuePath?) {
        path = checkNotNull(reading(name, step))
      }
      fun closing(vararg ids: String) {
        val before = queue
        val left = CountedReads(all.filter { it.id in before && it.id.value !in ids })
        val after = PathQueue(left)
        left.reads = 0
        moving("closing") { path.itemsLeft(before, after) }
        assertTrue(left.reads <= left.size, "closing read ${left.reads} of the items left")
        items = left
        queue = after
      }
      moving("keeping") { path.kept(TabId("p9"), queue) }
      moving("opening for later") { path.openedForLater(TabId("p8"), queue) }
      moving("swiping on") { path.forward(queue) }
      moving("swiping back") { path.swipeBack(queue) }
      moving("swiping on") { path.forward(queue) }
      moving("Back") { (path.back(queue) as? PathBack.GoesTo)?.path }
      closing("p2000", "p2001")
      closing(*Array(1_000) { "p${it + 2_500}" })
      moving("swiping on past gone items") { path.forward(queue) }
      moving("choosing a place") { path.placeChosen(TabId("p4000")) }
      moving("keeping") { path.kept(TabId("p7"), queue) }
      moving("choosing a place") { path.placeChosen(TabId("p1000")) }
      val listed = reading("listing the finds") { path.toCome(queue) }.map { it.id }
      val tap = QueueChange.FindChosen(TabId("p7"), listed, AfterFind.BaseGoesOn())
      moving("choosing a find") { path.findChosen(tap, queue) }
      moving("swiping back") { path.swipeBack(queue) }
      moving("restoring") {
        reading("saving") { path.saved(queue, reopenable = emptySet(), later = path.swipedPast) }
          .restored(queue, later = path.swipedPast)
      }
    }
  }

  private class CountedReads<T>(private val items: List<T>) : AbstractList<T>() {
    var reads = 0

    override val size: Int get() = items.size

    override fun get(index: Int): T = items[index].also { reads++ }
  }
}
