package dev.marzahn.sankaku.tabs

internal fun blockStart(all: List<TabState>, index: Int): Int {
  val head = all[index].head
  var start = index
  while (start > 0 && all[start].block == head && all[start - 1].head == head) start--
  return start
}

internal fun blockEnd(all: List<TabState>, index: Int): Int {
  val head = all[index].head
  var end = index
  while (end < all.lastIndex && all[end + 1].block == head) end++
  return end
}
