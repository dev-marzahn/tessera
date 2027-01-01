package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class NewTab(private val tabs: TabsController) {
  var searchFor: TabId? by mutableStateOf(null)
    private set

  fun open() {
    tabs.openNewTab()
    searchFor = tabs.active.value
  }

  fun take(shown: TabId): Boolean {
    if (searchFor != shown) return false
    searchFor = null
    return true
  }
}
