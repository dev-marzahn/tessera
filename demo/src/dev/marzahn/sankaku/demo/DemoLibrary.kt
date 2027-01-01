package dev.marzahn.sankaku.demo

internal data class DemoBook(val id: String, val title: String, val pages: List<DemoPost>) {
  val tagNames: List<String> = pages.flatMap { it.tagNames }.distinct()
}

internal object DemoLibrary {
  private val pictures = DemoCatalogue.posts.filterNot { it.isVideo }

  val books: List<DemoBook> = listOf(
    DemoBook("demo-book-fillers", "Fillers", picturesTagged("filler")),
    DemoBook("demo-book-portraits", "Portraits", picturesTagged("portrait")),
    DemoBook("demo-book-landscapes", "Landscapes", picturesTagged("landscape")),
    DemoBook("demo-book-pictures", "Every picture, oldest first", pictures.sortedBy { it.postedAt }),
  )

  fun find(id: String): DemoBook? = books.firstOrNull { it.id == id }

  fun holding(post: DemoPost): List<DemoBook> = books.filter { book -> book.pages.any { it.media == post.media } }

  private fun picturesTagged(tag: String) = pictures.filter { tag in it.tagNames }
}
