package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.data.SavedJson
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.WaitingSave
import dev.marzahn.sankaku.data.changeSaver
import dev.marzahn.sankaku.data.nullIfDamaged
import dev.marzahn.sankaku.data.type
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

data class KeptPost(val lowercaseTags: List<String>, val rating: String, val type: PostType?) {
  fun over(older: KeptPost?): KeptPost =
    if (older == null) {
      this
    } else {
      copy(lowercaseTags = lowercaseTags.ifEmpty { older.lowercaseTags }, type = type ?: older.type)
    }

  companion object {
    fun of(post: PostDto) = KeptPost(post.tagNames.map(String::lowercase), post.rating, post.type)
  }
}

class KeptPostStore(private val file: TextFile, scope: CoroutineScope) : WaitingSave {
  private val loading = CompletableDeferred<Unit>()

  private val _posts = MutableStateFlow(emptyMap<String, KeptPost>())

  val posts: StateFlow<Map<String, KeptPost>> = _posts.asStateFlow()

  @Volatile
  private var queuedPosts = emptyMap<String, KeptPost>()

  private val saver = changeSaver(scope, SAVE_DELAY, ::write)

  init {
    saver.start(::load)
  }

  override suspend fun saveNow() = saver.saveNow()

  suspend fun update(queued: Set<String>, reopenable: Set<String>, loaded: Map<String, KeptPost>) {
    loading.await()
    val before = _posts.value
    val known = buildMap {
      for (id in queued + reopenable) {
        val post = loaded[id]?.over(before[id]) ?: before[id] ?: continue
        put(id, post)
      }
    }
    _posts.value = known
    val nowQueued = known.filterKeys { it in queued }
    if (nowQueued == queuedPosts) return
    queuedPosts = nowQueued
    saver.changed()
  }

  private fun load() {
    try {
      val text = file.read() ?: return
      val saved = file.nullIfDamaged { SavedJson.decodeFromString<KeptPostsFile>(text).toPosts() }
      if (saved == null) saver.changed()
      queuedPosts = saved.orEmpty()
      _posts.value = queuedPosts
    } finally {
      loading.complete(Unit)
    }
  }

  private fun write() {
    val posts = queuedPosts
    if (posts.isEmpty()) {
      file.delete()
    } else {
      file.writeJson(SavedJson, serializer<KeptPostsFile>(), KeptPostsFile.of(posts))
    }
  }

  companion object {
    val SAVE_DELAY = 1.seconds
  }
}

@Serializable
private class KeptPostsFile(val tags: List<String> = emptyList(), val posts: List<KeptPostEntry> = emptyList()) {
  fun toPosts(): Map<String, KeptPost> =
    posts.associate { it.id to KeptPost(it.tags.map(tags::get), it.rating, it.type) }

  companion object {
    fun of(posts: Map<String, KeptPost>): KeptPostsFile {
      val tagIndices = LinkedHashMap<String, Int>()
      val entries = posts.map { (id, post) ->
        val tags = IntArray(post.lowercaseTags.size) { at ->
          tagIndices.getOrPut(post.lowercaseTags[at]) { tagIndices.size }
        }
        KeptPostEntry(id, post.rating, tags, post.type)
      }
      return KeptPostsFile(tagIndices.keys.toList(), entries)
    }
  }
}

@Serializable
private class KeptPostEntry(
  val id: String,
  val rating: String,
  val tags: IntArray = IntArray(0),
  val type: PostType? = null,
)
