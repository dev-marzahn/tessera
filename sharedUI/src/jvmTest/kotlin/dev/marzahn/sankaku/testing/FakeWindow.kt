package dev.marzahn.sankaku.testing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.IntSize

internal class FakeWindow(override val containerSize: IntSize = IntSize.Zero) : WindowInfo {
  override var isWindowFocused by mutableStateOf(true)
  override val keyboardModifiers = PointerKeyboardModifiers(0)
}
