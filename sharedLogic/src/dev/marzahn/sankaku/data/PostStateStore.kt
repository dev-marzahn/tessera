package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.api.PostsApi
import dev.marzahn.sankaku.api.dto.PostDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

enum class Variant { Preview, Sample, File }

data class PostUrls(val preview: String?, val sample: String?, val file: String?) {
  fun forVariant(variant: Variant): String? = when (variant) {
    Variant.Preview -> preview
    Variant.Sample -> sample
    Variant.File -> file
  }
}

@Serializable
data class VoteState(val userVote: Int?, val voteCount: Int, val totalScore: Int)

data class PostOverride(
  val isFavourited: Boolean? = null,
  val favCount: Int? = null,
  val urls: PostUrls? = null,
  val inFlight: Boolean = false,
  val generation: Long = 0,
  val vote: VoteState? = null,
  val voteInFlight: Boolean = false,
  val voteGeneration: Long = 0,
)

fun PostDto.url(variant: Variant): String? = when (variant) {
  Variant.Preview -> previewUrl
  Variant.Sample -> sampleUrl
  Variant.File -> fileUrl
}

fun PostDto.merge(override: PostOverride?): PostDto {
  override ?: return this
  return copy(
    isFavorited = override.isFavourited ?: isFavorited,
    favCount = override.favCount ?: favCount,
    previewUrl = override.urls?.preview ?: previewUrl,
    sampleUrl = override.urls?.sample ?: sampleUrl,
    fileUrl = override.urls?.file ?: fileUrl,
    userVote = if (override.vote != null) override.vote.userVote else userVote,
    voteCount = override.vote?.voteCount ?: voteCount,
    totalScore = override.vote?.totalScore ?: totalScore,
  )
}

fun PostDto.voteState(): VoteState = VoteState(userVote, voteCount, totalScore)

fun PostDto.urls(): PostUrls = PostUrls(previewUrl, sampleUrl, fileUrl)

class PostStateStore(private val maxCached: Int = MAX_CACHED) {
  private val lock = Any()
  private val entries = LinkedHashMap<String, PostOverride>()
  private val _overrides = MutableStateFlow<Map<String, PostOverride>>(emptyMap())
  val overrides: StateFlow<Map<String, PostOverride>> = _overrides.asStateFlow()

  private fun publish() {
    _overrides.value = LinkedHashMap(entries)
  }

  fun beginToggle(id: String, value: Boolean, favCount: Int): Long = synchronized(lock) {
    val current = entries[id] ?: PostOverride()
    val generation = current.generation + 1
    entries[id] = current.copy(isFavourited = value, favCount = favCount, inFlight = true, generation = generation)
    publish()
    generation
  }

  fun setFavourite(
    id: String,
    value: Boolean,
    favCount: Int,
    inFlight: Boolean,
    generation: Long,
  ): Boolean = synchronized(lock) {
    val current = entries[id] ?: return false
    if (current.generation != generation) return false
    val updated = current.copy(isFavourited = value, favCount = favCount, inFlight = inFlight)
    if (updated != current) {
      entries[id] = updated
      publish()
    }
    true
  }

  fun beginVote(id: String, vote: VoteState): Long = synchronized(lock) {
    val current = entries[id] ?: PostOverride()
    val generation = current.voteGeneration + 1
    entries[id] = current.copy(vote = vote, voteInFlight = true, voteGeneration = generation)
    publish()
    generation
  }

  fun setVote(id: String, vote: VoteState, generation: Long, inFlight: Boolean = false) {
    synchronized(lock) {
      val current = entries[id] ?: return
      if (current.voteGeneration != generation) return
      val updated = current.copy(vote = vote, voteInFlight = inFlight)
      if (updated != current) {
        entries[id] = updated
        publish()
      }
    }
  }

  fun setServerVote(post: PostDto) {
    synchronized(lock) {
      val current = entries[post.id]
      if (current?.voteInFlight == true) return
      val updated = (current ?: PostOverride()).copy(vote = post.voteState())
      if (putCached(post.id, current, updated)) publish()
    }
  }

  fun restorePending(changes: List<PendingChange>) {
    synchronized(lock) {
      var changed = false
      for (change in changes) {
        val current = entries[change.id] ?: PostOverride()
        when (change) {
          is PendingChange.Favourite -> {
            entries[change.postId] = current.copy(
              isFavourited = change.favourited,
              favCount = change.favCount,
              inFlight = true,
              generation = current.generation + 1,
            )
            changed = true
          }
          is PendingChange.Vote -> {
            entries[change.postId] = current.copy(
              vote = change.vote,
              voteInFlight = true,
              voteGeneration = current.voteGeneration + 1,
            )
            changed = true
          }
          is PendingChange.Follow -> Unit
        }
      }
      if (changed) publish()
    }
  }

  fun setUrls(post: PostDto) {
    synchronized(lock) {
      val current = entries[post.id]
      val updated = (current ?: PostOverride()).copy(urls = post.urls())
      if (putCached(post.id, current, updated)) publish()
    }
  }

  private fun putCached(id: String, previous: PostOverride?, updated: PostOverride): Boolean {
    entries.remove(id)
    entries[id] = updated
    var evicted = false
    var excess = entries.values.count { !it.isPinned } - maxCached
    if (excess > 0) {
      val iterator = entries.entries.iterator()
      while (iterator.hasNext() && excess > 0) {
        val entry = iterator.next()
        if (entry.key != id && !entry.value.isPinned) {
          iterator.remove()
          excess--
          evicted = true
        }
      }
    }
    return previous != updated || evicted
  }

  fun takeListed(posts: List<PostDto>, whenAsked: Map<String, PostOverride>) {
    synchronized(lock) {
      var changed = false
      for (post in posts) {
        val current = entries[post.id] ?: continue
        val before = whenAsked[post.id] ?: PostOverride()
        val favouriteSettled = current.isFavourited != null && !before.inFlight && !current.inFlight &&
          before.generation == current.generation
        val voteSettled = !before.voteInFlight && !current.voteInFlight &&
          before.voteGeneration == current.voteGeneration &&
          before.vote == current.vote
        val listed = post.urls()
        val updated = current.copy(
          isFavourited = if (favouriteSettled) post.isFavorited else current.isFavourited,
          favCount = if (favouriteSettled) post.favCount else current.favCount,
          urls = if (current.urls != null && before.urls == current.urls) {
            PostUrls(
              listed.preview ?: current.urls.preview,
              listed.sample ?: current.urls.sample,
              listed.file ?: current.urls.file,
            )
          } else {
            current.urls
          },
          vote = if (voteSettled) {
            current.vote?.copy(voteCount = post.voteCount, totalScore = post.totalScore)
          } else {
            current.vote
          },
        )
        if (updated != current) {
          entries[post.id] = updated
          changed = true
        }
      }
      if (changed) publish()
    }
  }

  fun clear() {
    synchronized(lock) {
      if (entries.isEmpty()) return
      entries.clear()
      _overrides.value = emptyMap()
    }
  }

  companion object {
    const val MAX_CACHED = 8 * PostsApi.PAGE_SIZE
  }
}

private val PostOverride.isPinned: Boolean
  get() = isFavourited != null || inFlight || generation > 0L || voteInFlight || voteGeneration > 0L
