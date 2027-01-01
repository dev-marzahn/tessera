package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.Viewing
import dev.marzahn.sankaku.tabs.TabsController
import org.koin.compose.koinInject

fun actedOn(seen: SeenStore, tabs: TabsController): (PostDto) -> Unit = { post ->
  seen.record(post.id, post.md5)
  tabs.touchActive()
}

fun openedFrom(tabs: TabsController, actedOn: (PostDto) -> Unit): (PostDto) -> Unit = {
  if (tabs.isDecided(tabs.activeTab)) actedOn(it) else tabs.touchActive()
}

fun Viewing.keepingFrom(keep: (PostDto) -> Unit): (PostDto) -> Unit = { post ->
  keeping(post.id)
  keep(post)
}

@Composable
fun rememberViewing(
  current: PostDto?,
  isDecided: () -> Boolean = { true },
  seen: SeenStore = koinInject(),
): Viewing {
  val viewing = remember(seen) { Viewing(seen) }
  val decided by rememberUpdatedState(isDecided)
  SideEffect { viewing.current(current?.id, current?.md5) }
  DisposableEffect(viewing) { onDispose { if (decided()) viewing.leave() } }
  return viewing
}
