package dev.marzahn.sankaku.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeout
import org.koin.core.module.Module
import org.koin.dsl.onClose

internal fun Module.unconfinedAppScope() {
  single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Unconfined) } onClose { it?.cancel() }
}

internal suspend fun CoroutineScope.joinNewDirectChildren(action: suspend () -> Unit) {
  val before = coroutineContext.job.children.toSet()
  action()
  withTimeout(5_000) {
    coroutineContext.job.children.filter { it !in before }.forEach { it.join() }
  }
}
