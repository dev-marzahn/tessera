package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.Fixtures
import dev.marzahn.sankaku.api.SankakuJson
import dev.marzahn.sankaku.api.dto.PostDto
import kotlin.test.Test
import kotlin.test.assertEquals

class PostTypeTest {
  private val listed: PostDto = SankakuJson.decodeFromString(Fixtures.post())

  @Test
  fun aPostWithoutAFileTypeIsPlacedByItsExtension() {
    val types = listOf("mp4", "GIF", "jpg", "swf", null).map { listed.copy(fileType = null, fileExt = it).type }

    assertEquals(listOf(PostType.Video, PostType.Gif, PostType.Picture, PostType.Flash, null), types)
  }
}
