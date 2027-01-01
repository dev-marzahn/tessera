package dev.marzahn.sankaku.features.grid

import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SuggestWhileTypingTest {
  private val asked = mutableListOf<String>()
  private val submitted = mutableListOf<List<String>>()

  private fun TestScope.editor(panel: Boolean): SearchEditor {
    val editor = SearchEditor(
      initial = emptyList(),
      me = null,
      highlightFirst = panel,
      reason = { null },
      onReasonAction = {},
      gOnly = { false },
      run = { submitted += it },
    )
    backgroundScope.launch {
      editor.suggestWhileTyping { text ->
        asked += text
        emptyList()
      }
    }
    runCurrent()
    return editor
  }

  private fun TestScope.put(editor: SearchEditor, text: String) {
    editor.input.edit { append(text) }
    Snapshot.sendApplyNotifications()
    runCurrent()
  }

  private fun TestScope.type(editor: SearchEditor, text: String) = text.forEach {
    put(editor, it.toString())
    advanceTimeBy(EVERYDAY_PACE_MS)
  }

  private fun TestScope.pause() {
    advanceTimeBy(SUGGEST_DELAY_MS)
    runCurrent()
  }

  private fun inPanelAndFullScreen(test: TestScope.(SearchEditor) -> Unit) = listOf(true, false).forEach { panel ->
    asked.clear()
    submitted.clear()
    runTest { test(editor(panel)) }
  }

  @Test
  fun typingASearchWithASpaceAsksOnceAfterAPauseAndNeverSearches() = inPanelAndFullScreen { editor ->
    type(editor, "blue ha")
    assertEquals(emptyList(), asked)

    pause()
    pause()
    assertEquals(listOf("blue_ha"), asked)
    assertEquals(emptyList(), submitted)
  }

  @Test
  fun wordsAKeyboardPutsInAtOnceAreTyped() = inPanelAndFullScreen { editor ->
    type(editor, "blue ha")
    put(editor, "ir")
    pause()

    assertEquals("blue hair", editor.input.text.toString())
    assertEquals(listOf("blue_hair"), asked)
  }

  @Test
  fun aSecondWordFromAPhonesKeyboardIsTyped() = runTest {
    val editor = editor(panel = false)
    put(editor, "blue")
    put(editor, " hair")
    pause()

    assertEquals("blue hair", editor.input.text.toString())
    assertEquals(listOf("blue_hair"), asked)
  }

  @Test
  fun aPastedSearchBecomesTagsAndAsksNothing() = inPanelAndFullScreen { editor ->
    put(editor, "blue_hair smile")
    pause()

    assertEquals(listOf("blue_hair", "smile"), editor.draft.tags)
    assertEquals(emptyList(), asked)
  }

  @Test
  fun theActionKeyOnPartialTextAddsItWithoutSearching() = runTest {
    val editor = editor(panel = false)
    type(editor, "blue ha")
    pause()

    assertTrue(editor.touchAct())
    Snapshot.sendApplyNotifications()
    pause()

    assertEquals(listOf("blue_ha"), editor.draft.tags)
    assertEquals(listOf("blue_ha"), asked)
    assertEquals(emptyList(), submitted)
  }

  private companion object {
    const val EVERYDAY_PACE_MS = 200L
  }
}
