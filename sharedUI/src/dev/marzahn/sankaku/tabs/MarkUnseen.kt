package dev.marzahn.sankaku.tabs

internal const val MARK_UNSEEN = "Mark unseen"

internal fun TabsController.markUnseen(tab: TabState, announce: (String) -> Unit) {
  keepAgain(tab.id)
  announce("${tab.title} marked unseen")
}
