package dev.marzahn.sankaku.features.grid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.CachePolicy
import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.api.Feed
import kotlinx.coroutines.flow.drop
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.FeedMarks
import dev.marzahn.sankaku.queue.FeedMarksStore
import dev.marzahn.sankaku.queue.FeedPost
import dev.marzahn.sankaku.queue.FeedReading
import dev.marzahn.sankaku.queue.FeedVisit
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.data.FollowChanges
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.GridStart
import dev.marzahn.sankaku.data.PageCursor
import dev.marzahn.sankaku.data.TopPage
import dev.marzahn.sankaku.shell.ScreenShown
import dev.marzahn.sankaku.tabs.PreviewPage
import dev.marzahn.sankaku.tabs.SourcePreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import dev.marzahn.sankaku.data.PostOverride
import dev.marzahn.sankaku.data.PostStateStore
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.data.SearchTags
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.data.TagsRepository
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.images.postImageRequest
import dev.marzahn.sankaku.features.post.keptSampleRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

fun ratingLocked(signedIn: Boolean, safeOnly: Boolean): Boolean = !signedIn || safeOnly

fun searchedTags(tags: List<String>, signedIn: Boolean, safeOnly: Boolean): List<String> =
  SearchTags.filtersFirst(if (ratingLocked(signedIn, safeOnly)) withoutRating(tags) + Rating.G.tag else tags)

fun withoutRating(tags: List<String>): List<String> = tags.filterNot(Rating::isRatingTag)

sealed interface PlaceLookup {
  data object Looking : PlaceLookup

  data class Unreachable(val error: ApiError) : PlaceLookup

  data class Found(val post: String, val jump: Boolean = false, val firstPost: String? = null) : PlaceLookup

  data object GivenUp : PlaceLookup
}

private data class ContextRead(val value: String?, val followsTaken: Int)

private data class Search(val signedIn: Boolean, val tags: List<String>, val followsTaken: Int)

private val CONTEXT_WAIT = 3.seconds

private val ApiError.keepsPlacePending: Boolean
  get() = this is ApiError.Network || this is ApiError.RateLimited || this is ApiError.Unauthorized

