package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.BooksPlace
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SessionId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

@Serializable
data class SavedTabs(
  val activeIndex: Int,
  val tabs: List<SavedTab>,
  val version: Int? = null,
  val session: String? = null,
  val faded: List<SavedFaded> = emptyList(),
  val returns: Map<String, String> = emptyMap(),
  val jumps: List<SavedJump> = emptyList(),
  val closed: List<SavedClosed> = emptyList(),
) {
  companion object {
    const val VERSION = 2
  }
}

@Serializable
data class SavedClosed(
  val at: Long,
  val members: List<SavedClosedMember>,
  val active: Int? = null,
  val cleared: Boolean? = null,
  val keptStay: Int? = null,
  val handedOver: SavedJump? = null,
)

@Serializable
data class SavedClosedMember(
  val index: Int,
  val routes: List<Route>,
  val id: String? = null,
  val block: String? = null,
  val addedIn: String? = null,
  val place: GridPlace? = null,
  val keptAt: Long? = null,
  val closedSource: List<String>? = null,
  val title: String? = null,
  val gridTouched: Boolean? = null,
  val mosaic: List<QueueThumb>? = null,
  val posts: Int? = null,
  val openedFrom: String? = null,
  val refines: List<String>? = null,
  val preview: SourcePreview? = null,
  val foundOn: FoundOn? = null,
  val wayBack: String? = null,
  val later: Boolean? = null,
)

@Serializable
data class SavedJump(val to: String, val from: String, val moved: Boolean = false, val step: String? = null)

@Serializable
data class SavedTab(
  val id: String,
  val routes: List<Route>,
  val block: String? = null,
  val place: GridPlace? = null,
  val kind: QueueKind? = null,
  val touched: Long? = null,
  val addedIn: String? = null,
  val keptAt: Long? = null,
  val closedSource: List<String>? = null,
  val title: String? = null,
  val mosaic: List<QueueThumb>? = null,
  val posts: Int? = null,
  val gridTouched: Boolean? = null,
  val openedFrom: String? = null,
  val refines: List<String>? = null,
  val preview: SourcePreview? = null,
  val foundOn: FoundOn? = null,
  val later: Boolean? = null,
  val booksPlace: BooksPlace? = null,
)

@Serializable
data class SavedFaded(val at: Long, val tabs: List<SavedTab>)

interface TabStateStore {
  fun load(): SavedTabs?

  fun save(tabs: SavedTabs)

  fun clear()

  fun clearBackups() = Unit

  object None : TabStateStore {
    override fun load(): SavedTabs? = null

    override fun save(tabs: SavedTabs) = Unit

    override fun clear() = Unit
  }
}

class FileTabStateStore(
  private val file: TextFile,
  private val backup: TextFile = InMemoryTextFile(),
  private val broken: TextFile = InMemoryTextFile(),
  private val clock: Clock = Clock.System,
) : TabStateStore {
  private var copy: Pair<TextFile, String>? = null

  override fun load(): SavedTabs? {
    val text = file.read() ?: return null
    if (text.isEmptyJsonObject()) return null
    val decoded = runCatching { json.decodeFromString(SavedTabs.serializer(), text) }.getOrNull()
    val saved = when (decoded?.version) {
      null -> decoded?.let { migrate(it, clock.now().epochSeconds).also { copy = backup to text } }
      SavedTabs.VERSION -> decoded
      else -> null
    }
    if (saved == null) moveAside(text)
    return saved
  }

  override fun save(tabs: SavedTabs) {
    flushCopy()
    file.writeJson(json, SavedTabs.serializer(), tabs.copy(version = SavedTabs.VERSION))
  }

  override fun clear() {
    flushCopy()
    file.write("{}")
  }

  private fun flushCopy() {
    copy?.let { (to, copied) -> to.write(copied) }
    copy = null
  }

  override fun clearBackups() {
    copy = null
    backup.delete()
    broken.delete()
  }

  private fun moveAside(text: String) {
    copy = broken to text
    runCatching { broken.write(text) }.onSuccess { copy = null }
  }

  companion object {
    private val json = Json { ignoreUnknownKeys = true }

    fun migrate(v1: SavedTabs, now: Long): SavedTabs = v1.copy(
      version = SavedTabs.VERSION,
      tabs = v1.tabs.map { tab ->
        val kind = queueKind(tab.routes.lastOrNull())
        tab.copy(
          kind = kind,
          touched = now,
          addedIn = SessionId.EARLIER.value,
          keptAt = now.takeIf { kind == QueueKind.KeptPost },
        )
      },
    )
  }
}

private fun String.isEmptyJsonObject(): Boolean {
  val first = indexOfFirst { !it.isWhitespace() }
  if (first < 0 || this[first] != '{') return false
  val last = indexOfLast { !it.isWhitespace() }
  return last > first && this[last] == '}' && (first + 1 until last).all { this[it].isWhitespace() }
}
