package dev.marzahn.sankaku.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Stable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Stable
class SheetExit internal constructor(
  private val sheet: SheetState,
  private val scope: CoroutineScope,
  private val onGone: () -> Unit,
) {
  private var leaving = false

  fun leaveAfter(action: () -> Unit) = leave(before = action, after = {})

  fun leaveThen(action: () -> Unit) = leave(before = {}, after = action)

  private fun leave(before: () -> Unit, after: () -> Unit) {
    if (leaving) return
    leaving = true
    before()
    scope.launch { sheet.hide() }.invokeOnCompletion {
      onGone()
      after()
    }
  }
}
