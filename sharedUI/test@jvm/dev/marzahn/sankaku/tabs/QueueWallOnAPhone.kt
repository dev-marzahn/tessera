package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.AuthApi
import dev.marzahn.sankaku.api.PostsApi
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.api.createAuthClient
import dev.marzahn.sankaku.api.createMainClient
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PostStateStore
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.log.RequestLog
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.testing.ResumedLifecycle
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.UserGestures
import dev.marzahn.sankaku.ui.observeGestures
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest

internal class Phone(val fontScale: Float = 1f, val width: Int = 427, val height: Int = 900)

@OptIn(ExperimentalTestApi::class)
open class QueueWallOnAPhone {
  internal val tabs = TabsController()
  internal val privacy = PrivacySettings(InMemoryTextFile())
  private val seen = SeenStore(InMemoryTextFile())
  private val scope = CoroutineScope(SupervisorJob())
  internal val requests = AtomicInteger()
  internal val dismissals = AtomicInteger()
  internal val sorts = AtomicInteger()
  internal var filter by mutableStateOf(QueueFilter.All)
  private val gestures = UserGestures()
  internal val undo = ClosedTabUndo(tabs, gestures = gestures)
  internal val messages = Messages()
  internal val said = CopyOnWriteArrayList<String>()
  private val previews = previewsWithoutNetwork(scope, privacy, onRequest = { requests.incrementAndGet() })

  @AfterTest
  fun cancelTheScope() = scope.cancel()

  internal fun sourceWithPosts(search: String, posts: Int) {
    tabs.open(Route.Grid(listOf(search)), background = false)
    repeat(posts) { index ->
      val id = "$search-$index"
      val post = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")
      tabs.openInBlock(listOf(Route.Grid(listOf(search), at = id), post))
    }
  }

  internal fun onPhone(
    phone: Phone = Phone(),
    interacted: Boolean = true,
    controller: TabsController = tabs,
    lifecycle: LifecycleOwner = ResumedLifecycle(),
    test: ComposeUiTest.() -> Unit,
  ) =
    runDesktopComposeUiTest(phone.width, phone.height) {
      setContent {
        LaunchedEffect(messages) { messages.messages.collect { said += it.text } }
        SankakuTheme {
          CompositionLocalProvider(
            LocalDensity provides Density(1f, phone.fontScale),
            LocalLifecycleOwner provides lifecycle,
          ) {
            EndUndoAtNextAction(undo, controller)
            UndoHiddenWhile(true, undo)
            Box(Modifier.observeGestures(gestures)) {
              QueueWall(
                leaving = false,
                onDismiss = { dismissals.incrementAndGet() },
                interacted = interacted,
                onInteract = {},
                onListTop = {},
                onMenu = {},
                menuBadge = MenuBadge.None,
                filter = filter,
                onFilter = { filter = it },
                onSort = { sorts.incrementAndGet() },
                controller = controller,
                privacy = privacy,
                posts = TabPosts.None,
                previews = previews,
                seen = seen,
                clearViewed = ClearViewed(tabs, seen, ClearedUndo { undo.opened(it, Closing.Cleared) }),
                undo = undo,
                gestures = gestures,
              )
            }
          }
        }
      }
      waitForIdle()
      test()
    }

  internal fun ComposeUiTest.divider(title: String) = onNode(isHeading() and hasText(title))

  internal fun ComposeUiTest.closeByItsAction(description: String) {
    val hasHoldActions = SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)
    val tile = onNode(hasContentDescription(description, substring = true) and hasHoldActions).fetchSemanticsNode()
    val actions = tile.config[SemanticsActions.CustomActions]
    runOnIdle { actions.single { it.label == "Close" }.action() }
    waitForIdle()
  }

  internal fun ComposeUiTest.searchFor(text: String) {
    onNodeWithContentDescription("Find in queue").performClick()
    onNodeWithText("Find by title or tag").performTextInput(text)
    waitForIdle()
  }
}

internal fun previewsWithoutNetwork(
  scope: CoroutineScope,
  privacy: PrivacySettings,
  onRequest: () -> Unit = {},
): SourcePreviews {
  val engine = MockEngine {
    onRequest()
    respondError(HttpStatusCode.InternalServerError)
  }
  val log = RequestLog()
  val limiter = RateLimiter(limits = emptyMap())
  val connectivity = ConnectivityState()
  val session = AuthSession(AuthApi(createAuthClient(engine, log, limiter, connectivity)), InMemoryTokenStore())
  runBlocking { session.restore() }
  val posts = PostsApi(createMainClient(engine, log, limiter, connectivity, session))
  return SourcePreviews(PostsRepository(posts, PostStateStore(), session, scope), session, privacy)
}
