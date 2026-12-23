package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.ActiveTab
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabContent
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.AuthApi
import dev.marzahn.sankaku.api.PostsApi
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.api.createAuthClient
import dev.marzahn.sankaku.api.createMainClient
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PostStateStore
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.features.post.PostUiState
import dev.marzahn.sankaku.features.post.PostViewModel
import dev.marzahn.sankaku.log.RequestLog
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.shell.MarkShown
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Clock
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("queue")
class KeptPostEvictionTest {
  private class TrackedPostViewModel(val postId: String, private val onClear: (String) -> Unit) : ViewModel() {
    override fun onCleared() {
      onClear(postId)
    }
  }

  private class TrackedGridViewModel(val loadedPosts: List<String>, private val onClear: () -> Unit) : ViewModel() {
    override fun onCleared() {
      onClear()
    }
  }

  private inline fun <reified T : ViewModel> viewModelIn(
    owner: androidx.lifecycle.ViewModelStoreOwner,
    key: String,
    crossinline create: () -> T,
  ): T {
    val factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <VM : ViewModel> create(modelClass: KClass<VM>, extras: CreationExtras): VM = create() as VM
    }
    return ViewModelProvider.create(owner.viewModelStore, factory)[key, T::class]
  }

  @Test
  @Tag("heavy")
  fun openingThirtyKeptPostsEvictsOlderStoresAndDropsSaveableState() = runComposeUiTest {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    val registry = SaveableStateRegistry(null) { true }
    val clearedPosts = mutableListOf<String>()
    val evictedIds = mutableListOf<TabId>()
    val entryProvider: (NavKey) -> NavEntry<NavKey> = { key ->
      NavEntry(key) {
        val owner = checkNotNull(LocalViewModelStoreOwner.current)
        if (key is Route.Post) {
          viewModelIn(owner, "post-${key.id}") { TrackedPostViewModel(key.id) { clearedPosts += it } }
          rememberSaveable(key.id) { mutableIntStateOf(1) }
        }
      }
    }

    setContent {
      LaunchedEffect(tabs) { tabs.evicted.collect { evictedIds += it } }
      CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
        val open by tabs.tabs.collectAsState()
        val activeId by tabs.active.collectAsState()
        val active = open.first { it.id == activeId }
        TabContent(shown = true, open, tabs.evicted) { holder ->
          ActiveTab(active, tabs, navigator, holder, entryProvider)
        }
      }
    }

    val postTabs = (1..30).map { i ->
      runOnIdle { tabs.openLone(Route.Post("post-$i", md5 = "md5-$i", originTags = emptyList())) }
      waitForIdle()
      tabs.activeTab
    }

    val retained = postTabs.filter { it.hasShownState }
    assertEquals(TabsController.RECENT_POST_TABS, retained.size)
    assertFalse(postTabs.first().hasShownState)
    assertEquals(30 - TabsController.RECENT_POST_TABS, clearedPosts.size)
    assertTrue("post-1" in clearedPosts)
    assertEquals(30 - TabsController.RECENT_POST_TABS, evictedIds.size)
    assertTrue(postTabs.first().id in evictedIds)

    val savedKeys = savedStrings(runOnIdle { registry.performSave() })
    assertFalse(postTabs.first().id.value in savedKeys)
    assertTrue(postTabs.last().id.value in savedKeys)
  }

  @Test
  @Tag("heavy")
  fun steppingBackOntoAnEvictedKeptPostLoadsItAgainWhileSourcesKeepState() = runComposeUiTest {
    val scope = CoroutineScope(SupervisorJob())
    try {
      val json = headersOf(HttpHeaders.ContentType, "application/json")
      val engine = MockEngine { request ->
        val id = request.url.encodedPath.substringAfterLast('/')
        respond(
          """{ "id": "$id", "md5": "md5-$id", "rating": "s", "status": "active", "tags": [] }""",
          HttpStatusCode.OK,
          json,
        )
      }
      val clock = Clock.System
      val log = RequestLog(clock)
      val limiter = RateLimiter(limits = emptyMap())
      val connectivity = ConnectivityState()
      val session = AuthSession(
        AuthApi(createAuthClient(engine, log, limiter, connectivity), clock),
        InMemoryTokenStore(),
        clock,
      )
      val client = createMainClient(engine, log, limiter, connectivity, session)
      val store = PostStateStore()
      val repository = PostsRepository(PostsApi(client), store, session, scope)

      val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
      val navigator = TabsNavigator(tabs)
      val source = tabs.activeTab
      val sourceRoute = source.top as Route.Grid
      val place = GridPlace(post = "grid-post-42", cursor = "cursor-2", page = 2)
      var sourceCleared = false
      var shownPostState: PostUiState? = null
      var shownPostVm: PostViewModel? = null
      var shownGridVm: TrackedGridViewModel? = null
      var gridScroll: Int? = null
      var setGridScroll: (Int) -> Unit = {}

      val entryProvider: (NavKey) -> NavEntry<NavKey> = { key ->
        NavEntry(key) {
          val owner = checkNotNull(LocalViewModelStoreOwner.current)
          when (key) {
            is Route.Grid -> {
              shownGridVm = viewModelIn(owner, "grid") {
                TrackedGridViewModel(listOf("g1", "g2", "g3")) { sourceCleared = true }
              }
              val scroll = rememberSaveable { mutableIntStateOf(0) }
              gridScroll = scroll.intValue
              setGridScroll = { scroll.intValue = it }
            }
            is Route.Post -> {
              val vm = viewModelIn(owner, "post-${key.id}") { PostViewModel(key.id, repository, store, session) }
              val state by vm.state.collectAsState()
              MarkShown(vm.shown)
              shownPostVm = vm
              shownPostState = state
            }
            else -> Unit
          }
        }
      }

      setContent {
        val open by tabs.tabs.collectAsState()
        val activeId by tabs.active.collectAsState()
        val active = open.first { it.id == activeId }
        TabContent(shown = true, open, tabs.evicted) { holder ->
          ActiveTab(active, tabs, navigator, holder, entryProvider)
        }
      }

      waitForIdle()
      val originalGridVm = checkNotNull(shownGridVm)
      runOnIdle {
        setGridScroll(77)
        source.reportPlace(sourceRoute, place)
      }
      waitForIdle()

      var firstPostVm: PostViewModel? = null
      val postTabs = (1..20).map { i ->
        runOnIdle { tabs.openLone(Route.Post("post-$i", md5 = "md5-$i", originTags = emptyList())) }
        waitForIdle()
        if (i == 1) firstPostVm = shownPostVm
        tabs.activeTab
      }
      assertFalse(postTabs.first().hasShownState)
      assertFalse(sourceCleared)

      runOnIdle { tabs.activate(postTabs.first().id) }
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { (shownPostState as? PostUiState.Loaded)?.post?.id == "post-1" }
      assertEquals("post-1", (shownPostState as? PostUiState.Loaded)?.post?.id)
      assertNotSame(firstPostVm, shownPostVm)
      assertTrue(postTabs.first().hasShownState)

      runOnIdle { tabs.activate(source.id) }
      waitForIdle()
      assertFalse(sourceCleared)
      assertSame(originalGridVm, shownGridVm)
      assertEquals(listOf("g1", "g2", "g3"), shownGridVm.loadedPosts)
      assertEquals(77, gridScroll)
      assertEquals(place, source.place)
    } finally {
      scope.cancel()
    }
  }

  @Test
  @Tag("heavy")
  fun closingShownKeptPostsDoesNotShrinkRetainedWindow() = runComposeUiTest {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    val evictedIds = mutableListOf<TabId>()
    val entryProvider: (NavKey) -> NavEntry<NavKey> = { key ->
      NavEntry(key) {
        val owner = checkNotNull(LocalViewModelStoreOwner.current)
        if (key is Route.Post) viewModelIn(owner, "post-${key.id}") { TrackedPostViewModel(key.id) {} }
      }
    }

    setContent {
      LaunchedEffect(tabs) { tabs.evicted.collect { evictedIds += it } }
      val open by tabs.tabs.collectAsState()
      val activeId by tabs.active.collectAsState()
      val active = open.first { it.id == activeId }
      TabContent(shown = true, open, tabs.evicted) { holder ->
        ActiveTab(active, tabs, navigator, holder, entryProvider)
      }
    }

    val initial = (1..TabsController.RECENT_POST_TABS).map { i ->
      runOnIdle { tabs.openLone(Route.Post("post-$i", md5 = "md5-$i", originTags = emptyList())) }
      waitForIdle()
      tabs.activeTab
    }
    runOnIdle {
      tabs.close(initial[2].id)
      tabs.close(initial[3].id)
    }
    waitForIdle()

    repeat(2) { n ->
      runOnIdle { tabs.openLone(Route.Post("extra-$n", md5 = "md5-e-$n", originTags = emptyList())) }
      waitForIdle()
    }
    assertTrue(initial.first().hasShownState)
    assertEquals(emptyList(), evictedIds)

    runOnIdle { tabs.openLone(Route.Post("overflow", md5 = "md5-o", originTags = emptyList())) }
    waitForIdle()
    assertFalse(initial.first().hasShownState)
    assertEquals(listOf(initial.first().id), evictedIds)
  }

  @Test
  fun restoringFiveThousandTabsAllocatesNoViewModelStoresForUnshownTabs() {
    val saved = buildList {
      repeat(20) { s ->
        add(SavedTab("source-$s", listOf(Route.Grid(listOf("tag_$s"))), kind = QueueKind.Source))
      }
      repeat(5_000) { p ->
        add(
          SavedTab(
            id = "post-$p",
            routes = listOf(Route.Post("p-$p", md5 = "m-$p", originTags = emptyList())),
            block = "source-${p % 20}",
            kind = QueueKind.KeptPost,
            keptAt = 1_700_000_000L + p,
          ),
        )
      }
    }
    val store = object : TabStateStore {
      override fun load() = SavedTabs(activeIndex = 0, tabs = saved, version = SavedTabs.VERSION)
      override fun save(tabs: SavedTabs) = Unit
      override fun clear() = Unit
    }

    val tabs = TabsController(store)
    val all = tabs.tabs.value
    assertEquals(5_020, all.size)
    assertTrue(all.none { it.hasShownState })

    all.first().entryOwner("grid")
    assertTrue(all.first().hasShownState)
    assertTrue(all.drop(1).none { it.hasShownState })
  }

  @Test
  fun readingChromeCoveredDoesNotAllocateShownState() {
    val grid = Route.Grid(listOf("landscape"))
    val tab = TabState(TabId("tab-1"), listOf(grid))

    assertFalse(tab.chromeCovered)
    assertFalse(tab.hasShownState)

    tab.coverChrome(grid, covers = false)
    assertFalse(tab.hasShownState)

    tab.coverChrome(grid, covers = true)
    assertTrue(tab.chromeCovered)
    assertTrue(tab.hasShownState)

    tab.clear()
    assertFalse(tab.chromeCovered)
    assertFalse(tab.hasShownState)
  }

  private fun savedStrings(value: Any?): Set<String> = when (value) {
    is String -> setOf(value)
    is Map<*, *> -> value.keys.flatMap { savedStrings(it) }.toSet() + value.values.flatMap { savedStrings(it) }
    is Iterable<*> -> value.flatMap { savedStrings(it) }.toSet()
    else -> emptySet()
  }
}
