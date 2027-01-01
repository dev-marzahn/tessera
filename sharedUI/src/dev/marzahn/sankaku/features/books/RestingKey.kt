package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.abs

@Composable
internal fun PagerState.restingKey(keyOf: (page: Int) -> Any): Any {
  var lastRest by remember(this) { mutableStateOf(keyOf(currentPage)) }
  val key by remember(this) { derivedStateOf { if (isScrollInProgress) lastRest else laidOutKey() ?: lastRest } }
  val composedKey = key
  SideEffect { lastRest = composedKey }
  return composedKey
}

private fun PagerState.laidOutKey(): Any? = layoutInfo.visiblePagesInfo.minByOrNull { abs(it.offset) }?.key
