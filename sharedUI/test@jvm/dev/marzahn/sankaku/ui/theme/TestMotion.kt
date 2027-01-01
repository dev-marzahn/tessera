package dev.marzahn.sankaku.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WithMotionSpeed(speed: Float, content: @Composable () -> Unit) {
  val base = MaterialTheme.motionScheme
  val scheme = remember(base, speed) {
    if (speed == 1f) {
      base
    } else {
      fun <T> faster(spec: FiniteAnimationSpec<T>): FiniteAnimationSpec<T> = when (spec) {
        is SpringSpec<T> -> spring(spec.dampingRatio, spec.stiffness * speed * speed, spec.visibilityThreshold)
        is TweenSpec<T> -> tween(
          (spec.durationMillis / speed).roundToInt().coerceAtLeast(1),
          (spec.delay / speed).roundToInt(),
          spec.easing,
        )
        is SnapSpec<T> -> snap((spec.delay / speed).roundToInt())
        else -> error("Unsupported animation spec for WithMotionSpeed: ${spec::class.simpleName}")
      }
      object : MotionScheme {
        override fun <T> defaultSpatialSpec() = faster(base.defaultSpatialSpec<T>())
        override fun <T> fastSpatialSpec() = faster(base.fastSpatialSpec<T>())
        override fun <T> slowSpatialSpec() = faster(base.slowSpatialSpec<T>())
        override fun <T> defaultEffectsSpec() = faster(base.defaultEffectsSpec<T>())
        override fun <T> fastEffectsSpec() = faster(base.fastEffectsSpec<T>())
        override fun <T> slowEffectsSpec() = faster(base.slowEffectsSpec<T>())
      }
    }
  }
  MaterialTheme(motionScheme = scheme, content = content)
}
