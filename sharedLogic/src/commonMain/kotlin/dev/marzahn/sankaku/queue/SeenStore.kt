package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.data.HashedPost
import dev.marzahn.sankaku.data.PreviewHash
import dev.marzahn.sankaku.data.TextFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeEncoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.encodeCollection
import kotlinx.serialization.encoding.encodeStructure
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

data class SeenPost(val id: String, val md5: String?, val at: Instant)

class SeenStore(
  private val file: TextFile,
  private val clock: Clock = Clock.System,
  private val scope: CoroutineScope? = null,
  private val limit: Int = LIMIT,
  private val onClear: () -> Unit = {},
  private val io: CoroutineDispatcher = Dispatchers.IO,
) {
  private val lock = Any()
  private val byId = LinkedHashMap<String, SeenPost>()
  private val pictures = LinkedHashMap<String, HashedPost>()
  private val md5Index: Md5Index
  private var pruned: Instant? = null
  private var mutation = 0

  private val flushes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

  private val _revision = MutableStateFlow(0)

  val revision: StateFlow<Int> get() = _revision

  init {
    val saved = file.read()?.let { text ->
      runCatching { json.decodeFromString(SeenFile.serializer(), text) }.getOrNull()
    }
    saved?.posts.orEmpty().sortedBy { it.at }.forEach { entry ->
      byId.remove(entry.id)
      byId[entry.id] = SeenPost(entry.id, entry.md5, Instant.fromEpochSeconds(entry.at))
    }
    while (byId.size > limit) evictOldestPost()
    saved?.pictures.orEmpty().forEach { entry ->
      val hash = PreviewHash.decode(entry.hash) ?: return@forEach
      pictures.remove(entry.id)
      pictures[entry.id] = HashedPost(entry.id, hash, entry.parentId, entry.created?.let(Instant::fromEpochSeconds))
    }
    trimPictures()
    pruned = saved?.pruned?.let(Instant::fromEpochSeconds)
    val prunedNow = prune()
    md5Index = Md5Index(byId.size)
    byId.values.forEach(md5Index::add)
    if (prunedNow) write(snapshotLocked())
    startSaving()
  }

  val size: Int get() = synchronized(lock) { byId.size }

  val posts: List<SeenPost> get() = synchronized(lock) { byId.values.toList() }

  fun record(postId: String, md5: String?) {
    val now = clock.now()
    mutate {
      val known = byId.remove(postId)
      if (known != null) md5Index.remove(known)
      val entry = SeenPost(postId, md5 ?: known?.md5, now)
      byId[postId] = entry
      md5Index.add(entry)
      while (byId.size > limit) md5Index.remove(evictOldestPost())
      true
    }
  }

  fun recordPicture(post: HashedPost) {
    mutate {
      if (pictures[post.id] == post) {
        false
      } else {
        pictures.remove(post.id)
        pictures[post.id] = post
        trimPictures()
        true
      }
    }
  }

  fun picture(postId: String): HashedPost? = synchronized(lock) { pictures[postId] }

  fun isSeen(postId: String, md5: String? = null): Boolean = lastSeen(postId, md5) != null

  fun lastSeen(postId: String, md5: String? = null): Instant? = synchronized(lock) {
    latestOf(byId[postId]?.at, md5?.let(md5Index::get))
  }

  fun seenSince(postId: String, md5: String?, keptAt: Instant): Boolean =
    lastSeen(postId, md5)?.let { it > keptAt } == true

  fun countSeenSince(from: Instant): Int = synchronized(lock) {
    byId.values.count { it.at >= from && !it.id.startsWith(BOOK_PREFIX) }
  }

  private fun prune(): Boolean {
    val now = clock.now()
    val last = pruned
    if (last != null && now - last < PRUNE_EVERY) return false
    val cutoff = now - KEPT_FOR
    val iterator = byId.entries.iterator()
    while (iterator.hasNext()) {
      if (iterator.next().value.at < cutoff) iterator.remove()
    }
    pruned = now
    return true
  }

  fun clear() {
    mutate(flush = true) {
      byId.clear()
      md5Index.clear()
      pictures.clear()
      true
    }
    runCatching(onClear)
  }

  fun clearOnSignOut(session: AuthSession, scope: CoroutineScope) {
    scope.launch {
      var signedIn: Boolean? = null
      session.state.collect { state ->
        if (state is AuthState.Restoring) return@collect
        val now = state is AuthState.SignedIn
        val expired = state is AuthState.SignedOut && state.reason == AuthState.SignedOut.Reason.Expired
        if ((signedIn == true && !now) || (signedIn == null && expired)) clear()
        signedIn = now
      }
    }
  }

  private inline fun mutate(flush: Boolean = false, block: () -> Boolean) {
    var changed = false
    val snapshot = synchronized(lock) {
      changed = block()
      if (!changed) {
        null
      } else {
        ++mutation
        if (scope == null) snapshotLocked() else null
      }
    }
    if (!changed) return
    _revision.update { it + 1 }
    when {
      snapshot != null -> write(snapshot)
      flush -> flushes.tryEmit(Unit)
    }
  }

  @OptIn(FlowPreview::class)
  private fun startSaving() {
    val scope = scope ?: return
    scope.launch(io) {
      var savedMutation = 0
      merge(_revision.filter { it > 0 }.debounce(SAVE_DELAY), flushes).collect {
        val snapshot = synchronized(lock) {
          if (mutation == savedMutation) null else snapshotLocked()
        } ?: return@collect
        if (write(snapshot)) savedMutation = snapshot.mutation
      }
    }
  }

  private fun snapshotLocked(): WriteSnapshot =
    WriteSnapshot(mutation, pruned, ArrayList(byId.values), ArrayList(pictures.values))

  private fun write(snapshot: WriteSnapshot): Boolean =
    runCatching { file.writeJson(json, snapshotSerializer, snapshot) }.isSuccess

  private fun trimPictures() {
    while (pictures.size > PICTURES_LIMIT) {
      val iterator = pictures.entries.iterator()
      iterator.next()
      iterator.remove()
    }
  }

  private fun evictOldestPost(): SeenPost {
    val iterator = byId.entries.iterator()
    val oldest = iterator.next().value
    iterator.remove()
    return oldest
  }

  private fun latestOf(a: Instant?, b: Instant?): Instant? =
    if (a == null) b else if (b == null) a else maxOf(a, b)

  private class StructureSerializer<T>(
    override val descriptor: SerialDescriptor,
    private val write: CompositeEncoder.(SerialDescriptor, T) -> Unit,
  ) : SerializationStrategy<T> {
    override fun serialize(encoder: Encoder, value: T) {
      encoder.encodeStructure(descriptor) { write(descriptor, value) }
    }
  }

  private class ListStrategy<T>(
    override val descriptor: SerialDescriptor,
    private val element: SerializationStrategy<T>,
  ) : SerializationStrategy<List<T>> {
    override fun serialize(encoder: Encoder, value: List<T>) {
      encoder.encodeCollection(descriptor, value.size) {
        for (i in value.indices) {
          encodeSerializableElement(descriptor, i, element, value[i])
        }
      }
    }
  }

  private class WriteSnapshot(
    val mutation: Int,
    val pruned: Instant?,
    val posts: List<SeenPost>,
    val pictures: List<HashedPost>,
  )

  private class Md5Index(initialPosts: Int) {
    private val holders = HashMap<String, MutableList<SeenPost>>(initialPosts * 4 / 3 + 1)

    operator fun get(md5: String): Instant? = holders[md5.lowercase()]?.maxOf { it.at }

    fun add(post: SeenPost) {
      val key = post.md5?.lowercase() ?: return
      holders.getOrPut(key) { ArrayList(1) }.add(post)
    }

    fun remove(post: SeenPost) {
      val key = post.md5?.lowercase() ?: return
      val group = checkNotNull(holders[key]) { "md5 index out of sync" }
      check(group.removeAll { it.id == post.id }) { "md5 index out of sync" }
      if (group.isEmpty()) holders.remove(key)
    }

    fun clear() {
      holders.clear()
    }
  }

  companion object {
    const val LIMIT: Int = 50_000

    val KEPT_FOR: Duration = 90.days

    val PRUNE_EVERY: Duration = 1.days

    val SAVE_DELAY: Duration = 2.seconds

    const val PICTURES_LIMIT: Int = 5_000

    private const val VERSION = 1

    private const val BOOK_PREFIX = "book:"

    private val json = Json { ignoreUnknownKeys = true }

    private val seenFileDescriptor = SeenFile.serializer().descriptor

    private val seenPostSerializer = StructureSerializer<SeenPost>(SeenEntry.serializer().descriptor) { d, post ->
      encodeStringElement(d, 0, post.id)
      if (post.md5 != null) encodeStringElement(d, 1, post.md5)
      encodeLongElement(d, 2, post.at.epochSeconds)
    }

    private val hashedPostSerializer = StructureSerializer<HashedPost>(PictureEntry.serializer().descriptor) { d, pic ->
      encodeStringElement(d, 0, pic.id)
      encodeStringElement(d, 1, pic.hash.encode())
      if (pic.parentId != null) encodeStringElement(d, 2, pic.parentId)
      if (pic.created != null) encodeLongElement(d, 3, pic.created.epochSeconds)
    }

    private val postsSerializer = ListStrategy(seenFileDescriptor.getElementDescriptor(2), seenPostSerializer)

    private val picturesSerializer = ListStrategy(seenFileDescriptor.getElementDescriptor(3), hashedPostSerializer)

    private val snapshotSerializer = StructureSerializer<WriteSnapshot>(seenFileDescriptor) { d, snapshot ->
      encodeIntElement(d, 0, VERSION)
      if (snapshot.pruned != null) encodeLongElement(d, 1, snapshot.pruned.epochSeconds)
      if (snapshot.posts.isNotEmpty()) encodeSerializableElement(d, 2, postsSerializer, snapshot.posts)
      if (snapshot.pictures.isNotEmpty()) encodeSerializableElement(d, 3, picturesSerializer, snapshot.pictures)
    }
  }
}

@Serializable
private data class SeenFile(
  val version: Int,
  val pruned: Long? = null,
  val posts: List<SeenEntry> = emptyList(),
  val pictures: List<PictureEntry> = emptyList(),
)

@Serializable
private data class PictureEntry(
  @SerialName("i") val id: String,
  @SerialName("h") val hash: String,
  @SerialName("p") val parentId: String? = null,
  @SerialName("c") val created: Long? = null,
)

@Serializable
private data class SeenEntry(
  @SerialName("i") val id: String,
  @SerialName("m") val md5: String? = null,
  @SerialName("t") val at: Long,
)
