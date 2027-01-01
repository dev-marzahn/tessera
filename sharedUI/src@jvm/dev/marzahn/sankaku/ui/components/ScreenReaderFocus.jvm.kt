package dev.marzahn.sankaku.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun rememberScreenReaderFocus(): ScreenReaderFocus = FollowsKeyFocus

private object FollowsKeyFocus : ScreenReaderFocus {
  override val target: Modifier = Modifier

  override fun moveToTarget() = Unit
}
