package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.bestEffort

class KeptCopy(private val file: TextFile) {
  private var unwritten: String? = null

  fun hold(text: String) {
    unwritten = text
  }

  fun keep(text: String) {
    hold(text)
    bestEffort { flush() }
  }

  fun flush() {
    unwritten?.let(file::write)
    unwritten = null
  }

  fun delete() {
    unwritten = null
    file.delete()
  }
}