@OptIn(ExperimentalCoroutinesApi::class)
class GridViewModel(
  val tags: List<String>,
  savedPlace: GridPlace?,
  private val repository: PostsRepository,
  private val session: AuthSession,
  store: PostStateStore,
  private val imageLoader: ImageLoader,
  private val context: PlatformContext,
  private val privacy: PrivacySettings,
  private val knownTags: TagsRepository,
  private val marksStore: FeedMarksStore = FeedMarksStore(InMemoryTextFile()),
  private val clock: Clock = Clock.System,
  private val followedTagIds: suspend () -> List<String>? = { null },
  private val followChanges: FollowChanges,
) : ViewModel() {
  val shown = ScreenShown()

  val feed: Feed? = withoutRating(tags).singleOrNull()?.let(Feed::of)

  @Volatile
  private var firstPageFollowsTaken: Int? = null

  private val followsTaken: Flow<Int> =
    if (Feed.Following.isIn(tags)) {
      shown.steadyWhileShown(followChanges.taken, beforeShowing = followChanges::awaitSent)
        .distinctUntilChanged { started, taken -> taken == started || reloadedWith(taken) }
    } else {
      flowOf(0)
    }

  private val search: Flow<Search> =
    combine(session.isSignedIn, privacy.gOnly) { signedIn, gOnly -> signedIn to searchedTags(tags, signedIn, gOnly) }
      .distinctUntilChanged()
      .flatMapLatest { (signedIn, searched) -> followsTaken.map { Search(signedIn, searched, it) } }

  private val place = savedPlace?.takeUnless { feed != null && marksStore.expired(feed) }

  val startPlace: GridPlace? get() = place.takeIf { feed == null }

  private var visit: FeedVisit? = feed?.let { FeedVisit(it, marksStore.get(it), clock.now()) }

  private val _marks = MutableStateFlow(visit?.shown)

  val marks: StateFlow<FeedMarks?> = _marks.asStateFlow()

  private val contextRead = MutableStateFlow<ContextRead?>(null)

  val feedContext: StateFlow<String?> = contextRead.map { it?.value }
    .stateIn(viewModelScope, SharingStarted.Eagerly, null)

  private val contextReads = MutableStateFlow(0)

  private val jump = MutableStateFlow<Pair<GridPlace, Int>?>(null)
  private val shared = MutableSharedFlow<PagingData<PostDto>>(replay = 1)

  val posts: SharedFlow<PagingData<PostDto>> = shared.asSharedFlow()

  private val locked = MutableStateFlow(false)

  val signedOutNotice: StateFlow<Boolean> = combine(session.isSignedIn, locked) { signedIn, hidden ->
    !signedIn && hidden
  }
    .stateIn(viewModelScope, SharingStarted.Eagerly, false)

  private val _lookup = MutableStateFlow<PlaceLookup?>(if (place != null) PlaceLookup.Looking else null)

  val lookup: StateFlow<PlaceLookup?> = _lookup.asStateFlow()

  private val retries = Channel<Unit>(Channel.CONFLATED)
  private var lookupJob: Job? = null

  private val pagerRun = MutableStateFlow<Int?>(0)

  private var start: GridStart? = null
  private var startFor: List<String>? = null

  private val _midway = MutableStateFlow(false)

  val midway: StateFlow<Boolean> = _midway.asStateFlow()

  private val cursors = MutableStateFlow<Map<String, PageCursor>>(emptyMap())

  private var givenUpSaid = false

  private val topLock = Any()
  private var pagers = 0
  private var topPager = 0
  private var topList = 0
  private val topPages = mutableMapOf<Int, PreviewPage>()
  private val _preview = MutableStateFlow<SourcePreview?>(null)

  val preview: StateFlow<SourcePreview?> = _preview.asStateFlow()

  val overrides: StateFlow<Map<String, PostOverride>> = store.overrides

  init {
    restartOnClear()
    readContext()
    viewModelScope.launch { session.isSignedIn.drop(1).collect { locked.value = false } }
    if (place == null) {
      repository.cachedFirstPage(searchTags())?.let { page ->
        val shown = page.filterNot { it.redirectToSignup }
        if (shown.size < page.size) locked.value = true
        if (shown.isNotEmpty()) shared.tryEmit(PagingData.from(shown))
      }
    }
    viewModelScope.launch(Dispatchers.Main) {
      if (place != null) {
        session.state.first { it !is AuthState.Restoring }
        startLookup(place).join()
      }
      combine(search, pagerRun, ::Pair)
        .flatMapLatest { (search, run) ->
          if (run == null) flowOf(PagingData.empty()) else postsOf(search.tags)
        }
        .cachedIn(viewModelScope)
        .collect { shared.emit(it) }
    }
  }

  private fun postsOf(searched: List<String>): Flow<PagingData<PostDto>> = jump
    .flatMapLatest { to -> postsFrom(searched, if (to != null) jumpStart(searched, to.first) else takeStart(searched)) }
    .onStart { if (jump.value != null) emit(PagingData.empty()) }

  private fun takeStart(searched: List<String>): GridStart? {
    val from = start?.takeIf { searched == startFor }
    _midway.value = from?.midway == true
    if (from == null) placeMissed()
    start = null
    return from
  }

  private fun postsFrom(searched: List<String>, from: GridStart?): Flow<PagingData<PostDto>> {
    var found = (_lookup.value as? PlaceLookup.Found)?.takeIf { from != null }
    val pager = synchronized(topLock) { ++pagers }
    return repository.posts(
      searched,
      from,
      onPage = ::onPage,
      onLocked = { locked.value = true },
      onTopPage = { onTopPage(searched, pager, it) },
    ) { cursor, posts ->
      onLoaded(cursor, posts)
      found?.let { place ->
        found = null
        viewModelScope.launch(Dispatchers.Main) {
          when {
            _lookup.value != place -> Unit
            posts.none { it.id == place.post } -> placeMissed()
            else -> _lookup.value = place.copy(firstPost = posts.first().id)
          }
        }
      }
    }
  }

  fun cursorOf(postId: String): PageCursor? = cursors.value[postId]

  private fun startLookup(place: GridPlace, pastCache: Boolean = false): Job {
    _lookup.value = PlaceLookup.Looking
    return viewModelScope.launch(Dispatchers.Main) {
      if (pastCache) repository.forgetPages(searchTags())
      while (true) {
        _lookup.value = PlaceLookup.Looking
        try {
          return@launch shown.restartUntilDone { lookUp(place) }
        } catch (e: ApiError) {
          retries.tryReceive()
          _lookup.value = PlaceLookup.Unreachable(e)
          retries.receive()
        }
      }
    }.also { lookupJob = it }
  }

  private suspend fun lookUp(place: GridPlace) {
    val searched = searchTags()
    val found = try {
      if (newPostsAbove(searched)) {
        _lookup.value = null
        return
      }
      repository.locate(searched, place)
    } catch (e: ApiError) {
      if (e.keepsPlacePending) throw e
      null
    }
    start = found
    startFor = searched
    _midway.value = found?.midway == true
    if (found != null) _lookup.value = PlaceLookup.Found(place.post) else setGivenUp()
  }

  fun retryPlace() {
    val place = place ?: return
    when (_lookup.value) {
      is PlaceLookup.Unreachable -> {
        _lookup.value = PlaceLookup.Looking
        retries.trySend(Unit)
      }
      PlaceLookup.GivenUp -> {
        val run = pagerRun.value ?: 0
        pagerRun.value = null
        val job = startLookup(place, pastCache = true)
        viewModelScope.launch(Dispatchers.Main) {
          try {
            job.join()
          } finally {
            pagerRun.value = run + 1
          }
        }
      }
      else -> Unit
    }
  }

  fun retryPlaceWhenBack(): Boolean {
    val pending = _lookup.value as? PlaceLookup.Unreachable ?: return false
    if (pending.error is ApiError.Network) retryPlace()
    return true
  }

  fun placeShown() {
    _lookup.value = null
  }

  fun placeMissed() {
    val found = _lookup.value as? PlaceLookup.Found ?: return
    if (found.jump) _lookup.value = null else setGivenUp()
  }

  private fun setGivenUp() {
    givenUpSaid = false
    _lookup.value = PlaceLookup.GivenUp
  }

  fun sayGivenUp(): Boolean {
    if (givenUpSaid) return false
    givenUpSaid = true
    return true
  }

  fun toTop() {
    _midway.value = false
    cursors.value = emptyMap()
    lookupJob?.cancel()
    start = null
    _lookup.value = null
    jump.value = null
    val feed = feed ?: return
    startVisit(feed, visit?.marks ?: marksStore.get(feed))
    contextReads.update { it + 1 }
  }

  private fun startVisit(feed: Feed, marks: FeedMarks?) {
    val started = FeedVisit(feed, marks, clock.now(), contextRead.value?.value)
    visit = started
    _marks.value = started.shown
  }

  private fun readContext() {
    if (feed != Feed.Following) return
    viewModelScope.launch {
      session.state.first { it !is AuthState.Restoring }
      search.collectLatest { search ->
        setContext(null)
        contextReads.collectLatest {
          setContext(shown.restartUntilDone { contextOf(search.tags) })
        }
      }
    }
  }

  private suspend fun contextOf(searched: List<String>): ContextRead {
    followChanges.awaitSent()
    val taken = followChanges.taken.value
    return ContextRead(followedTagIds()?.let { ids -> FeedReading.context(searched, ids) }, taken)
  }

  private fun reloadedWith(taken: Int): Boolean =
    firstPageFollowsTaken == taken && (feed != Feed.Following || contextRead.value?.followsTaken == taken)

  private fun setContext(read: ContextRead?) {
    visit?.context = read?.value
    contextRead.value = read
  }

  private suspend fun newPostsAbove(searched: List<String>): Boolean {
    if (feed != Feed.Following) return false
    val marks = _marks.value ?: return false
    val page = repository.gridStart(searched)
    val first = page.firstOrNull() ?: return false
    if (first.id != marks.top.post && (first.createdAt?.epochSeconds ?: 0) > marks.top.time) return true
    return FeedReading.late(
      Feed.Following,
      feedPostsOf(page) { null },
      atTop = true,
      marks,
      withTimeoutOrNull(CONTEXT_WAIT) { contextRead.filterNotNull().first().value },
    ).isNotEmpty()
  }

  private suspend fun jumpStart(searched: List<String>, to: GridPlace): GridStart? {
    _lookup.value = PlaceLookup.Looking
    val located = try {
      shown.restartUntilDone { repository.locate(searched, to) }
    } catch (e: ApiError) {
      null
    }
    _midway.value = located?.midway == true
    _lookup.value = located?.let { PlaceLookup.Found(to.post, jump = true) }
    return located
  }

  fun reach(posts: List<FeedPost>, first: Int, last: Int) =
    save { it.reach(posts, atTop = !_midway.value, first, last) }

  fun continueFromGap() {
    val stop = _marks.value?.gap?.stop ?: return
    jump.value = stop.place to ((jump.value?.second ?: 0) + 1)
  }

  fun offerShown() = save { it.offerShown() }

  fun keepGap() = save { it.keep() }

  fun letGapGo() = save { it.letGo() }

  private fun save(change: (FeedVisit) -> Unit) {
    val feed = feed ?: return
    val visit = visit ?: return
    change(visit)
    _marks.value = visit.shown
    visit.marks?.let { marksStore.set(feed, it) }
  }

  private fun restartOnClear() {
    val feed = feed ?: return
    viewModelScope.launch {
      marksStore.clears.drop(1).collect { startVisit(feed, marks = null) }
    }
  }

  private fun onLoaded(cursor: PageCursor, posts: List<PostDto>) {
    cursors.update { known -> known + posts.associate { it.id to cursor } }
  }

  private fun onTopPage(searched: List<String>, pager: Int, page: TopPage) = synchronized(topLock) {
    val newer = compareValuesBy(pager to page.list, topPager to topList, { it.first }, { it.second })
    if (newer < 0) return@synchronized
    if (page.isFirst) firstPageFollowsTaken = page.followsTaken
    if (newer > 0) {
      topPager = pager
      topList = page.list
      topPages.clear()
    }
    topPages[page.cursor.number] = PreviewPage.of(page.posts, searched, page.more)
    if (1 !in topPages) return@synchronized
    SourcePreview.ofPages(topPages.entries.sortedBy { it.key }.map { it.value }, searched)?.let { _preview.value = it }
  }

  suspend fun forgetPages() = repository.forgetPages(searchTags())

  private fun searchTags() = searchedTags(tags, session.isSignedIn.value, privacy.gOnly.value)

  private fun onPage(posts: List<PostDto>) {
    viewModelScope.launch { knownTags.learnFromPosts(posts.flatMap { it.tags }) }
    prefetchPreviews(posts)
  }

  fun prefetchKept(post: PostDto) {
    keptSampleRequest(context, post)?.let(imageLoader::enqueue)
  }

  private fun prefetchPreviews(posts: List<PostDto>) {
    posts.filterNot { it.redirectToSignup }.forEach { post ->
      imageLoader.enqueue(
        postImageRequest(context, PostImage.of(post, Variant.Preview)) { memoryCachePolicy(CachePolicy.DISABLED) },
      )
    }
  }
}
