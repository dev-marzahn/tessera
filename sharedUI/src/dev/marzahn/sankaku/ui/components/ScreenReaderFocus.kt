package dev.marzahn.sankaku.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal interface ScreenReaderFocus {
  val target: Modifier

  fun moveToTarget()
}

@Composable
internal expect fun rememberScreenReaderFocus(): ScreenReaderFocus
