package dev.marzahn.sankaku.features.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.api.dto.SeriesDto
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.data.BookListItem
import dev.marzahn.sankaku.data.BookSearch
import dev.marzahn.sankaku.data.BooksPlace
import dev.marzahn.sankaku.data.BooksRepository
import dev.marzahn.sankaku.data.FIRST_BOOKS_PAGE
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.features.grid.ratingLocked
import dev.marzahn.sankaku.shell.ScreenShown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch

internal fun AuthSession.booksRatingLocked(privacy: PrivacySettings, scope: CoroutineScope): StateFlow<Boolean> =
  combine(isSignedIn, privacy.gOnly) { signedIn, gOnly -> ratingLocked(signedIn, gOnly) }
    .stateIn(scope, SharingStarted.Eagerly, ratingLocked(isSignedIn.value, privacy.gOnly.value))

private data class BooksSearchState(val signedIn: Boolean, val ratingLocked: Boolean)

private fun AuthSession.bookSearches(privacy: PrivacySettings): Flow<BooksSearchState> =
  combine(state.map { it is AuthState.SignedIn }, privacy.gOnly) { signedIn, gOnly ->
    BooksSearchState(signedIn, ratingLocked(signedIn, gOnly))
  }.distinctUntilChanged()

data class BookListStart(val tags: List<String>, val place: BooksPlace?)

sealed interface Placing {
  data class Opening(val place: BooksPlace) : Placing

  data class Opened(val lastRow: String) : Placing
}

@OptIn(ExperimentalCoroutinesApi::class)
class BookListViewModel(
  start: BookListStart,
  repository: BooksRepository,
  session: AuthSession,
  privacy: PrivacySettings,
) : ViewModel() {
  val ratingLocked: StateFlow<Boolean> = session.booksRatingLocked(privacy, viewModelScope)

  val placing: StateFlow<Placing?> get() = _placing

  private val _placing = MutableStateFlow<Placing?>(start.place?.let(Placing::Opening))

  val books: Flow<PagingData<BookListItem>> = flow {
    if (start.place != null) session.state.first { it !is AuthState.Restoring }
    emitAll(session.bookSearches(privacy))
  }
    .withIndex()
    .flatMapLatest { (change, search) ->
      if (change > 0) startOver()
      val page = (_placing.value as? Placing.Opening)?.place?.page ?: FIRST_BOOKS_PAGE
      repository.list(BookSearch.searched(start.tags, search.ratingLocked), page)
    }
    .cachedIn(viewModelScope)

  fun opened(lastRow: String) {
    _placing.value = Placing.Opened(lastRow)
  }

  fun startOver() {
    _placing.value = null
  }
}

sealed interface SeriesState {
  data object Loading : SeriesState

  data class Loaded(val series: SeriesDto) : SeriesState

  data class Failed(val error: ApiError) : SeriesState
}

class BookSeriesViewModel(
  val id: String,
  private val repository: BooksRepository,
  session: AuthSession,
  privacy: PrivacySettings,
) : ViewModel() {
  val ratingLocked: StateFlow<Boolean> = session.booksRatingLocked(privacy, viewModelScope)

  private val _state = MutableStateFlow<SeriesState>(SeriesState.Loading)
  val state: StateFlow<SeriesState> = _state.asStateFlow()

  val shown = ScreenShown()

  private val retries = MutableStateFlow(0)

  init {
    viewModelScope.launch {
      combine(session.bookSearches(privacy), retries) { search, _ -> search }.collectLatest { search ->
        _state.value = SeriesState.Loading
        shown.await()
        _state.value = try {
          SeriesState.Loaded(repository.series(id, search.ratingLocked))
        } catch (e: ApiError) {
          SeriesState.Failed(e)
        }
      }
    }
  }

  fun retry() {
    retries.value++
  }
}
