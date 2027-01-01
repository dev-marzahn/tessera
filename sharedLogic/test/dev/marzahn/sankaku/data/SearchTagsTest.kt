package dev.marzahn.sankaku.data

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchTagsTest {
  @Test
  fun anOpenedTagSearchesByPopularity() {
    assertEquals(listOf("order:popularity", "blue_hair"), SearchTags.searchForOpenedTag("blue_hair"))
  }
}
