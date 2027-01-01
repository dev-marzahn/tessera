package dev.marzahn.sankaku.features.tag

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.api.dto.TagAndWiki
import dev.marzahn.sankaku.data.TagsRepository
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.shell.RetryWhenBack
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject

internal sealed interface TagPageState {
  data object Loading : TagPageState

  data class Loaded(val page: TagAndWiki) : TagPageState

  data class Failed(val error: ApiError) : TagPageState {
    val unreachable: Boolean get() = error is ApiError.Network
  }
}

internal class TagPageLoad(val state: TagPageState, val retry: () -> Unit)

@Composable
internal fun rememberTagPageLoad(
  searchName: String,
  shown: Boolean,
  tags: TagsRepository,
  connectivity: ConnectivityState = koinInject(),
): TagPageLoad {
  var attempt by remember { mutableIntStateOf(0) }
  val state by produceState<TagPageState>(TagPageState.Loading, searchName, attempt) {
    value = TagPageState.Loading
    value = try {
      TagPageState.Loaded(tags.page(searchName))
    } catch (e: CancellationException) {
      throw e
    } catch (e: ApiError) {
      TagPageState.Failed(e)
    }
  }
  var retryWhenShown by remember { mutableStateOf(false) }
  RetryWhenBack(connectivity) {
    if ((state as? TagPageState.Failed)?.unreachable == true) {
      if (shown) attempt++ else retryWhenShown = true
    }
  }
  LaunchedEffect(shown) {
    if (shown && retryWhenShown) {
      retryWhenShown = false
      attempt++
    }
  }
  return TagPageLoad(state, retry = { attempt++ })
}
