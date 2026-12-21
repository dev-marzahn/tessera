package dev.marzahn.sankaku.features.post

internal fun interface DrainCancel {
  fun cancel()
}

internal interface VideoPlayerPoolHold {
  fun hold()
  fun unhold()

  data object None : VideoPlayerPoolHold {
    override fun hold() = Unit
    override fun unhold() = Unit
  }
}

internal class PlayerLease<T>(
  private val resource: T,
  private val onRelease: (T) -> Unit,
) {
  private var released = false

  inline fun use(block: (T) -> Unit) {
    if (!released) block(resource)
  }

  inline fun <R> read(default: R, block: (T) -> R): R =
    if (released) default else block(resource)

  fun release(beforeReturn: (T) -> Unit) {
    if (released) return
    released = true
    beforeReturn(resource)
    onRelease(resource)
  }
}

internal class VideoPlayerPool<T>(
  private val maxIdle: Int,
  private val create: () -> T,
  private val reset: (T) -> Unit,
  private val destroy: (T) -> Unit,
  private val scheduleDrain: (() -> Unit) -> DrainCancel,
) : VideoPlayerPoolHold {
  private sealed interface State {
    val keepsReturns: Boolean

    data object Released : State {
      override val keepsReturns = false
    }

    data class Held(val count: Int) : State {
      override val keepsReturns = true
    }

    class Grace(val cancel: DrainCancel) : State {
      override val keepsReturns = true
    }

    data class Background(val holds: Int) : State {
      override val keepsReturns = false
    }
  }

  private val idle = ArrayDeque<T>()
  private var state: State = State.Released

  val idleCount: Int get() = idle.size

  override fun hold() {
    state = when (val current = state) {
      State.Released -> State.Held(1)
      is State.Grace -> {
        current.cancel.cancel()
        State.Held(1)
      }
      is State.Held -> State.Held(current.count + 1)
      is State.Background -> State.Background(current.holds + 1)
    }
  }

  override fun unhold() {
    when (val current = state) {
      State.Released, is State.Grace -> error("unhold() called without a matching hold()")
      is State.Background -> {
        check(current.holds > 0) { "unhold() called without a matching hold()" }
        state = State.Background(current.holds - 1)
      }
      is State.Held -> {
        if (current.count > 1) {
          state = State.Held(current.count - 1)
        } else {
          enterGrace()
        }
      }
    }
  }

  fun onBackground() {
    state = when (val current = state) {
      State.Released -> State.Background(0)
      is State.Grace -> {
        current.cancel.cancel()
        State.Background(0)
      }
      is State.Held -> State.Background(current.count)
      is State.Background -> current
    }
    releaseIdle()
  }

  fun onForeground() {
    val current = state as? State.Background ?: return
    state = if (current.holds > 0) State.Held(current.holds) else State.Released
  }

  fun releaseIdle() {
    while (idle.isNotEmpty()) destroy(idle.removeLast())
  }

  fun acquire(): T = if (idle.isNotEmpty()) idle.removeLast() else create()

  fun returnPlayer(player: T) {
    if (state.keepsReturns && idle.size < maxIdle) {
      reset(player)
      idle.addLast(player)
    } else {
      destroy(player)
    }
  }

  private fun enterGrace() {
    var fired = false
    var grace: State.Grace? = null
    val cancel = scheduleDrain {
      fired = true
      if (grace != null && state === grace) {
        state = State.Released
        releaseIdle()
      }
    }
    if (fired) {
      state = State.Released
      releaseIdle()
    } else {
      grace = State.Grace(cancel)
      state = grace
    }
  }
}
