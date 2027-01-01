package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.PostsRepository
import kotlinx.coroutines.flow.first

data class StripPosts(val posts: List<PostDto>, val more: Route? = null)

internal class FamilyStrip(val strip: SheetStrip, val load: suspend (narrowedBy: List<String>) -> StripPosts)

internal fun familyStrips(post: PostDto, repository: PostsRepository): List<FamilyStrip> = buildList {
  post.parentId?.let { parent ->
    add(FamilyStrip(SheetStrip.Parent) { StripPosts(listOfNotNull(repository.parent(parent, it))) })
  }
  if (post.hasChildren) {
    add(
      FamilyStrip(SheetStrip.Children) {
        val children = repository.children(post.id, it)
        StripPosts(children.posts, more = Route.Grid(listOf("parent:${post.id}")).takeIf { children.mayHaveMore })
      },
    )
  }
}

internal sealed interface StripState {
  data object Loading : StripState
  data object Failed : StripState
  data class Loaded(val strip: StripPosts) : StripState
}

internal class StripLoad(val state: StripState, val retry: () -> Unit)

@Composable
internal fun rememberStripLoad(
  postId: String,
  narrowedBy: List<String>,
  onScreen: () -> Boolean,
  load: suspend (narrowedBy: List<String>) -> StripPosts,
): StripLoad {
  val loader by rememberUpdatedState(load)
  val visible by rememberUpdatedState(onScreen)
  var attempt by remember { mutableIntStateOf(0) }
  var state by remember(postId, narrowedBy) { mutableStateOf<StripState>(StripState.Loading) }
  LaunchedEffect(postId, narrowedBy, attempt) {
    snapshotFlow { visible() }.first { it }
    state = StripState.Loading
    state = try {
      StripState.Loaded(loader(narrowedBy))
    } catch (_: ApiError) {
      StripState.Failed
    }
  }
  return StripLoad(state, retry = { attempt++ })
}
