package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.di.SNAPSHOT_THREAD
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LaterHintTest {
  private val file = InMemoryTextFile()
  private val tabs = TabsController(RecordingTabStateStore())
  private val upNext = noUpNext(tabs, tips = Tips(file, touch = true))
  private val source = tabs.openSource("artist_a", shown = true)
  private val kept = listOf("p1", "p2", "p3").map { tabs.keepInto(source, it) }

  private fun relaunched() = noUpNext(tabs, tips = Tips(file, touch = true))

  @Test
  fun theHintShowsOnTheFirstKeptPostAndNotAfterOneSwipeOnNorAfterARelaunch() {
    tabs.activate(kept[0].id)
    assertTrue(upNext.showsLaterHint(onKeptPost = true))

    assertTrue(upNext.forward())

    assertFalse(upNext.showsLaterHint(onKeptPost = true))
    assertFalse(relaunched().showsLaterHint(onKeptPost = true))
  }

  @Test
  fun withTheTipPendingAndAPostAheadOnlyAKeptPostShowsTheHint() {
    tabs.activate(kept[0].id)

    assertTrue(upNext.showsLaterHint(onKeptPost = true))
    assertFalse(upNext.showsLaterHint(onKeptPost = false))
  }

  @Test
  fun swipingOnFromASourceOrGoingBackFromAKeptPostKeepsTheHint() {
    tabs.activate(source.id)
    upNext.forward()
    tabs.activate(kept[1].id)
    tabs.previous()

    assertTrue(relaunched().showsLaterHint(onKeptPost = true))
  }

  @Test
  fun theAppsUpNextMarksTheAppsTips() {
    val appFile = InMemoryTextFile()
    val fixture = TestKoin(
      overrides = {
        single<CoroutineContext>(SNAPSHOT_THREAD) { EmptyCoroutineContext }
        single { Tips(appFile, touch = true) }
      },
    )
    fixture.start()
    try {
      val appTabs = fixture.get<TabsController>()
      val appSource = appTabs.openSource("artist_a", shown = true)
      val first = appTabs.keepInto(appSource, "p1")
      appTabs.keepInto(appSource, "p2")
      appTabs.activate(first.id)

      fixture.get<UpNextState>().forward()

      assertFalse(Tips(appFile, touch = true).pending(Tip.LaterHint))
    } finally {
      fixture.stop()
    }
  }

  @Test
  fun onDesktopASwipeOnFromAKeptPostWritesNoTip() {
    val desktopFile = InMemoryTextFile()
    val desktop = noUpNext(tabs, tips = Tips(desktopFile, touch = false))
    tabs.activate(kept[0].id)

    desktop.forward()

    assertNull(desktopFile.read())
  }
}
