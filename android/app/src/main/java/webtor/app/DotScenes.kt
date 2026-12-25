package webtor.app

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

// Pictures made of round dots, in the theme's own colors. They stand still with Reduce motion on.

private const val STEPS = 6

/**
 * Dots sorted into brightness levels; each level is one native draw call. Compose's own
 * drawPoints makes one call per dot, which is slow for thousands. Reused every frame.
 */
internal class DotLevels(private val count: Int = STEPS) {
    private val points = Array(count) { FloatArray(256) }
    private val used = IntArray(count)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    fun clear() = used.fill(0)

    /** [value] 0 to 1 picks the level. */
    fun add(value: Float, x: Float, y: Float) {
        val level = (value * count).toInt().coerceIn(0, count - 1)
        val at = used[level]
        if (at + 2 > points[level].size) points[level] = points[level].copyOf(at * 2)
        points[level][at] = x
        points[level][at + 1] = y
        used[level] = at + 2
    }

    /** Draws every level; [alpha] and [width] get its brightness, 0 to 1. */
    inline fun flush(scope: DrawScope, color: Color, alpha: (Float) -> Float, width: (Float) -> Float) {
        for (level in 0 until size()) {
            val bright = if (size() == 1) 1f else level / (size() - 1f)
            paint(scope, level, color.copy(alpha = alpha(bright).coerceIn(0f, 1f)), width(bright))
        }
    }

    fun size() = count
    fun paint(scope: DrawScope, level: Int, color: Color, width: Float) {
        if (used[level] == 0) return
        paint.color = color.toArgb()
        paint.strokeWidth = width
        scope.drawContext.canvas.nativeCanvas.drawPoints(points[level], 0, used[level], paint)
    }

    /** Draws the dots of a [cols] x [rows] grid; [light] is a dot's brightness 0 to 1, or negative for no dot. */
    inline fun draw(scope: DrawScope, cols: Int, rows: Int, step: Float, start: Offset, color: Color, light: (Int, Int) -> Float) {
        clear()
        for (y in 0 until rows) for (x in 0 until cols) {
            val value = light(x, y)
            if (value >= 0f) add(value, start.x + (x + 0.5f) * step, start.y + (y + 0.5f) * step)
        }
        flush(scope, color, { 0.12f + 0.88f * it }, { step * (0.3f + 0.5f * it) })
    }
}

/** Looking for peers: rings of light go out from a bright middle dot and wake the dots they pass. */
@Composable
fun DotRadar(modifier: Modifier = Modifier, moving: Boolean = true) {
    val color = MaterialTheme.colorScheme.primary
    val found = MaterialTheme.colorScheme.tertiary
    val clock = rememberDotClock(moving)
    val levels = remember { DotLevels() }
    Canvas(modifier) {
        val step = 7.dp.toPx()
        // Odd counts, so one dot is the exact middle.
        val cols = ((size.width / step).toInt() - 1) / 2 * 2 + 1
        val rows = ((size.height / step).toInt() - 1) / 2 * 2 + 1
        if (cols < 3 || rows < 3) return@Canvas
        val start = Offset((size.width - cols * step) / 2, (size.height - rows * step) / 2)
        val t = clock.value
        val reach = hypot(cols / 2f, rows / 2f).coerceAtMost(rows * 1.4f)
        val gap = (reach / 2f).coerceAtLeast(4f)
        fun light(x: Int, y: Int): Float {
            val far = hypot(x - cols / 2f + 0.5f, y - rows / 2f + 0.5f)
            // How far this dot is behind the ring that passed it last.
            val behind = (t * 6f + gap * 0.6f - far).mod(gap)
            return (exp(-behind * 0.9f) * (1f - far / reach).coerceAtLeast(0f)).coerceIn(0f, 1f)
        }
        // A few scattered dots stand for peers and light up in the second color.
        fun peer(x: Int, y: Int) = (x * 73 + y * 151) % 41 == 7
        levels.draw(this, cols, rows, step, start, color) { x, y -> if (peer(x, y)) -1f else light(x, y) }
        levels.draw(this, cols, rows, step, start, found) { x, y -> if (peer(x, y)) 0.25f + 0.75f * light(x, y) else -1f }
        drawCircle(color, step * (0.75f + 0.12f * sin(t * 4f)), Offset(size.width / 2, size.height / 2))
    }
}

/**
 * A picture is on its way: hills under a small sun, in faint dots. Nothing travels across it,
 * moving bands were tiring to look at: the sun glows slowly and a few stars come and go.
 */
