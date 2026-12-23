package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.data.GridSettings
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.FakeWindow
import dev.marzahn.sankaku.testing.ResumedLifecycle
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.composeWithoutUi
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.respondJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PreloadNeighboursTest {
  private val dispatcher = StandardTestDispatcher()
  private val asked = mutableListOf<String>()
  private val loading = mutableSetOf<String>()
  private var hanging = false
  private var at by mutableIntStateOf(1)

  private val loader = ImageLoader.Builder(PlatformContext.INSTANCE).components {
    add(
      Interceptor { chain ->
        val image = chain.request.data as PostImage
        load("${image.variant} ${image.postId}")
        ErrorResult(null, chain.request, IOException("no picture"))
      },
    )
  }.build()

  private val fixture = TestKoin(
    dispatcher = dispatcher,
    overrides = { single { RateLimiter(limits = emptyMap()) } },
  ) {
    mockEngine(dispatcher) { request ->
      val path = request.url.encodedPath
      if (path == "/v2/posts/keyset") {
        val search = request.url.parameters["tags"].orEmpty().split(' ').first { !it.startsWith("rating:") }
        load("page $search")
        val posts = (1..30).joinToString { square("$it") }
        respondJson("""{ "meta": { "next": "2", "prev": null }, "data": [$posts] }""")
      } else {
        respondJson(square(path.substringAfterLast('/')))
      }
    }
  }

  private suspend fun load(what: String) {
    asked += what
    if (!hanging) return
    loading += what
    try {
      awaitCancellation()
    } finally {
      loading -= what
    }
  }

  private fun square(id: String) =
    """{ "id": "$id", "md5": "m$id", "rating": "s", "status": "active", "file_type": "image/png",
      "width": 100, "height": 100, "preview_width": 100, "preview_height": 100,
      "sample_url": "https://v.example.test/$id.png" }"""

  private fun post(id: String) = TabState(TabId("t$id"), listOf(Route.Post(id, "m$id", emptyList())))

  private fun grid(tag: String) = TabState(TabId("g$tag"), listOf(Route.Grid(listOf(tag))))

  @BeforeTest
  fun start() {
    Dispatchers.setMain(dispatcher)
    fixture.start()
  }

  @AfterTest
  fun stop() {
    fixture.stop()
    Dispatchers.resetMain()
  }

  private suspend fun TestScope.queueOf(vararg items: TabState): CompositionWithoutUi {
    fixture.get<AuthSession>().restore()
    val window = FakeWindow(IntSize(1000, 1000))
    val lifecycle = ResumedLifecycle()
    return composeWithoutUi {
      CompositionLocalProvider(
        LocalWindowInfo provides window,
        LocalDensity provides Density(1f),
        LocalLifecycleOwner provides lifecycle,
      ) {
        PreloadNeighbours(
          items[at],
          listOfNotNull(items.getOrNull(at - 1), items.getOrNull(at + 1)),
          repository = fixture.get(),
          imageLoader = loader,
          session = fixture.get(),
          privacy = fixture.get(),
          grid = fixture.get(),
        )
      }
    }
  }

  private fun CompositionWithoutUi.moveOn() = change { at++ }

  @Test
  fun movingOnStopsWhatCanNoLongerBeLandedOnAndAsksForNothingTwice() = runTest(dispatcher) {
    hanging = true
    val queue = queueOf(grid("a"), post("1"), grid("b"), post("3"), grid("c"))
    assertEquals(setOf("page a", "page b"), loading)

    queue.moveOn()
    assertEquals(setOf("page b", "Preview 1", "Sample 1", "Preview 3", "Sample 3"), loading)

    queue.moveOn()
    assertEquals(setOf("page b", "Preview 3", "Sample 3", "page c"), loading)

    queue.moveOn()
    assertEquals(setOf("Preview 3", "Sample 3", "page c"), loading)
    assertEquals(asked.distinct(), asked)
  }

  @Test
  fun aGridNextDoorLoadsOnePageAndTheThumbnailsOfItsFirstScreen() = runTest(dispatcher) {
    fixture.get<GridSettings>().setCellWidth(240)

    queueOf(post("1"), post("2"), grid("scenery"))

    assertEquals(listOf("page scenery"), asked.filter { it.startsWith("page") })
    assertEquals((1..16).map { "Preview $it" }.toSet(), asked.filter { it.startsWith("Preview") }.toSet())
  }
}
