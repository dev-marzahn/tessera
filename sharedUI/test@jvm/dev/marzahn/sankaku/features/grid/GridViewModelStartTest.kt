package dev.marzahn.sankaku.features.grid

import androidx.lifecycle.viewModelScope
import dev.marzahn.sankaku.testing.TestKoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.koin.core.parameter.parametersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class GridViewModelStartTest {
  private val koin = TestKoin()

  @BeforeTest
  fun runMainWorkAsSoonAsItIsLaunched() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    koin.start()
  }

  @AfterTest
  fun stop() {
    koin.stop()
    Dispatchers.resetMain()
  }

  @Test
  fun aGridStartsWhenMainRunsItsWorkBeforeTheConstructorReturns() = runTest {
    val grid = koin.koin.get<GridViewModel> { parametersOf(listOf("landscape"), null) }

    assertEquals(1, grid.posts.replayCache.size, "the grid offers its posts")
    grid.viewModelScope.cancel()
  }
}
