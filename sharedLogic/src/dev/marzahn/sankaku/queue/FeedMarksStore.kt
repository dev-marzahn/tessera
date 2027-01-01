package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.signOuts
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.WaitingSave
import dev.marzahn.sankaku.data.changeSaver
import dev.marzahn.sankaku.data.readSaved
import dev.marzahn.sankaku.data.writeSaved
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

class FeedMarksStore(
  private val file: TextFile,
  private val clock: Clock = Clock.System,
  scope: CoroutineScope? = null,
) {
  private val state = MutableStateFlow(load())

  private val saver = changeSaver(scope, SAVE_DELAY, ::write)

  val saving: WaitingSave get() = saver

  private val _clears = MutableStateFlow(0)

  val clears: StateFlow<Int> = _clears.asStateFlow()

  init {
    saver.start()
  }

  fun get(feed: Feed): FeedMarks? = state.value[feed.tag]?.takeUnless { FeedReading.expired(feed, it, clock.now()) }

  fun expired(feed: Feed): Boolean = state.value[feed.tag]?.let { FeedReading.expired(feed, it, clock.now()) } == true

  fun set(feed: Feed, marks: FeedMarks) {
    if (state.value[feed.tag] == marks) return
    state.update { it + (feed.tag to marks) }
    saver.changed()
  }

  fun clear() {
    state.value = emptyMap()
    _clears.update { it + 1 }
    saver.changed()
    saver.skipDelay()
  }

  fun clearOnSignOut(session: AuthSession, scope: CoroutineScope) {
    scope.launch { session.signOuts().collect { clear() } }
  }

  private fun load(): Map<String, FeedMarks> =
    file.readSaved<MarksFile>()?.takeIf { it.version == MarksFile.VERSION }?.feeds.orEmpty()

  private fun write() {
    val feeds = state.value
    if (feeds.isEmpty()) file.delete() else file.writeSaved(MarksFile(MarksFile.VERSION, feeds))
  }

  companion object {
    val SAVE_DELAY = 1.seconds
  }
}

@Serializable
private data class MarksFile(val version: Int, val feeds: Map<String, FeedMarks> = emptyMap()) {
  companion object {
    const val VERSION = 1
  }
}
