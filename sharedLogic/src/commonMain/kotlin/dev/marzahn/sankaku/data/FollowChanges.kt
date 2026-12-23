package dev.marzahn.sankaku.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class FollowChanges {
  private val sending = Mutex()
  private val _taken = MutableStateFlow(0)

  val taken: StateFlow<Int> = _taken.asStateFlow()

  internal suspend fun <T> oneAtATime(send: suspend () -> T): T = sending.withLock { send() }

  internal fun sankakuTookOne() = _taken.update { it + 1 }

  suspend fun awaitSent() = sending.withLock {}
}
