package dev.marzahn.sankaku.tabs

import androidx.compose.ui.test.SemanticsNodeInteraction
import kotlin.test.assertTrue

private val ALPHA_PATTERN = Regex("""alpha=([0-9.]+)""")

internal fun SemanticsNodeInteraction.renderedAlpha(): Float {
  val alphas = fetchSemanticsNode().layoutInfo.getModifierInfo()
    .mapNotNull { ALPHA_PATTERN.find(it.modifier.toString())?.groupValues?.get(1)?.toFloatOrNull() }
  assertTrue(alphas.isNotEmpty(), "Expected an alpha modifier on node")
  return alphas.fold(1f, Float::times)
}
