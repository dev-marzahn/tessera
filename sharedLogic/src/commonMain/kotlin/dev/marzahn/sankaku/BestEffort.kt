package dev.marzahn.sankaku

fun bestEffort(nonSuspending: () -> Unit) {
  val _ = runCatching(nonSuspending)
}
