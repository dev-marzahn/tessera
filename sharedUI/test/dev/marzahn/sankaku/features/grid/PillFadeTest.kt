package dev.marzahn.sankaku.features.grid

import io.kotest.property.Arb
import io.kotest.property.arbitrary.float
import io.kotest.property.arbitrary.withEdgecases
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PillFadeTest {
  @Test
  fun pillFadeMatchesExpectedPointsAndStaysBoundedAndMonotone() = runTest {
    assertEquals(1f, pillShown(room = 300f, roomAtPeek = 300f, fade = 120f))
    assertEquals(1f, pillShown(room = 120f, roomAtPeek = 300f, fade = 120f))
    assertEquals(0.5f, pillShown(room = 60f, roomAtPeek = 300f, fade = 120f))
    assertEquals(0f, pillShown(room = 0f, roomAtPeek = 300f, fade = 120f))
    assertEquals(1f, pillShown(room = 90f, roomAtPeek = 90f, fade = 120f))
    assertEquals(0.5f, pillShown(room = 45f, roomAtPeek = 90f, fade = 120f))
    assertEquals(0f, pillShown(room = 0f, roomAtPeek = 90f, fade = 120f))
    assertEquals(0f, pillShown(room = 0f, roomAtPeek = 0f, fade = 120f))
    assertEquals(0f, pillShown(room = -10f, roomAtPeek = -10f, fade = 120f))

    val rooms = Arb.float(-20f..400f, includeNaNs = false).withEdgecases(-10f, 0f, 45f, 60f, 90f, 120f, 300f)
    val peeks = Arb.float(-20f..400f, includeNaNs = false).withEdgecases(-10f, 0f, 90f, 300f)
    val fades = Arb.float(1f..200f, includeNaNs = false).withEdgecases(120f)
    checkAll(rooms, peeks, fades) { room, roomAtPeek, fade ->
      val shown = pillShown(room, roomAtPeek, fade)
      assertTrue(shown in 0f..1f)
      assertTrue(pillShown(room + 1f, roomAtPeek, fade) >= shown)
      if (room <= 0f || roomAtPeek <= 0f) assertEquals(0f, shown)
      if (roomAtPeek > 0f && room >= roomAtPeek) assertEquals(1f, shown)
      if (roomAtPeek >= fade && room >= fade) assertEquals(1f, shown)
    }
  }
}
