package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.bestEffort
import dev.marzahn.sankaku.data.HashedPost
import dev.marzahn.sankaku.data.PreviewHash
import dev.marzahn.sankaku.data.SavedJson
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.nullIfDamaged
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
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
import kotlinx.serialization.serializer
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
  private var history = SeenHistory(SeenPosts(limit))
  private var mutation = 0

  private val flushes = Channel<Unit>(Channel.CONFLATED)

  private val _revision = MutableStateFlow(0)

  val revision: StateFlow<Int> get() = _revision

  private val _known = MutableStateFlow(false)

  val known: StateFlow<Boolean> get() = _known

  init {
    if (scope == null) {
      load()
    } else {
      scope.launch(io) {
        load()
        saveChanges()
      }
    }
  }

  val size: Int get() = synchronized(lock) { history.posts.size }

  val posts: List<SeenPost> get() = synchronized(lock) { history.posts.toList() }

  fun record(postId: String, md5: String?) {
    val nowNanos = toEpochNanos(clock.now())
    mutate {
      history.posts.record(postId, md5, nowNanos)
      true
    }
  }

  fun recordPicture(post: HashedPost) = mutate { history.recordPicture(post) }

  fun picture(postId: String): HashedPost? = synchronized(lock) { history.picture(postId) }

  fun isSeen(postId: String, md5: String? = null): Boolean = synchronized(lock) {
    history.posts.lastSeenNanos(postId, md5) != SeenPosts.NO_TIME
  }

  fun lastSeen(postId: String, md5: String? = null): Instant? = synchronized(lock) {
    val atNanos = history.posts.lastSeenNanos(postId, md5)
    if (atNanos == SeenPosts.NO_TIME) null else fromEpochNanos(atNanos)
  }

  fun seenSince(postId: String, md5: String?, keptAt: Instant): Boolean =
    lastSeen(postId, md5)?.let { it > keptAt } == true

  fun countSeenSince(from: Instant): Int = synchronized(lock) {
    history.posts.countSince(toEpochNanos(from), BOOK_PREFIX)
  }

  fun clear() {
    mutate(flush = true) {
      history.clear()
      _known.value = true
      true
    }
    bestEffort(onClear)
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
      if (changed) changedLocked() else null
    }
    if (!changed) return
    _revision.update { it + 1 }
    when {
      snapshot != null -> write(snapshot)
      flush -> flushes.trySend(Unit)
    }
  }

  private fun load() {
    val stored = readStored()
    val snapshot = synchronized(lock) {
      if (!_known.value) {
        stored.recordAll(history)
        history = stored
        _known.value = true
      }
      if (history.prune(clock.now())) changedLocked() else null
    }
    _revision.update { it + 1 }
    snapshot?.let(::write)
  }

  private fun readStored(): SeenHistory = file.nullIfDamaged {
    file.read()?.let { SavedJson.decodeFromString<SeenFile>(it).toHistory(limit) }
  } ?: SeenHistory(SeenPosts(limit))

  @OptIn(FlowPreview::class)
  private suspend fun saveChanges() {
    var savedMutation = 0
    merge(_revision.debounce(SAVE_DELAY), flushes.receiveAsFlow()).collect {
      val snapshot = synchronized(lock) {
        if (mutation == savedMutation) null else snapshotLocked()
      } ?: return@collect
      if (write(snapshot)) savedMutation = snapshot.mutation
    }
  }

  private fun changedLocked(): WriteSnapshot? {
    ++mutation
    return if (scope == null) snapshotLocked() else null
  }

  private fun snapshotLocked(): WriteSnapshot =
    WriteSnapshot(mutation, history.pruned, history.posts.snapshot(), ArrayList(history.pictures))

  private fun write(snapshot: WriteSnapshot): Boolean =
    runCatching { file.writeJson(SavedJson, snapshotSerializer, snapshot) }.isSuccess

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
      val entrySerializer = serializer<SeenEntry>()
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

    private val seenFileDescriptor = serializer<SeenFile>().descriptor

    private val pictureDescriptor = serializer<PictureEntry>().descriptor

    private val hashedPostSerializer = StructureSerializer<HashedPost>(pictureDescriptor) { d, pic ->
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
) {
  fun toHistory(limit: Int): SeenHistory {
    val history = SeenHistory(SeenPosts(limit, minOf(posts.size, limit)), pruned?.let(Instant::fromEpochSeconds))
    posts.sortedBy { it.at }.forEach { entry ->
      history.posts.load(entry.id, entry.md5, toEpochNanos(Instant.fromEpochSeconds(entry.at)))
    }
    pictures.forEach { entry ->
      val hash = PreviewHash.decode(entry.hash) ?: return@forEach
      history.recordPicture(HashedPost(entry.id, hash, entry.parentId, entry.created?.let(Instant::fromEpochSeconds)))
    }
    return history
  }
}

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
