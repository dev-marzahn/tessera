package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

@Tag("books")
class BookArrivingAboveTest {
  private var books by mutableStateOf(listOf("open"))
  private val pagerBeforeItsNextLayout = PagerState { books.size }
  private val booksRestedOn = mutableSetOf<Any>()

  @Test
  fun theOpenBookStaysCurrentUntilThePagerHasLaidOutTheOneAbove() = runCompositionWithoutUi {
    setContent {
      val restingKey = pagerBeforeItsNextLayout.restingKey { page -> books[page] }
      SideEffect { booksRestedOn += restingKey }
    }

    change { books = listOf("above", "open", "below") }

    assertEquals(setOf<Any>("open"), booksRestedOn)
  }
}
