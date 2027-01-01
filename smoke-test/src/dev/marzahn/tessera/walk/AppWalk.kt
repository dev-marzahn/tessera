package dev.marzahn.tessera.walk

import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Test
import org.junit.runner.RunWith

private const val KEPT_POSTS = 40
private const val MOST_OF_THE_PICTURE = 0.8f
private const val NEAR_THE_TOP = 0.1f

@RunWith(AndroidJUnit4::class)
class AppWalk {
  @Test
  fun startsOnTheGridWithAnEmptyQueue() = step("Start with an empty queue") {
    coldStart(keptPosts = 0)
    waitFor(By.desc("portrait image"))
    waitFor(By.desc("Queue, item 1 of 1"))
  }

  @Test
  fun walksTheMainScreensWithAFilledQueue() {
    startWithAFilledQueue()
    openAKeptPost()
    liftItsDetails()
    lowerItsDetails()
    dragThePictureDown()
    swipeToTheNextPost()
    goBackToTheQueuePage()
    openBrowse()
    openAPostInTheGrid()
    closeThePost()
    openBooks()
    openABook()
    closeTheBook()
    openSettings()
  }

  private fun startWithAFilledQueue() = step("Start with a filled queue") {
    coldStart(KEPT_POSTS)
    waitFor(By.text("$KEPT_POSTS kept"))
  }

  private fun openAKeptPost() = step("Open a kept post") {
    waitFor(By.desc("landscape image, kept from Browse")).click()
    waitFor(By.desc("landscape image, image"))
    waitFor(keptPlace(position = 2, count = KEPT_POSTS))
  }

  private fun liftItsDetails() = step("Lift the details") {
    val handle = waitFor(By.desc("Details"))
    val lowered = handle.visibleCenter
    handle.drag(Point(lowered.x, (lowered.y * NEAR_THE_TOP).toInt()))
    waitFor(By.text("image/jpeg"))
    waitFor(By.desc("Back to the image"))
  }

  private fun lowerItsDetails() = step("Lower the details") {
    waitFor(By.desc("Back to the image")).click()
    waitFor(keptPlace(position = 2, count = KEPT_POSTS))
  }

  private fun dragThePictureDown() = step("Drag the picture down") {
    waitFor(By.desc("landscape image, image")).swipe(Direction.DOWN, MOST_OF_THE_PICTURE)
    waitFor(keptPlace(position = 2, count = KEPT_POSTS - 1))
    waitFor(By.desc("animated gif, animated GIF"))
  }

  private fun swipeToTheNextPost() = step("Swipe sideways to the next post") {
    waitFor(By.desc("animated gif, animated GIF")).swipe(Direction.LEFT, MOST_OF_THE_PICTURE)
    waitFor(By.desc("portrait video, video"))
    waitFor(keptPlace(position = 3, count = KEPT_POSTS - 1))
  }

  private fun goBackToTheQueuePage() = step("Go back to the queue page") {
    waitFor(keptPlace(position = 3, count = KEPT_POSTS - 1)).click()
    waitFor(By.text("${KEPT_POSTS - 1} kept"))
  }

  private fun openBrowse() = step("Open Browse's grid") {
    waitFor(By.scrollable(true)).scrollUntil(Direction.UP, Until.findObject(By.text("Browse")))
    waitFor(By.text("Browse")).click()
    waitFor(By.desc("landscape image"))
  }

  private fun openAPostInTheGrid() = step("Open a post in the grid") {
    waitFor(By.desc("landscape image")).click()
    waitFor(By.desc("Post 2 of 12"))
  }

  private fun closeThePost() = step("Close the post") {
    back()
    waitFor(By.desc("landscape image"))
  }

  private fun openBooks() = step("Open Books") {
    waitFor(By.desc("Menu")).click()
    scrollDownTo(By.text("Books"), from = By.text("For you")).click()
    waitFor(By.text("Fillers"))
    waitFor(By.text("Portraits"))
  }

  private fun openABook() = step("Open a book") {
    waitFor(By.text("Portraits")).click()
    waitFor(By.desc("Page 1 of 3"))
  }

  private fun closeTheBook() = step("Close the book") {
    back()
    waitFor(By.text("Fillers"))
    waitFor(By.text("Portraits"))
  }

  private fun openSettings() = step("Open Settings") {
    waitFor(By.desc("Menu")).click()
    waitFor(By.text("Settings")).click()
    waitFor(By.text("Hide in Recents"))
  }

  private fun keptPlace(position: Int, count: Int) = By.descStartsWith("Browse, $position of $count.")
}
