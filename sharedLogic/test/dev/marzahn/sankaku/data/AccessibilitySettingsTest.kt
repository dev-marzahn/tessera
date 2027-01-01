package dev.marzahn.sankaku.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccessibilitySettingsTest {
  @Test
  fun leftHandedSurvivesARestartAlongsideTheQueueButtons() {
    val file = InMemoryTextFile()
    AccessibilitySettings(file).apply {
      setLeftHanded(true)
      setShowQueueButtons(true)
    }

    val restarted = AccessibilitySettings(file)
    assertTrue(restarted.leftHanded.value)
    assertTrue(restarted.showQueueButtons.value)
  }

  @Test
  fun anUnreadableFileIsTheDefaults() {
    val file = InMemoryTextFile().apply { write("not json") }

    assertFalse(AccessibilitySettings(file).showQueueButtons.value)
    assertFalse(AccessibilitySettings(file).leftHanded.value)
  }
}
