package dev.marzahn.sankaku.testing

import coil3.ImageLoader
import coil3.PlatformContext
import dev.marzahn.sankaku.ACCESSIBILITY_FILE
import dev.marzahn.sankaku.CACHE_DIR
import dev.marzahn.sankaku.DebugFlags
import dev.marzahn.sankaku.api.dto.UserSummary
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.auth.StoredTokens
import dev.marzahn.sankaku.auth.TokenStorageStatus
import dev.marzahn.sankaku.auth.TokenStore
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.di.appModules
import dev.marzahn.sankaku.di.storedFilesModule
import dev.marzahn.sankaku.features.post.DirectorySaveFolder
import dev.marzahn.sankaku.features.post.SaveFolder
import dev.marzahn.sankaku.log.CrashReports
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.tabs.TabStateStore
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestDispatcher
import okio.Path.Companion.toOkioPath
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.dsl.onClose
import java.io.File
import java.nio.file.Files
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

internal fun testTokens(): StoredTokens {
  val now = Clock.System.now()
  return StoredTokens(
    "access",
    "refresh",
    now + 7.days,
    now + 90.days,
    UserSummary(id = "42", name = "tester", avatarUrl = null),
  )
}

internal fun mockEngine(
  dispatcher: CoroutineDispatcher? = null,
  handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
): MockEngine = MockEngine(
  MockEngineConfig().apply {
    if (dispatcher != null) this.dispatcher = dispatcher
    addHandler(handler)
  },
)

internal enum class TestImages { Stub, Real }

internal class TestKoin(
  private val tokens: StoredTokens? = null,
  private val images: TestImages = TestImages.Stub,
  private val tabStateStore: TabStateStore? = null,
  private val dispatcher: TestDispatcher? = null,
  private val overrides: Module.() -> Unit = {},
  private val engine: () -> HttpClientEngine = { MockEngine { respondError(HttpStatusCode.NotFound) } },
) {
  private var cache: File? = null
  private var started: Koin? = null

  internal val koin: Koin get() = checkNotNull(started) { "TestKoin is not started" }

  inline fun <reified T : Any> get(): T = koin.get()

  fun start(
    tokens: StoredTokens? = this.tokens,
    images: TestImages = this.images,
    tabStateStore: TabStateStore? = this.tabStateStore,
    dispatcher: TestDispatcher? = this.dispatcher,
    overrides: Module.() -> Unit = this.overrides,
    engine: () -> HttpClientEngine = this.engine,
  ) {
    val dir = Files.createTempDirectory("tessera-test").toFile()
    cache = dir
    val platform = module {
      single<TokenStore> { InMemoryTokenStore(tokens) }
      single { TokenStorageStatus.InMemory }
      single { DebugFlags() }
      single { CrashReports(InMemoryTextFile()) }
      single(CACHE_DIR) { dir.toOkioPath() }
      single { TextFiles { InMemoryTextFile() } }
      includes(storedFilesModule)
      single<TextFile>(ACCESSIBILITY_FILE) { InMemoryTextFile() }
      single<SaveFolder> { DirectorySaveFolder(dir, opener = {}) }
      single<PlatformContext> { PlatformContext.INSTANCE }
    }
    val fixtures = module {
      single<HttpClientEngine> { engine() }
      if (images == TestImages.Stub) single<ImageLoader> { ImageLoader.Builder(PlatformContext.INSTANCE).build() }
      tabStateStore?.let { store -> single<TabStateStore> { store } }
      dispatcher?.let { testDispatcher ->
        single<CoroutineScope> { CoroutineScope(SupervisorJob() + testDispatcher) } onClose { it?.cancel() }
      }
      overrides()
    }
    val koin = startKoin {
      modules(appModules(platform, listOf(fixtures)))
    }.koin
    started = koin
    runBlocking { koin.get<SeenStore>().known.first { it } }
  }

  fun stop() {
    if (started != null) stopKoin()
    started = null
    cache?.deleteRecursively()
    cache = null
  }
}
