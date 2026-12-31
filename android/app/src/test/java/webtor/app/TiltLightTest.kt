package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class TiltLightTest {
    private val g = TiltLight.G

    /** Runs [seconds] of 50 Hz sensor events with fixed gravity, stepping the spring at 30 fps. */
    private fun TiltLight.hold(x: Float, y: Float, seconds: Float, from: Float = 0f): Pair<Float, Float> {
        var out = Pair(restX, restY)
        var t = 0f
        var nextFrame = 0f
        while (t < seconds) {
            onGravity(x, y, 0.02f)
            t += 0.02f
            if (t >= nextFrame) { out = step(1f / 30f, from + t); nextFrame += 1f / 30f }
        }
        return out
    }

    @Test
    fun anyHoldingAngleIsNeutralOnceStill() {
        val light = TiltLight()
        // Held at a slant for long enough: the baseline catches up and the light returns to rest
        // (plus drift, which is back since nothing moves).
        light.hold(3f, 7f, 20f)
        val (tx, ty) = light.target()
        assertEquals(0f, tx, 0.02f)
        assertEquals(0f, ty, 0.02f)
        assertFalse(light.following())
    }

    @Test
    fun tiltingMovesTheLightTowardTheRaisedEdgeAndStaysBounded() {
        val light = TiltLight()
        light.hold(0f, 9f, 5f)
        // Gravity as reported points up; with the left edge raised it leans left (x < 0),
        // and the light, hanging fixed in the room, slides that way.
        val (x, _) = light.hold(-6f, 7f, 0.6f, from = 5f)
        assertTrue("light should move left, was $x", x < light.restX - 0.2f)
        assertTrue(light.following())
        val (tx, ty) = light.target()
        assertTrue(hypot(tx, ty) <= 0.7f + 1e-4f)
    }

    @Test
    fun springGlidesWithoutOvershoot() {
        val light = TiltLight()
        light.hold(0f, 9.8f, 3f)
        var last = light.restX
        var overshoot = 0f
        var t = 3f
        // A sudden full tilt to the right edge raised.
        repeat(45) {
            light.onGravity(9.8f, 0f, 0.02f); light.onGravity(9.8f, 0f, 0.0133f)
            val (x, _) = light.step(1f / 30f, t)
            t += 1f / 30f
            assertTrue("never jumps more than a step's worth", abs(x - last) < 0.2f)
            last = x
            // The target itself eases back as the baseline re-centres; measure past it.
            overshoot = maxOf(overshoot, x - (light.restX + light.target().first))
        }
        assertTrue("light moved right", last > light.restX + 0.3f)
        assertTrue("overshoot stays small: $overshoot", overshoot < 0.03f)
    }

    @Test
    fun noSensorMeansGentleDrift() {
        val light = TiltLight()
        val a = light.step(1f / 30f, 0f)
        var b = a
        var t = 0f
        repeat(300) { t += 1f / 30f; b = light.step(1f / 30f, t) }
        assertTrue("drift moves the light", hypot(b.first - a.first, b.second - a.second) > 0.05f)
        for (s in 0..600) {
            val (dx, dy) = TiltLight.drift(s * 0.5f)
            assertTrue(abs(dx) <= 0.38f && abs(dy) <= 0.21f)
        }
    }

    @Test
    fun gyroNudgeFadesAway() {
        val light = TiltLight()
        light.hold(0f, g, 3f)
        light.onGyro(0f, -3f, 0.05f)
        assertTrue(light.target().first > 0.05f)
        var t = 3f
        repeat(60) { t += 1f / 30f; light.onGravity(0f, g, 1f / 30f); light.step(1f / 30f, t) }
        assertEquals(0f, light.target().first, 0.01f)
    }

    @Test
    fun screenAxesFollowDisplayRotation() {
        assertEquals(Pair(1f, 2f), TiltLight.screenAxes(1f, 2f, 0))
        assertEquals(Pair(-2f, 1f), TiltLight.screenAxes(1f, 2f, 1))
        assertEquals(Pair(-1f, -2f), TiltLight.screenAxes(1f, 2f, 2))
        assertEquals(Pair(2f, -1f), TiltLight.screenAxes(1f, 2f, 3))
    }

    @Test
    fun badInputsStayFinite() {
        val light = TiltLight()
        light.onGravity(Float.MAX_VALUE, -Float.MAX_VALUE, 10f)
        light.onGyro(1e6f, -1e6f, 5f)
        val (x, y) = light.step(5f, 1e6f)
        assertTrue(x.isFinite() && y.isFinite())
        assertTrue(hypot(light.target().first, light.target().second) <= 0.7f + 1e-4f)
    }
}
