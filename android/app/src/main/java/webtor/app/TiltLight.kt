package webtor.app

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns phone tilt into a light direction for the pixel-art preview scene. Pure maths, no
 * Android types, so it is unit tested.
 *
 * Gravity arrives in screen axes (x right, y up; see [screenAxes]). The light acts as if it
 * hangs fixed in the room: tilt the phone and the light slides toward the raised edge.
 * - A slow baseline follows how the phone is held, so any comfortable angle is neutral and
 *   only movement shows.
 * - A fast low-pass removes hand shake. A damped spring then glides the light to its target.
 * - The gyroscope, when there is one, adds a short-lived nudge that hides the low-pass lag
 *   while the phone turns.
 * - With no sensor, or a phone at rest, the light drifts slowly by itself (emulator, TV).
 */
internal class TiltLight {
    private var hasGravity = false
    private var curX = 0f
    private var curY = 0f
    private var baseX = 0f
    private var baseY = 0f
    private var nudgeX = 0f
    private var nudgeY = 0f
    private var posX = 0f
    private var posY = 0f
    private var velX = 0f
    private var velY = 0f
    private var activity = 0f
    private var sinceSensor = Float.MAX_VALUE

    /** Where the light settles with the phone at rest: the moon's side, upper right. */
    val restX = 0.45f
    val restY = 0.42f

    /**
     * Gravity in screen axes, m/s². [smooth] is the low-pass time constant: short for
     * TYPE_GRAVITY, longer for raw TYPE_ACCELEROMETER, which also carries hand movement.
     */
    fun onGravity(x: Float, y: Float, dtSec: Float, smooth: Float = GRAVITY_SMOOTH) {
        val sx = (x / G).coerceIn(-1f, 1f)
        val sy = (y / G).coerceIn(-1f, 1f)
        if (!hasGravity) {
            curX = sx; curY = sy; baseX = sx; baseY = sy
            hasGravity = true
        } else {
            val dt = dtSec.coerceIn(0f, 0.25f)
            val fast = 1f - exp(-dt / smooth)
            curX += (sx - curX) * fast
            curY += (sy - curY) * fast
            val slow = 1f - exp(-dt / BASELINE_SEC)
            baseX += (curX - baseX) * slow
            baseY += (curY - baseY) * slow
        }
        sinceSensor = 0f
    }

    /** Angular speed in screen axes, rad/s. Turning about y moves the light along x, and back. */
    fun onGyro(wx: Float, wy: Float, dtSec: Float) {
        val dt = dtSec.coerceIn(0f, 0.1f)
        nudgeX = (nudgeX - wy * dt * GYRO_GAIN).coerceIn(-NUDGE_MAX, NUDGE_MAX)
        nudgeY = (nudgeY + wx * dt * GYRO_GAIN).coerceIn(-NUDGE_MAX, NUDGE_MAX)
        sinceSensor = 0f
    }

    /** Tilt the spring is heading for, before the spring and the idle drift. */
    fun target(): Pair<Float, Float> {
        val tx = if (hasGravity) (curX - baseX) * TILT_GAIN else 0f
        val ty = if (hasGravity) (curY - baseY) * TILT_GAIN else 0f
        return clampLength(tx + nudgeX, ty + nudgeY, TILT_MAX)
    }

    /**
     * Moves the spring forward by [dtSec] and returns the light direction's x and y (z is
     * fixed by the shader). [seconds] drives the idle drift.
     */
    fun step(dtSec: Float, seconds: Float): Pair<Float, Float> {
        val dt = dtSec.coerceIn(0f, 0.1f)
        sinceSensor += dt
        val decay = exp(-dt / NUDGE_SEC)
        nudgeX *= decay
        nudgeY *= decay
        val (tx, ty) = target()
        // Semi-implicit Euler: stable at any frame rate that reaches here.
        velX += (SPRING_K * (tx - posX) - SPRING_C * velX) * dt
        velY += (SPRING_K * (ty - posY) - SPRING_C * velY) * dt
        posX += velX * dt
        posY += velY * dt
        // Rises at once, falls over a few seconds; a stale sensor counts as none.
        val moving = if (sinceSensor > SENSOR_STALE_SEC) 0f else hypot(tx, ty) + hypot(velX, velY) * 0.15f
        activity = if (moving > activity) moving else activity + (moving - activity) * (1f - exp(-dt / ACTIVITY_FALL_SEC))
        val idle = 1f - smoothstep(0.03f, 0.12f, activity)
        val (dx, dy) = drift(seconds)
        return Pair(restX + posX + dx * idle, restY + posY + dy * idle)
    }

    /** True once the light follows the phone rather than drifting on its own. */
    fun following(): Boolean = activity >= 0.12f

    companion object {
        const val G = 9.80665f
        const val GRAVITY_SMOOTH = 0.08f
        const val ACCEL_SMOOTH = 0.18f
        private const val BASELINE_SEC = 2.5f
        private const val TILT_GAIN = 1.6f
        private const val TILT_MAX = 0.7f
        private const val GYRO_GAIN = 0.9f
        private const val NUDGE_MAX = 0.35f
        private const val NUDGE_SEC = 0.25f
        private const val SPRING_K = 38f
        // A little under critical damping (2√k): the light glides and settles without a bounce.
        private val SPRING_C = 2f * sqrt(SPRING_K) * 0.9f
        private const val SENSOR_STALE_SEC = 1.5f
        private const val ACTIVITY_FALL_SEC = 2.5f

        /** Slow, never-repeating-looking wander used when nothing moves the light. */
        fun drift(seconds: Float): Pair<Float, Float> = Pair(
            0.30f * sin(seconds * 0.23f) + 0.08f * sin(seconds * 0.61f + 1.3f),
            0.16f * sin(seconds * 0.17f + 0.7f) + 0.05f * sin(seconds * 0.47f + 2.1f),
        )

        /**
         * Device-axis readings to screen axes for a display rotation (Surface.ROTATION_0..270
         * as 0..3), so tilting toward the screen's right edge means the same in landscape.
         */
        fun screenAxes(x: Float, y: Float, rotation: Int): Pair<Float, Float> = when (rotation and 3) {
            1 -> Pair(-y, x)
            2 -> Pair(-x, -y)
            3 -> Pair(y, -x)
            else -> Pair(x, y)
        }

        internal fun clampLength(x: Float, y: Float, max: Float): Pair<Float, Float> {
            val len = hypot(x, y)
            return if (len <= max || len == 0f) Pair(x, y) else Pair(x / len * max, y / len * max)
        }

        private fun smoothstep(a: Float, b: Float, v: Float): Float {
            val t = ((v - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
