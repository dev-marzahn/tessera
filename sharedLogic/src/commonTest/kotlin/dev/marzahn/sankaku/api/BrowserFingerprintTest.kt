package dev.marzahn.sankaku.api

import kotlin.test.Test
import kotlin.test.assertEquals

class BrowserFingerprintTest {
  @Test
  fun androidIsTheReducedAndroidChrome() {
    val android = BrowserFingerprint(BrowserPlatform.Android, 157)
    assertEquals(
      "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Mobile Safari/537.36",
      android.userAgent,
    )
    assertEquals(
      mapOf(
        "sec-ch-ua" to "\"Not-A.Brand\";v=\"99\", \"Google Chrome\";v=\"157\", \"Chromium\";v=\"157\"",
        "sec-ch-ua-mobile" to "?1",
        "sec-ch-ua-platform" to "\"Android\"",
      ),
      android.clientHints,
    )
  }

  @Test
  fun androidDesktopSiteIsTheReducedLinuxChrome() {
    val desktopSite = BrowserFingerprint(BrowserPlatform.AndroidDesktopSite, 157)
    assertEquals(
      "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36",
      desktopSite.userAgent,
    )
    assertEquals(
      mapOf(
        "sec-ch-ua" to "\"Not-A.Brand\";v=\"99\", \"Google Chrome\";v=\"157\", \"Chromium\";v=\"157\"",
        "sec-ch-ua-mobile" to "?0",
        "sec-ch-ua-platform" to "\"Linux\"",
      ),
      desktopSite.clientHints,
    )
  }
}
