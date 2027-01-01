package dev.marzahn.sankaku

import kotlin.test.Test
import kotlin.test.assertEquals

class AppVersionTest {
  @Test
  fun aBuildWithoutAVersionShowsDev() {
    assertEquals("dev", appVersionOf(buildVersion = "0.0.0"))
  }

  @Test
  fun aCanaryShowsItsWholeVersion() {
    assertEquals("100.4.0+10.41cebfe", appVersionOf(buildVersion = "100.4.0+10.41cebfe"))
  }
}
