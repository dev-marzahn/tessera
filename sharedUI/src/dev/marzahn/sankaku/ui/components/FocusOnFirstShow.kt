package dev.marzahn.sankaku.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

class FocusOnFirstShow(val key: Long, val isFirstShow: () -> Boolean)

@Composable
fun Modifier.focusOnFirstShow(show: FocusOnFirstShow): Modifier {
  val keyFocus = remember { FocusRequester() }
  val screenReaderFocus = rememberScreenReaderFocus()
  LaunchedEffect(show.key) {
    if (!show.isFirstShow()) return@LaunchedEffect
    keyFocus.requestFocus()
    screenReaderFocus.moveToTarget()
  }
  return focusRequester(keyFocus).then(screenReaderFocus.target)
}
