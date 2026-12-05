package dev.marzahn.sankaku.testing

import coil3.ImageLoader
import coil3.PlatformContext
import dev.marzahn.sankaku.ACCESSIBILITY_FILE
import dev.marzahn.sankaku.CACHE_DIR
import dev.marzahn.sankaku.DebugFlags
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.auth.TokenStorageStatus
import dev.marzahn.sankaku.auth.TokenStore
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.di.startSankakuKoin
import dev.marzahn.sankaku.di.storedFilesModule
import dev.marzahn.sankaku.features.post.DirectorySaveFolder
import dev.marzahn.sankaku.features.post.SaveFolder
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import okio.Path.Companion.toOkioPath
import org.koin.core.Koin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files

internal class TestKoin(
  private val engine: () -> HttpClientEngine = { MockEngine { respondError(HttpStatusCode.NotFound) } },
) {
  private var cache: File? = null
  private var started: Koin? = null

  internal val koin: Koin get() = checkNotNull(started) { "TestKoin is not started" }

  inline fun <reified T : Any> get(): T = koin.get()

  fun start() {
    val dir = Files.createTempDirectory("tessera-test").toFile()
    cache = dir
    val platform = module {
      single<TokenStore> { InMemoryTokenStore() }
      single { TokenStorageStatus.InMemory }
      single { DebugFlags() }
      single(CACHE_DIR) { dir.toOkioPath() }
      single { TextFiles { InMemoryTextFile() } }
      includes(storedFilesModule)
      single<TextFile>(ACCESSIBILITY_FILE) { InMemoryTextFile() }
      single<SaveFolder> { DirectorySaveFolder(dir, opener = {}) }
      single<PlatformContext> { PlatformContext.INSTANCE }
    }
    val fixtures = module {
      single<HttpClientEngine> { engine() }
      single<ImageLoader> { ImageLoader.Builder(PlatformContext.INSTANCE).build() }
    }
    started = startSankakuKoin(platform, overrides = listOf(fixtures)).koin
  }

  fun stop() {
    stopKoin()
    started = null
    cache?.deleteRecursively()
    cache = null
  }
}
