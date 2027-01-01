package dev.marzahn.sankaku.ui.components

import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics

@Composable
internal actual fun rememberScreenReaderFocus(): ScreenReaderFocus {
  val view = LocalView.current
  return remember(view) { ComposeViewFocus(view) }
}

private class ComposeViewFocus(private val view: View) : ScreenReaderFocus {
  override val target: Modifier = Modifier.semantics { set(FocusTarget, this@ComposeViewFocus) }

  override fun moveToTarget() {
    if (!view.context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) return
    // Compose has no public call for accessibility focus (1.13.1)
    val nodes = (view as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
    val node = nodes.firstOrNull { it.config.getOrNull(FocusTarget) === this } ?: return
    view.accessibilityNodeProvider.performAction(node.id, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
  }
}

private val FocusTarget = SemanticsPropertyKey<ScreenReaderFocus>("ScreenReaderFocusTarget")
