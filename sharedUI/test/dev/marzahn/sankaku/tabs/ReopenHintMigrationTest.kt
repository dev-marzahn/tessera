package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReopenHintMigrationTest {
  @Test
  fun anInstallThatHadUsedTheHoldNeverSeesTheTip() {
    for (holds in listOf(1, 20)) {
      val old = InMemoryTextFile("""{"holds":$holds}""")
      val file = InMemoryTextFile()
      migrateReopenHint(old, Tips(file, touch = true))
      assertNull(old.read())
      val restarted = Tips(file, touch = true).also { migrateReopenHint(old, it) }
      assertFalse(restarted.offer(Tip.ReopenHold))
    }
  }

  @Test
  fun anInstallThatNeverHeldStillSeesTheTip() {
    for (old in listOf(InMemoryTextFile("""{"holds":0}"""), InMemoryTextFile("{}"), InMemoryTextFile("not json"))) {
      val tips = Tips(InMemoryTextFile(), touch = true)
      migrateReopenHint(old, tips)
      assertNull(old.read())
      assertTrue(tips.offer(Tip.ReopenHold))
    }
  }

  @Test
  fun aHintThatCannotBeReadIsMigratedAtALaterStart() {
    val old = InMemoryTextFile("""{"holds":1}""")
    val unreadable = object : TextFile by old {
      override fun read(): String? = null
    }
    val tips = Tips(InMemoryTextFile(), touch = true)

    migrateReopenHint(unreadable, tips)
    assertTrue(tips.pending(Tip.ReopenHold))

    migrateReopenHint(old, tips)
    assertFalse(tips.pending(Tip.ReopenHold))
  }

  @Test
  fun aNewInstallSeesTheTipAndOtherTipsAreLeft() {
    val file = InMemoryTextFile()
    val tips = Tips(file, touch = true).apply { used(Tip.TabList) }
    migrateReopenHint(InMemoryTextFile(), tips)
    assertTrue(tips.pending(Tip.ReopenHold))
    assertTrue(tips.pending(Tip.GridGestures))
    assertFalse(Tips(file, touch = true).pending(Tip.TabList))
  }
}
