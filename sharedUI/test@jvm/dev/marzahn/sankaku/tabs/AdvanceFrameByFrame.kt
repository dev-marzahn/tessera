package dev.marzahn.sankaku.tabs

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

internal const val FRAME = 16L

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.advanceFrameByFrame(millis: Long) {
  repeat((millis / FRAME).toInt()) { mainClock.advanceTimeBy(FRAME) }
}
