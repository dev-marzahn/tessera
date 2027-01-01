package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.api.TagsApi
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.json
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import io.ktor.http.HttpStatusCode
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FollowedTagListTest {
  private fun tags(from: Int, count: Int) = (from until from + count).joinToString(",") {
    """{ "id": "t$it", "name": "tag_$it", "tagName": "tag_$it", "type": 0, "post_count": $it, "is_following": true }"""
  }

  private fun harness(total: Int) = Harness(InMemoryTokenStore(null)) { request ->
    val page = request.url.parameters["page"]!!.toInt()
    val limit = request.url.parameters["limit"]!!.toInt()
    val from = (page - 1) * limit
    json("""{ "list": [${tags(from, (total - from).coerceIn(0, limit))}] }""")
  }

  @Test
  fun theIdsAreNullWhenTheListCantBeRead() = runTest {
    val ok = FollowedTagList(TagsApi(harness(total = 3).mainClient), pageSize = 2)
    val failing = FollowedTagList(
      TagsApi(Harness(InMemoryTokenStore(null)) { json("{}", HttpStatusCode.InternalServerError) }.mainClient),
    )

    assertEquals(listOf("t0", "t1", "t2"), ok.idsOrNull())
    assertNull(failing.idsOrNull())
  }
}
