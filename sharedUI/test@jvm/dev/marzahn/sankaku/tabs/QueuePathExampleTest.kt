package dev.marzahn.sankaku.tabs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QueuePathExampleTest {
  private val pathToU4 = listOf("U3", "A", "a1", "a2", "B", "b1", "a2", "U3", "U4")

  @Test
  fun twoFindsDeepInARun() {
    val user = WorkedExample.run()
    user.opens("A")
    assertEquals("A", user.shown)
    assertEquals(emptyList(), user.toCome())
    user.keeps("a1", "a2")
    assertEquals(listOf("a1 on A", "a2 on A"), user.toComeFrom())
    user.swipesOnThrough("a1", "a2")
    assertEquals(emptyList(), user.toCome())
    user.opens("B")
    user.keeps("b1")
    assertEquals(listOf("b1 on B"), user.toComeFrom())
    user.swipesOnThrough("b1", "a2", "U3", "U4")
  }

  @Test
  fun swipingBackAndOnShowsTheSameItemsFromEveryItem() {
    for (stepsBack in 1..pathToU4.size) {
      val user = WorkedExample.toU4()
      val back = (pathToU4.dropLast(1).asReversed() + "U2").take(stepsBack)
      user.swipesBackThrough(*back.toTypedArray())
      val on = (listOf("U2") + pathToU4).takeLast(stepsBack)
      user.swipesOnThrough(*on.toTypedArray())
      user.swipesOnThrough("U5", "U6")
    }
  }

  @Test
  fun backOnASearchLeavesItsPostsToCome() {
    val user = WorkedExample.run()
    user.opens("A")
    user.keeps("a1", "a2")
    assertEquals("U3", user.goesBack())
    assertEquals(listOf("a1 on U3", "a2 on U3"), user.toComeFrom())
    user.swipesOnThrough("a1", "a2", "U3", "U4")
  }

  @Test
  fun backOnASearchInsideAFindLeavesItsPostsToCome() {
    val user = WorkedExample.run()
    user.opens("A")
    user.keeps("a1", "a2")
    user.swipesOnThrough("a1", "a2")
    user.opens("B")
    user.keeps("b1")
    assertEquals("a2", user.goesBack())
    assertEquals(listOf("b1 on a2"), user.toComeFrom())
    user.swipesOnThrough("b1", "a2", "U3", "U4")
  }

  @Test
  fun aSearchForLaterOpenedInAFindComesAfterThatSearchsPosts() {
    val user = WorkedExample.run()
    user.opens("A")
    user.keeps("a1", "a2")
    user.swipesOnThrough("a1")
    user.opensForLater("C")
    assertEquals(listOf("a2 on A", "C after A"), user.toComeFrom())
    user.swipesOnThrough("a2")
    user.opens("B")
    user.keeps("b1")
    user.swipesOnThrough("b1", "a2", "C")
    user.keeps("c1")
    user.swipesOnThrough("c1", "U3", "U4")
  }

  @Test
  fun aSearchForLaterOpenedOnTheRunsPostComesAfterItsSource() {
    val onPost = WorkedExample.run()
    onPost.opensForLater("C")
    assertEquals(listOf("C after S"), onPost.toComeFrom())
    onPost.swipesOnThrough("U4", "U5", "C", "U6")

    val onRecommended = WorkedExample.run()
    onRecommended.keeps("r1")
    onRecommended.swipesOnThrough("r1")
    onRecommended.opensForLater("C")
    onRecommended.swipesOnThrough("U3", "U4", "U5", "C", "U6")
  }

  @Test
  fun findsLeftForAnotherPlaceComeBeforeTheRunsEnd() {
    val user = WorkedExample.run()
    user.opens("A")
    user.keeps("a1", "a2")
    user.goesBack()
    user.chooses("U10")
    assertEquals(listOf("a1 on U3", "a2 on U3"), user.toComeFrom())
    val rest = (11..48).map { "U$it" }
    assertEquals(rest + "a1" + "a2", user.swipesOnToTheEnd())
    assertNull(user.swipesOn())
  }

  @Test
  fun thePlainQueueGoesOnFromThePostTheFindsHungOn() {
    val items = block("Browse", "k1", "k2", "k3") + block("A", "a1", "a2") + block("B", "b1") + block("Next")
    val user = PathWalker(items, PathBase.Queue, "k2")
    user.opens("A")
    user.keeps("a1", "a2")
    user.swipesOnThrough("a1", "a2")
    user.opens("B")
    user.keeps("b1")
    user.swipesOnThrough("b1", "a2", "k2", "k3", "Next")
    assertNull(user.swipesOn())
  }

  @Test
  fun aPostJustKeptComesBeforeTheOlderOnesOfItsSource() {
    val items = block("Browse", "old1", "old2", "old3", "new") + block("Next")
    val user = PathWalker(items, PathBase.Queue, "Browse")
    user.keeps("new")
    user.swipesOnThrough("new", "old1", "old2", "old3", "Next")
  }
}
