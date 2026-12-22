package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.CACHE_DIR
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.auth.TokenStorageStatus
import dev.marzahn.sankaku.auth.TokenStore
import dev.marzahn.sankaku.data.FirstLaunch
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.di.IMAGE_CACHE_FOLDER
import dev.marzahn.sankaku.features.post.SaveFolder
import io.ktor.client.engine.HttpClientEngine
import okio.Path
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

private const val CACHE_FOLDER = "cache"

internal fun imageCacheIn(cacheHome: File): File = cacheHome.resolve(CACHE_FOLDER).resolve(IMAGE_CACHE_FOLDER)

internal fun demoModule(
  scratch: Path,
  textFiles: TextFiles = MemoryTextFiles(),
  seedMedia: SeedMedia = SeedMedia.Bundled,
  cacheHome: Path = scratch,
): Module = module {
  single { DemoMedia(scratch / "media", seedMedia) }
  single { DemoSankaku(get()) }
  single<HttpClientEngine> { get<DemoSankaku>().engine }
  single<TokenStore> { InMemoryTokenStore() }
  single { TokenStorageStatus.InMemory }
  single<TextFiles> { textFiles }
  single { FirstLaunch(InMemoryTextFile()).apply { accept() } }
  single<SaveFolder> { MemorySaveFolder() }
  single(CACHE_DIR) { cacheHome / CACHE_FOLDER }
}
