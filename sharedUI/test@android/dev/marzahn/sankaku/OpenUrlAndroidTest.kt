package dev.marzahn.sankaku

import android.content.ActivityNotFoundException
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenUrlAndroidTest {
  @Test
  fun noAppForTheLinkFails() {
    assertEquals(OpenUrlResult.Failed, openUrlResultOf { throw ActivityNotFoundException() })
  }

  @Test
  fun aLinkNoAppMayOpenFails() {
    assertEquals(OpenUrlResult.Failed, openUrlResultOf { throw SecurityException() })
  }

  @Test
  fun aLaunchedLinkOpens() {
    var started = 0
    assertEquals(OpenUrlResult.Opened, openUrlResultOf { started++ })
    assertEquals(1, started)
  }
}
