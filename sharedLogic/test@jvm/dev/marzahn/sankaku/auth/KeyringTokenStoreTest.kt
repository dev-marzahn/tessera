package dev.marzahn.sankaku.auth

import com.github.javakeyring.Keyring
import com.github.javakeyring.PasswordAccessException
import com.github.javakeyring.internal.KeyringBackend
import dev.marzahn.sankaku.api.dto.UserSummary
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class KeyringTokenStoreTest {
  private class InMemoryBackend(val passwords: MutableMap<Pair<String, String>, String>) : KeyringBackend {
    override fun getPassword(service: String, account: String): String =
      passwords[service to account] ?: throw PasswordAccessException("No entry")

    override fun setPassword(service: String, account: String, password: String) {
      passwords[service to account] = password
    }

    override fun deletePassword(service: String, account: String) {
      passwords.remove(service to account) ?: throw PasswordAccessException("No entry")
    }

    override fun close() = Unit
  }

  private val tokens = StoredTokens(
    accessToken = "access-secret",
    refreshToken = "refresh-secret",
    accessExpiresAt = Instant.fromEpochMilliseconds(1_000),
    refreshExpiresAt = Instant.fromEpochMilliseconds(2_000),
    user = UserSummary(id = "42", name = "tester", avatarUrl = "https://example.com/avatar.png"),
  )

  private fun entries(meta: String) = mutableMapOf(
    (SERVICE to "refresh") to "refresh-secret",
    (SERVICE to "access") to "access-secret",
    (SERVICE to "meta") to meta,
  )

  private fun storeOver(passwords: MutableMap<Pair<String, String>, String>): KeyringTokenStore {
    val constructor = Keyring::class.java.getDeclaredConstructor(KeyringBackend::class.java)
    constructor.isAccessible = true
    return KeyringTokenStore(constructor.newInstance(InMemoryBackend(passwords)))
  }

  @Test
  fun aSavedSignInWithUnknownFieldsLoadsAndStaysSaved() = runTest {
    val saved = entries(
      """{"accessExpiresAt":1000,"refreshExpiresAt":2000,"added":{"a":1},""" +
        """"user":{"id":"42","name":"tester","avatar_url":"https://example.com/avatar.png","added":[true]}}""",
    )
    val before = saved.toMap()

    assertEquals(tokens, storeOver(saved).load())
    assertEquals(before, saved.toMap())
  }

  @Test
  fun aSavedSignInWithoutItsUserLoadsAsSignedOut() = runTest {
    assertNull(storeOver(entries("""{"accessExpiresAt":1000,"refreshExpiresAt":2000}""")).load())
  }

  @Test
  fun theSavedFormatIsTheOneOlderBuildsRead() = runTest {
    val saved = mutableMapOf<Pair<String, String>, String>()

    storeOver(saved).save(tokens)

    val meta = """{"accessExpiresAt":1000,"refreshExpiresAt":2000,""" +
      """"user":{"id":"42","name":"tester","avatar_url":"https://example.com/avatar.png"}}"""
    assertEquals(entries(meta), saved)
  }

  private companion object {
    const val SERVICE = "dev.marzahn.tessera"
  }
}
