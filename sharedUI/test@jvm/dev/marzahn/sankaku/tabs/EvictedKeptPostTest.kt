package dev.marzahn.sankaku.tabs

import androidx.lifecycle.ViewModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EvictedKeptPostTest {
  private class ScreenModel : ViewModel() {
    var cleared = false
      private set

    override fun onCleared() {
      cleared = true
    }
  }

  private class Shown(val tab: TabState, val model: ScreenModel)

  private val tabs = TabsController()

  private fun showScreen(): Shown {
    val model = ScreenModel()
    tabs.activeTab.entryOwner("screen").viewModelStore.put("model", model)
    return Shown(tabs.activeTab, model)
  }

  private fun showKeptPost(id: String): Shown {
    tabs.openLone(keptPost(id))
    return showScreen()
  }

  @Test
  fun aKeptPostLeftLongAgoLetsGoOfItsScreenWhileTheSourceKeepsIts() {
    val source = showScreen()

    val posts = (0..TabsController.RECENT_POST_TABS).map { showKeptPost("p$it") }

    assertEquals(listOf(posts.first()), posts.filter { it.model.cleared })
    assertFalse(posts.first().tab.hasShownState)
    assertFalse(source.model.cleared)
  }

  @Test
  fun aClosedKeptPostTakesNoPlaceAmongTheRecentOnes() {
    val posts = (1..TabsController.RECENT_POST_TABS).map { showKeptPost("p$it") }
    val oldest = posts.first()
    tabs.close(posts[1].tab.id)

    showKeptPost("in the closed one's place")
    assertFalse(oldest.model.cleared)

    showKeptPost("one too many")
    assertTrue(oldest.model.cleared)
  }
}
