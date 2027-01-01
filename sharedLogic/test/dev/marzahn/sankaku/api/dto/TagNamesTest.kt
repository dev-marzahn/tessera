package dev.marzahn.sankaku.api.dto

import kotlin.test.Test
import kotlin.test.assertEquals

class TagNamesTest {
  @Test
  fun aKeyWithNoNameHasSpacesAndEachWordCapitalised() {
    assertEquals("Jien (Nikke)", TagNames.ofKey("jien_(nikke)"))
    assertEquals("Blue Hair", TagNames.ofKey("blue_hair"))
    assertEquals("K-suwabe", TagNames.ofKey("k-suwabe"))
    assertEquals("McDonald's", TagNames.ofKey("mcDonald's"))
    assertEquals("1boy", TagNames.ofKey("1boy"))
  }

  @Test
  fun aRealNameIsShownAsTheSiteGivesIt() {
    assertEquals("K-Suwabe", TagSuggestion(tagName = "k-suwabe", name = "K-Suwabe").displayName)
    assertEquals(
      "Blue Hair",
      TagSuggestion(tagName = "blue_hair", name = "blue_hair", nameEn = "Blue Hair").displayName,
    )
    assertEquals("^_^", TagNames.shown("^_^", "^_^_(emoticon)"))
    assertEquals("text", TagSuggestion(tagName = "-text", name = "-text").displayName)
  }
}
