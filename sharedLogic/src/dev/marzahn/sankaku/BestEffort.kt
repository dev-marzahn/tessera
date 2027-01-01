package dev.marzahn.sankaku

import kotlinx.coroutines.CancellationException

fun bestEffort(nonSuspending: () -> Unit) {
  val _ = runCatching(nonSuspending)
}

suspend fun succeeds(attempt: suspend () -> Unit): Boolean =
  runCatching { attempt() }
    .onFailure { if (it is CancellationException) throw it }
    .isSuccess
