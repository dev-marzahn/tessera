package dev.marzahn.sankaku

import kotlinx.coroutines.CancellationException

suspend fun <T> runSuspendCatching(block: suspend () -> T): Result<T> =
  runCatching { block() }.onFailure { if (it is CancellationException) throw it }
