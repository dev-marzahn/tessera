package dev.marzahn.sankaku

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlin.test.Test
import kotlin.test.assertEquals

class ClosedViewerSystemBarsTest {
  @Test
  fun aViewerThatLeftNoLongerSetsTheSystemBars() = runCompositionWithoutUi {
    var bars = "app"
    val requests = SystemBarRequests<String>(apply = { bars = it }, restore = { bars = "app" })
    var viewers by mutableStateOf(listOf("post 1"))
    setContent { viewers.forEach { viewer -> key(viewer) { SystemBarRequest(requests, viewer) } } }

    change { viewers = listOf("post 1", "post 2") }
    change { viewers = listOf("post 2") }
    assertEquals("post 2", bars)

    change { viewers = emptyList() }
    assertEquals("app", bars)
  }
}
