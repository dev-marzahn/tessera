package dev.marzahn.sankaku.api

enum class Feed(val tag: String, val flag: String, val label: String) {
  ForYou("feed:for-you", "is_recommendation", "For you"),
  Following("feed:following", "is_following", "Following"),
  ;

  fun isIn(tags: List<String>): Boolean = tags.any { of(it) == this }

  companion object {
    fun of(tag: String): Feed? = entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) }
  }
}
