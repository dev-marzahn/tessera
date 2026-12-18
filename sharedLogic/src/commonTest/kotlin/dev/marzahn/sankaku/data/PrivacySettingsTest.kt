package dev.marzahn.sankaku.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrivacySettingsTest {
  @Test
  fun hidesInRecentsAndShowsAllRatingsByDefault() {
    val settings = PrivacySettings(InMemoryTextFile())

    assertTrue(settings.hideInRecents.value)
    assertFalse(settings.gOnly.value)
    assertFalse(settings.gOnlySwitch.value)
  }

  @Test
  fun bothSwitchesSurviveARestart() {
    val file = InMemoryTextFile()
    PrivacySettings(file).apply {
      setGOnly(true)
      setHideInRecents(false)
    }

    val restarted = PrivacySettings(file)
    assertTrue(restarted.gOnly.value)
    assertFalse(restarted.hideInRecents.value)
  }

  @Test
  fun startOnSurvivesARestart() {
    val file = InMemoryTextFile()
    PrivacySettings(file).setStartOn(StartOn.Browse)

    assertEquals(StartOn.Browse, PrivacySettings(file).startOn.value)
  }

  @Test
  fun alwaysStartInGOnlySwitchesItOnAtEveryLaunchButNotForTheRestOfTheRun() {
    val file = InMemoryTextFile()
    PrivacySettings(file).setAlwaysStartGOnly(true)

    val launched = PrivacySettings(file)
    assertTrue(launched.gOnly.value)
    assertTrue(launched.gOnlySwitch.value)
    launched.setGOnly(false)
    assertFalse(launched.gOnly.value)
    assertTrue(PrivacySettings(file).gOnly.value)
  }
}
