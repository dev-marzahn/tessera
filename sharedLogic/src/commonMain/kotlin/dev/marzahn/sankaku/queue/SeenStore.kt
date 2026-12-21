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
  private val entries: SeenPosts
  private val pictures = LinkedHashMap<String, HashedPost>()
  private var pruned: Instant? = null
  private var mutation = 0

  private val flushes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

  private val _revision = MutableStateFlow(0)

  val revision: StateFlow<Int> get() = _revision

  init {
    val saved = file.read()?.let { text ->
      runCatching { json.decodeFromString(SeenFile.serializer(), text) }.getOrNull()
    }
    val savedPosts = saved?.posts.orEmpty()
    entries = SeenPosts(limit, minOf(savedPosts.size, limit))
    savedPosts.sortedBy { it.at }.forEach { entry ->
      entries.load(entry.id, entry.md5, toEpochNanos(Instant.fromEpochSeconds(entry.at)))
    }
    saved?.pictures.orEmpty().forEach { entry ->
      val hash = PreviewHash.decode(entry.hash) ?: return@forEach
      pictures.remove(entry.id)
      pictures[entry.id] = HashedPost(entry.id, hash, entry.parentId, entry.created?.let(Instant::fromEpochSeconds))
    }
    trimPictures()
    pruned = saved?.pruned?.let(Instant::fromEpochSeconds)
    val prunedNow = prune()
    if (prunedNow) write(snapshotLocked())
    startSaving()
  }

  val size: Int get() = synchronized(lock) { entries.size }

  val posts: List<SeenPost> get() = synchronized(lock) { entries.toList() }

  fun record(postId: String, md5: String?) {
    val nowNanos = toEpochNanos(clock.now())
    mutate {
      entries.record(postId, md5, nowNanos)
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

  fun isSeen(postId: String, md5: String? = null): Boolean = synchronized(lock) {
    entries.lastSeenNanos(postId, md5) != SeenPosts.NO_TIME
  }

  fun lastSeen(postId: String, md5: String? = null): Instant? = synchronized(lock) {
    val atNanos = entries.lastSeenNanos(postId, md5)
    if (atNanos == SeenPosts.NO_TIME) null else fromEpochNanos(atNanos)
  }

  fun seenSince(postId: String, md5: String?, keptAt: Instant): Boolean =
    lastSeen(postId, md5)?.let { it > keptAt } == true

  fun countSeenSince(from: Instant): Int = synchronized(lock) {
    entries.countSince(toEpochNanos(from), BOOK_PREFIX)
  }

  private fun prune(): Boolean {
    val now = clock.now()
    val last = pruned
    if (last != null && now - last < PRUNE_EVERY) return false
    entries.pruneBefore(toEpochNanos(now - KEPT_FOR))
    pruned = now
    return true
  }

  fun clear() {
    mutate(flush = true) {
      entries.clear()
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
    WriteSnapshot(mutation, pruned, entries.snapshot(), ArrayList(pictures.values))

  private fun write(snapshot: WriteSnapshot): Boolean =
    runCatching { file.writeJson(json, snapshotSerializer, snapshot) }.isSuccess

  private fun trimPictures() {
    while (pictures.size > PICTURES_LIMIT) {
      val iterator = pictures.entries.iterator()
      iterator.next()
      iterator.remove()
    }
  }

  private class StructureSerializer<T>(
    override val descriptor: SerialDescriptor,
    private val write: CompositeEncoder.(SerialDescriptor, T) -> Unit,
  ) : SerializationStrategy<T> {
    override fun serialize(encoder: Encoder, value: T) {
      encoder.encodeStructure(descriptor) { write(descriptor, value) }
    }
  }

  private class PostsSnapshotSerializer(
    override val descriptor: SerialDescriptor,
  ) : SerializationStrategy<PostsSnapshot> {
    override fun serialize(encoder: Encoder, value: PostsSnapshot) {
      val entrySerializer = SeenEntry.serializer()
      encoder.encodeCollection(descriptor, value.size) {
        for (i in 0 until value.size) {
          encodeSerializableElement(
            descriptor,
            i,
            entrySerializer,
            SeenEntry(value.idAt(i), value.md5At(i), value.epochSecondsAt(i)),
          )
        }
      }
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
    val posts: PostsSnapshot,
    val pictures: List<HashedPost>,
  )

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

    private val hashedPostSerializer = StructureSerializer<HashedPost>(PictureEntry.serializer().descriptor) { d, pic ->
      encodeStringElement(d, 0, pic.id)
      encodeStringElement(d, 1, pic.hash.encode())
      if (pic.parentId != null) encodeStringElement(d, 2, pic.parentId)
      if (pic.created != null) encodeLongElement(d, 3, pic.created.epochSeconds)
    }

    private val postsSerializer = PostsSnapshotSerializer(seenFileDescriptor.getElementDescriptor(2))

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