@Composable
fun DotLandscape(modifier: Modifier = Modifier, moving: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val clock = rememberDotClock(moving)
    val levels = remember { DotLevels(12) }
    Canvas(modifier) {
        // Small cards get smaller dots.
        val step = (size.width / 44f).coerceIn(4.dp.toPx(), 9.dp.toPx())
        val cols = (size.width / step).toInt()
        val rows = (size.height / step).toInt()
        if (cols < 3 || rows < 3) return@Canvas
        val start = Offset((size.width - cols * step) / 2, (size.height - rows * step) / 2)
        val t = clock.value
        val sunX = cols * 0.7f
        val sunY = rows * 0.3f
        val sun = rows * 0.12f
        fun far(x: Int, y: Int) = hypot(x + 0.5f - sunX, y + 0.5f - sunY)
        fun back(x: Int) = rows * (0.62f - 0.13f * sin(x / cols.toFloat() * 5.2f + 0.6f))
        fun front(x: Int) = rows * (0.78f - 0.1f * sin(x / cols.toFloat() * 4.1f + 3.4f))
        fun star(x: Int, y: Int) = (x * 57 + y * 131 + x * y * 7) % 37 == 5 && y < back(x) - 1.5f && far(x, y) > sun * 2.4f
        // Hills, a little lighter in front. They never change.
        levels.draw(this, cols, rows, step, start, colors.onSurfaceVariant) { x, y ->
            if (y >= front(x)) 0.3f else if (y >= back(x)) 0.15f else if (far(x, y) <= sun * 2.4f || star(x, y)) -1f else 0.02f
        }
        // One slow breath of the sun takes 7 seconds.
        val breath = 0.5f - 0.5f * cos(t * 0.9f)
        levels.draw(this, cols, rows, step, start, colors.primary) { x, y ->
            val away = far(x, y)
            when {
                y >= back(x) || away > sun * 2.4f -> -1f
                away <= sun -> 0.5f + 0.12f * breath
                else -> (1f - (away - sun) / (sun * 1.4f)) * (0.12f + 0.16f * breath)
            }
        }
        // Each star has its own slow pace.
        levels.draw(this, cols, rows, step, start, colors.primary) { x, y ->
            if (!star(x, y)) -1f else {
                val shine = 0.5f + 0.5f * sin(t * (0.5f + x % 4 * 0.12f) + x * 1.7f + y * 2.3f)
                0.04f + 0.34f * shine * shine
            }
        }
    }
}

private const val NIGHT_COLS = 56
private const val NIGHT_ROWS = 38
private const val SEA = 27
private const val MOON_X = 27.5f
private const val MOON_Y = 13f
private const val MOON = 9.6f

/** The empty Home: a moon that is a play button, over a sea whose horizon is a seek bar. */
@Composable
fun DotNight(modifier: Modifier = Modifier, onTap: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val clock = rememberDotClock()
    val levels = remember { DotLevels() }
    val tap by rememberUpdatedState(onTap)
    Canvas(
        modifier.aspectRatio(NIGHT_COLS.toFloat() / NIGHT_ROWS).pointerInput(Unit) {
            detectTapGestures { at ->
                val step = size.width / NIGHT_COLS.toFloat()
                if (hypot(at.x / step - MOON_X, at.y / step - MOON_Y) <= MOON + 1f) tap?.invoke()
            }
        },
    ) {
        val step = size.width / NIGHT_COLS
        val t = clock.value
        fun fromMoon(x: Int, y: Int) = hypot(x - MOON_X, y - MOON_Y)
        fun inPlay(x: Int, y: Int): Boolean {
            val dx = x - (MOON_X - 3f)
            return dx >= 0 && abs(y - MOON_Y) <= 4.6f - dx * 0.62f
        }
        fun star(x: Int, y: Int) = (x * 57 + y * 131 + x * y * 7) % 47 == 5 && y < SEA - 3 && fromMoon(x, y) > MOON + 3
        fun draw(color: Color, light: (Int, Int) -> Float) =
            levels.draw(this, NIGHT_COLS, NIGHT_ROWS, step, Offset.Zero, color, light)

        // Sky: a glow around the moon and two layers of drifting cloud, fading at the picture's edges.
        draw(colors.onSurfaceVariant) { x, y ->
            val far = fromMoon(x, y)
            if (y >= SEA || far <= MOON || star(x, y)) -1f
            else {
                val cloud = sin(x * 0.16f + y * 0.42f - t * 0.3f) + sin(x * 0.09f - y * 0.55f - t * 0.18f)
                val edge = (minOf(x, NIGHT_COLS - 1 - x) / 8f).coerceAtMost(1f)
                ((0.08f + 0.42f * exp(-(far - MOON) / 5f) + 0.2f * cloud.coerceAtLeast(0f)) * edge).coerceIn(0f, 1f)
            }
        }
        draw(colors.onSurface) { x, y ->
            if (star(x, y)) 0.4f + 0.4f * sin(t * (1f + x % 3 * 0.5f) + x * 1.7f + y) else -1f
        }
        // Moon, with the play shape cut out of it.
        draw(colors.primary) { x, y ->
            if (fromMoon(x, y) > MOON || inPlay(x, y)) -1f
            else 0.86f + 0.13f * sin(x * 0.4f + y * 0.4f - t * 0.9f)
        }
        // Sea: slow swell, and the moon broken up on it.
        draw(colors.primary) { x, y ->
            if (y <= SEA) -1f
            else {
                val down = (y - SEA) / (NIGHT_ROWS - SEA).toFloat()
                val swell = 0.14f + 0.08f * sin(x * 0.3f + y * 1.9f + t * 0.9f)
                val off = (x - MOON_X) / (3.5f + down * 9f)
                val ripple = sin(x * 0.9f + y * 2.7f + t * 1.8f) + sin(x * 0.5f - y * 3.6f - t * 1.3f)
                (swell + exp(-off * off) * (ripple * 0.4f + 0.2f).coerceIn(0f, 1f) * (1f - 0.4f * down)).coerceIn(0f, 1f)
            }
        }
        // Horizon: the seek bar, with its bright spot moving along.
        val spot = 4f + (t * 1.2f + 20f).mod(NIGHT_COLS - 8f)
        draw(colors.tertiary) { x, y ->
            if (y != SEA) -1f else if (x <= spot) 0.75f + 0.1f * sin(t * 2f - x * 0.5f) else 0.18f
        }
        drawCircle(colors.tertiary, step * (0.85f + 0.12f * sin(t * 3f)), Offset((spot + 0.5f) * step, (SEA + 0.5f) * step))
    }
}
