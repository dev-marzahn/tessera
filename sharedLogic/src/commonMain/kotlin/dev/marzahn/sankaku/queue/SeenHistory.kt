package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.data.HashedPost
import kotlin.time.Instant

internal class SeenHistory(val posts: SeenPosts, pruned: Instant? = null) {
  private val picturesById = LinkedHashMap<String, HashedPost>()

  val pictures: Collection<HashedPost> get() = picturesById.values

  var pruned: Instant? = pruned
    private set

  val isEmpty: Boolean get() = posts.size == 0 && picturesById.isEmpty()

  fun picture(postId: String): HashedPost? = picturesById[postId]

  fun recordPicture(post: HashedPost): Boolean {
    if (picturesById[post.id] == post) return false
    picturesById.remove(post.id)
    picturesById[post.id] = post
    while (picturesById.size > SeenStore.PICTURES_LIMIT) picturesById.remove(picturesById.keys.first())
    return true
  }

  fun recordAll(other: SeenHistory) {
    other.posts.toList().forEach { post ->
      posts.record(post.id, post.md5, maxOf(toEpochNanos(post.at), posts.lastSeenNanos(post.id, null)))
    }
    other.pictures.forEach(::recordPicture)
  }

  fun prune(now: Instant): Boolean {
    val last = pruned
    if (last != null && now - last < SeenStore.PRUNE_EVERY) return false
    posts.pruneBefore(toEpochNanos(now - SeenStore.KEPT_FOR))
    pruned = now
    return true
  }

  fun clear() {
    posts.clear()
    picturesById.clear()
  }
}
