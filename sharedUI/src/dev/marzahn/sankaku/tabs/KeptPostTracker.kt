package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.data.WaitingSave
import dev.marzahn.sankaku.queue.KeptPost
import dev.marzahn.sankaku.queue.KeptPostStore
import dev.marzahn.sankaku.succeeds
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class KeptPostTracker(
  private val queue: TabsController,
  private val posts: PostsRepository,
  private val store: KeptPostStore,
  private val background: TabsBackground,
) : WaitingSave {
  private val tracking = Mutex()

  init {
    background.scope.launch { keepSaving() }
  }

  @OptIn(FlowPreview::class)
  private suspend fun keepSaving() =
    combine(queue.revision, posts.loads, ::Pair).debounce(KeptPostStore.SAVE_DELAY).collect { saveNow() }

  fun saveSoon() {
    background.scope.launch { saveNow() }
  }

  override suspend fun saveNow() {
    val _ = succeeds(::track)
    store.saveNow()
  }

  private suspend fun track() = tracking.withLock {
    val (queued, reopenable) = readInSnapshot(
      background.snapshotThread,
      capture = { queue.tabs.value to queue.closed.value },
      read = { (tabs, closed) -> queue.openPosts(tabs) to closed.flatMapTo(HashSet(), ::postsOf) },
    )
    val loaded = posts.cachedPosts(queued + reopenable)
    store.update(queued, reopenable, loaded.mapValues { (_, post) -> KeptPost.of(post) })
  }

  private fun postsOf(closed: ClosedTab): List<String> = closed.members.mapNotNull { (it.top as? Route.Post)?.id }
}
