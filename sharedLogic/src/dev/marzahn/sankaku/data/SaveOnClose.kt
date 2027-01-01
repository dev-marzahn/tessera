package dev.marzahn.sankaku.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class SaveOnClose(private val saves: List<WaitingSave>, private val scope: CoroutineScope) {
  fun start(): Job = scope.launch { saves.forEach { launch { it.saveNow() } } }
}
