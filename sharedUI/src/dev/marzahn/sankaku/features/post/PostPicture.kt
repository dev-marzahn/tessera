package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil3.ImageLoader
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.PostDto
import org.koin.compose.koinInject

internal sealed interface PostPicture {
  val post: PostDto

  data class Loaded(override val post: PostDto) : PostPicture

  data class SavedPreview(override val post: PostDto) : PostPicture
}

internal val PostPicture.loadedPost: PostDto? get() = (this as? PostPicture.Loaded)?.post

@Composable
internal fun rememberSavedPreview(
  route: Route.Post,
  imageLoader: ImageLoader = koinInject(),
): PostPicture.SavedPreview? = remember(route.id, route.md5) { savedPreview(route, imageLoader) }

internal fun savedPreview(route: Route.Post, imageLoader: ImageLoader): PostPicture.SavedPreview? {
  val md5 = route.md5 ?: return null
  return decodedInMemory(imageLoader, md5)?.let { preview ->
    PostPicture.SavedPreview(
      PostDto(
        id = route.id,
        md5 = md5,
        rating = route.rating.orEmpty(),
        status = "",
        previewWidth = preview.width,
        previewHeight = preview.height,
      ),
    )
  }
}
