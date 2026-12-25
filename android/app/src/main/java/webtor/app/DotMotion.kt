package webtor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Seconds since the dots appeared, about 20 times a second: enough for slow light, easy on
 * the battery. Stands still with Reduce motion on, or when not [moving]. Read it only while drawing.
 */
@Composable
internal fun rememberDotClock(moving: Boolean = true): State<Float> {
    val clock = remember { mutableFloatStateOf(0f) }
    val still = LocalReducedEffects.current || !moving
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { clock.floatValue = (it - start) / 1000f }
            delay(40)
        }
    }
    return clock
}

/** Brightness 0.7 to 1 of a dot as a diagonal band of light passes over the grid. */
internal fun dotShimmer(seconds: Float, column: Int, row: Int): Float =
    0.85f + 0.15f * sin(column * 0.35f + row * 0.35f - seconds * 1.6f)
