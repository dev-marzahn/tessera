package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.api.dto.TagType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PostTitleTest {
  private fun tag(name: String, type: TagType, tagName: String? = name.lowercase().replace(' ', '_')) =
    TagDto(name = name, type = type.id, tagName = tagName)

  private val general = listOf("Monochrome", "1boy", "Short hair", "Smile").map { tag(it, TagType.General) }
  private val original = tag("Original", TagType.Copyright)

  @Test
  fun originalComesAfterTheGeneralTagsToo() {
    assertEquals("Monochrome · 1boy · Short hair", PostTitle.of(general + original))
  }

  @Test
  fun onlyFileAndTaggingTagsIsUntitled() {
    val tags = listOf(
      tag("High resolution", TagType.Automatic),
      tag("Translated", TagType.Meta),
      tag("English", TagType.Language),
    )
    assertNull(PostTitle.of(tags))
  }

  @Test
  fun rawNamesAreShownAsTheTagChipsShowThem() {
    val raw = tag("coconut_(girls_und_panzer)", TagType.Character, tagName = "coconut_(girls_und_panzer)")
    assertEquals("coconut (girls und panzer)", PostTitle.of(listOf(raw)))
    val onlyName = tag("speech_bubble", TagType.General, tagName = null)
    assertEquals("speech bubble", PostTitle.of(listOf(onlyName)))
    val display = tag("Coconut (Girls und Panzer)", TagType.Character, tagName = "coconut_(girls_und_panzer)")
    assertEquals("Coconut (Girls und Panzer)", PostTitle.of(listOf(display)))
  }

  @Test
  fun neverTheId() {
    assertNull(PostTitle.of(PostDto(id = "12345", md5 = "m", rating = "s", status = "active")))
  }
}
