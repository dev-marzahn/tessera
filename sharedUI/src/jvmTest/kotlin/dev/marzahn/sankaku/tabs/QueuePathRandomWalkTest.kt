package dev.marzahn.sankaku.tabs

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QueuePathRandomWalkTest {
  @Test
  fun everyWalkRetracesAndBringsUpWhatItListsInThatOrder() {
    repeat(300, ::checkWalk)
  }

  @Test
  fun aFindChosenFromTheListLeavesTheOthersToComeAndBackPutsItInTheListAgain() {
    repeat(300) { seed ->
      val random = Random(seed)
      val user = RandomWalk(random).walked()
      val listed = user.toCome() - user.shown
      val find = listed.randomOrNull(random) ?: return@repeat
      val start = user.path
      user.choosesFind(find)
      assertEquals(find, user.shown)
      val chosen = user.path
      val on = user.swipesOnToTheEnd()
      assertTrue(on.size < 200, "seed $seed goes on without end")
      val others = on.filter { it in listed && it != find }.distinct()
      assertEquals(listed.toSet() - find, others.toSet(), "seed $seed loses a find")
      val kept = start.finds.all.filter { it.isToCome && it.kind != FindKind.ForLater }
      val keptOn = kept.associate { it.id.value to it.on }
      val ofTheSameItem = { other: String -> other in keptOn && keptOn[other] == keptOn[find] }
      assertEquals((listed - find).filter(ofTheSameItem), others.filter(ofTheSameItem), "seed $seed")
      user.path = chosen
      assertEquals(start.shown.value, user.goesBack(), "seed $seed")
      assertEquals(listed.toSet(), user.toCome().toSet() - user.shown, "seed $seed after Back")
    }
  }

  private fun checkWalk(seed: Int) {
    val user = RandomWalk(Random(seed)).walked()
    val listed = user.toCome()
    val start = user.path
    val on = user.swipesOnToTheEnd()
    assertTrue(on.size < 200, "seed $seed goes on without end")
    assertEquals(listed, on.filter { it in listed }.distinct(), "seed $seed")
    user.path = start
    val shown = listOf(user.shown) + on
    val sourcesOfTheBase = start.finds.all.map { it.on }.filter { it.find == null }.map { it.id }
    val searches = start.toCome(user.queue).map { it.foundOn.first() }.filter(user.queue::isSource) - sourcesOfTheBase
    val done = searches.map { it.value } - shown
    assertEquals(emptyList(), done, "seed $seed lists finds under searches that no swipe shows")
    val keptInWhatIsShown = start.finds.all
      .filter { it.isToCome && it.kind == FindKind.KeptInSource && it.on.id == start.shown }
      .map { it.id }
    val elsewhere = start.toCome(user.queue).filter { it.id in keptInWhatIsShown && it.foundOn.first() != start.shown }
    assertEquals(emptyList(), elsewhere, "seed $seed lists finds of the search shown under another item")
    assertTrue(shown.zipWithNext().none { (item, next) -> item == next }, "seed $seed shows an item twice in a row")
    if (start.base == PathBase.Queue) {
      val toCome = start.finds.all.filter { it.isToCome && user.queue.shows(it.id) }.map { it.id.value }
      assertEquals(toCome.toSet() - user.shown, listed.toSet() - user.shown, "seed $seed loses a find")
    }
    repeat(on.size) { user.swipesOn() }
    assertEquals(shown.dropLast(1).asReversed(), on.map { user.swipesBack() }, "seed $seed back")
    assertEquals(on, on.map { user.swipesOn() }, "seed $seed on again")
  }
}

private class RandomWalk(private val random: Random) {
  private data class Closed(val id: String, val wasDecided: Boolean)

  private val searches = listOf("A", "B", "C", "D", "S")
  private val posts = listOf("a1", "a2", "a3", "b1", "c1", "r1", "r2", "U2", "U7")
  private val closed = ArrayDeque<Closed>()
  private val user = listOf(
    WorkedExample.queue(),
    WorkedExample.run(),
    PathWalker(WorkedExample.items, PathBase.Source(TabId("T")), "U9"),
  ).random(random)

  private val moves = listOf<() -> Unit>(
    { decidesNothing { present(searches)?.let(user::opens) } },
    { decidesNothing { present(posts)?.let(user::opens) } },
    { decidesNothing { present(posts)?.let { user.keeps(it) } } },
    { decidesNothing { present(posts)?.let { user.keeps(it) } } },
    { decidesNothing { present(searches)?.let(user::opensForLater) } },
    { decidesNothing { user.swipesBack() } },
    { decidesNothing { user.relaunches() } },
    { user.goesBack()?.let { assertTrue(it !in user.decided()) } },
    { user.swipesOn() },
    { user.hides(posts.random(random), searches.random(random)) },
    { oneIn4 { present(searches + posts + "U3" + "U4")?.let(::closes) } },
    { oneIn4 { closed.removeLastOrNull()?.let(::undoes) } },
    { oneIn4 { closesWhatIsShownAndUndoes() } },
    { oneIn4 { user.chooses("U${random.nextInt(8, 48)}") } },
  )

  fun walked(): PathWalker {
    repeat(40) {
      moves.random(random)()
      if (!user.queue.shows(user.path.shown) && user.swipesOn() == null) user.chooses("U20")
    }
    return user
  }

  private fun present(ids: List<String>): String? = ids.filter { TabId(it) in user.queue }.randomOrNull(random)

  private fun oneIn4(move: () -> Unit) {
    if (random.nextInt(4) == 0) move()
  }

  private fun decidesNothing(move: () -> Unit) {
    val decided = user.decided()
    move()
    assertEquals(decided, user.decided())
  }

  private fun closes(id: String) {
    closed += Closed(id, id in user.decided())
    user.loses(id)
  }

  private fun undoes(undone: Closed) {
    val decided = user.decided()
    user.undoesClosing(undone.id)
    assertEquals(if (undone.wasDecided) decided else decided - undone.id, user.decided())
  }

  private fun closesWhatIsShownAndUndoes() {
    val shown = user.shown
    val on = onFromHere()
    decidesNothing {
      user.loses(shown)
      user.undoesClosing(shown)
    }
    assertEquals(shown, user.shown)
    assertEquals(on, onFromHere())
  }

  private fun onFromHere(): List<String> {
    val here = user.path
    return user.swipesOnToTheEnd().also { user.path = here }
  }
}
