package dev.marzahn.sankaku.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle

internal const val NEXT = "Next: "

data class PlaceText(val name: String, val figures: String? = null) {
  val spoken: String get() = listOfNotNull(name, figures).joinToString(", ")

  fun comingNext() = PlaceText(NEXT + name, figures)
}

@Composable
fun PlaceLine(text: PlaceText, style: TextStyle, modifier: Modifier = Modifier) =
  NameWithTail(text.name, text.figures?.let { " · $it" }.orEmpty(), style, modifier)
