package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.NOW
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SignedUrlTest {
  @Test
  fun unsignedUrlsAreNotUsable() {
    assertNull(signedUrlExpiresAt("https://s.sankakucomplex.com/data/01/23/x.png"))
    assertFalse(isSignedUrlUsable("https://s.sankakucomplex.com/data/01/23/x.png", NOW))
    assertFalse(isSignedUrlUsable("not a url ::", NOW))
  }
}
