package dev.marzahn.sankaku.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import kotlin.test.assertTrue

internal fun SemanticsNodeInteraction.requestScrollBy(y: Float) {
  performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(0f, y), "nothing took the scroll by $y") }
}

internal fun SemanticsNodeInteraction.requestProgress(value: Float) {
  performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(value), "nothing took the value $value") }
}

internal fun SemanticsNodeInteraction.textLayout(): TextLayoutResult = fetchSemanticsNode().textLayouts().single()

internal fun SemanticsNode.textLayouts(): List<TextLayoutResult> {
  val layouts = mutableListOf<TextLayoutResult>()
  val answered = config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts) == true
  return if (answered) layouts else emptyList()
}
