package dev.marzahn.sankaku.tabs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class EarlyTabStateStore(private val store: TabStateStore, worker: CoroutineScope) : TabStateStore by store {
  private var nextLoad = lazy(store::load).also { early -> worker.launch { val _ = early.value } }

  override fun load(): SavedTabs? = nextLoad.value.also { nextLoad = lazy(store::load) }
}
