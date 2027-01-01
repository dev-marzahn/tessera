package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.api.dto.PostDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class PostType {
  @SerialName("video")
  Video,

  @SerialName("gif")
  Gif,

  @SerialName("picture")
  Picture,

  @SerialName("flash")
  Flash,
}

val PostDto.type: PostType?
  get() {
    val mime = originalMimeType(this).orEmpty()
    return when {
      mime.startsWith("video/") -> PostType.Video
      fileExt.equals("swf", ignoreCase = true) || fileType.orEmpty().contains("flash", ignoreCase = true) ->
        PostType.Flash
      mime == "image/gif" -> PostType.Gif
      mime.startsWith("image/") -> PostType.Picture
      else -> null
    }
  }
