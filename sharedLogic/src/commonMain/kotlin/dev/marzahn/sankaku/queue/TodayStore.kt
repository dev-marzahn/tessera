package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.SignOut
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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

data class TodayCounts(val found: Int, val done: Int, val liked: Int, val dropped: Int = 0) {
  companion object {
    val NONE = TodayCounts(0, 0, 0)
  }
}

class TodayStore(
  private val file: TextFile,
  private val clock: Clock = Clock.System,
  private val zone: () -> TimeZone = TimeZoneContext.System::currentTimeZone,
  scope: CoroutineScope? = null,
) {
  private val state = MutableStateFlow(load())

  private val saver = changeSaver(scope, SAVE_DELAY, ::write)

  val saving: WaitingSave get() = saver

  val changes: StateFlow<Any?> = state.asStateFlow()

  init {
    saver.start()
  }

  fun counts(): TodayCounts =
    today()?.let { TodayCounts(it.found.size, it.done.size, it.liked.size, it.dropped.size) } ?: TodayCounts.NONE

  fun startOfToday(): Instant = date().atStartOfDayIn(zone())

  fun added(key: SourceKey) {
    if (key.isOnlyFavourites) return
    change { day ->
      if (key.value in day.done) day.copy(done = day.done - key.value) else day.copy(found = day.found + key.value)
    }
  }

  fun replaced(was: SourceKey?, key: SourceKey) {
    if (was == key) return
    if (was != null) change { it.copy(found = it.found - was.value) }
    added(key)
  }

  fun closed(key: SourceKey) {
    if (key.isOnlyFavourites) return
    change { it.copy(done = it.done + key.value) }
  }

  fun keptLeft(postId: String) = change { it.copy(dropped = it.dropped + postId) }

  fun keptBack(postId: String) = change { if (postId in it.dropped) it.copy(dropped = it.dropped - postId) else it }

  fun liked(postId: String, on: Boolean) = change {
    if (on) it.copy(liked = it.liked + postId) else it.copy(liked = it.liked - postId)
  }

  fun isLiked(postId: String): Boolean = today()?.liked?.contains(postId) == true

  fun likedPosts(): Set<String> = today()?.liked.orEmpty()

  fun clear() {
    state.value = null
    saver.changed()
    saver.skipDelay()
  }

  fun clearLikedOnSignOut(session: AuthSession, on: CoroutineScope) {
    on.launch {
      session.signOuts()
        .filter { it == SignOut.WhileRunning }
        .collect { change { day -> day.copy(liked = emptySet()) } }
    }
  }

  private fun date(): LocalDate = clock.now().toLocalDateTime(zone()).date

  private fun today(): TodayFile? = state.value?.takeIf { it.day == date().toString() }

  private fun change(next: (TodayFile) -> TodayFile) {
    val day = date().toString()
    val before = state.getAndUpdate { saved -> next(saved?.takeIf { it.day == day } ?: TodayFile(VERSION, day)) }
    if (state.value != before) saver.changed()
  }

  private fun load(): TodayFile? =
    file.readSaved<TodayFile>()
      ?.takeIf { it.version == VERSION }
      ?.let { it.copy(found = it.found.rekeyed(), done = it.done.rekeyed()) }

  private fun Set<String>.rekeyed(): Set<String> = mapNotNullTo(mutableSetOf()) { SourceKey.ofSaved(it)?.value }

  private fun write() {
    val day = state.value
    if (day == null) file.delete() else file.writeSaved(day)
  }

  companion object {
    private const val VERSION = 1
    val SAVE_DELAY = 1.seconds
  }
}

@Serializable
private data class TodayFile(
  val version: Int,
  val day: String,
  val found: Set<String> = emptySet(),
  val done: Set<String> = emptySet(),
  val liked: Set<String> = emptySet(),
  val dropped: Set<String> = emptySet(),
) {
  override fun toString() =
    "TodayFile(day=$day, found=${found.size}, done=${done.size}, liked=${liked.size}, dropped=${dropped.size})"
}
