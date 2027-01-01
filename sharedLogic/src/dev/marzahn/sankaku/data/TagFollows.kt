package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.api.TagsApi
import dev.marzahn.sankaku.api.dto.TagDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class TagFollows(
  private val api: TagsApi,
  private val changes: FollowChanges,
  private val outbox: Outbox = outboxThatKeepsNothing(),
) {
  private val _overrides = MutableStateFlow(pending())

  val overrides: StateFlow<Map<String, Boolean>> = _overrides.asStateFlow()

  private val _changed = MutableStateFlow<Map<String, TagDto>>(emptyMap())

  val changed: StateFlow<Map<String, TagDto>> = _changed.asStateFlow()

  fun withChanges(
    listed: List<TagDto>,
    changed: Map<String, TagDto> = _changed.value,
    overrides: Map<String, Boolean> = _overrides.value,
    keep: Set<String> = emptySet(),
  ): List<TagDto> {
    val ids = listed.mapNotNullTo(mutableSetOf()) { it.id }
    val added = changed.values.reversed().filter { it.id !in ids && (overrides[it.id] == true || it.id in keep) }
    return added + listed
  }

  fun isFollowing(tag: TagDto, overrides: Map<String, Boolean> = _overrides.value): Boolean =
    tag.id?.let { overrides[it] } ?: tag.isFollowing

  suspend fun toggle(tag: TagDto): Result<Unit> {
    val id = tag.id ?: return Result.failure(ApiError.Http(0, "tag has no id"))
    val was = isFollowing(tag)
    _overrides.update { it + (id to !was) }
    _changed.update { it - id + (id to tag) }
    val error = changes.oneAtATime {
      errorOf {
        setFollowing(id, tag.searchName, follow = !was)
        outbox.settled(Outbox.Kind.Follow, id)
      }?.takeUnless {
        it is ApiError.Network && outbox.add(PendingChange.Follow(id, tag.name, tag.tagName, following = !was))
      }
    }
    if (error == null) return Result.success(Unit)
    _overrides.update { it + (id to was) }
    return Result.failure(error)
  }

  private suspend fun setFollowing(id: String, tagName: String, follow: Boolean) {
    if (follow) api.follow(id, tagName) else api.unfollow(id, tagName)
    changes.sankakuTookOne()
  }

  suspend fun send(change: PendingChange.Follow): ApiError? = changes.oneAtATime {
    if (change !in outbox.changes.value) return@oneAtATime null
    val error = errorOf { setFollowing(change.tagId, change.tag.searchName, follow = change.following) }
    if (error?.waits() == true) return@oneAtATime error
    outbox.remove(change)
    if (error != null) {
      _overrides.update {
        if (it[change.tagId] == change.following) it + (change.tagId to !change.following) else it
      }
    }
    error
  }

  fun clear() {
    _overrides.value = pending()
    _changed.value = emptyMap()
  }

  private fun pending(): Map<String, Boolean> =
    outbox.changes.value.filterIsInstance<PendingChange.Follow>().associate { it.tagId to it.following }
}
