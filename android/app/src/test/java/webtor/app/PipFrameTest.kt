package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PipFrameTest {
    /** The picture's edges in the window: left, top, right, bottom. */
    private fun picture(p: PipFrame.Place, bufferW: Int, bufferH: Int, aspect: Double): List<Double> {
        val w = minOf(bufferW.toDouble(), bufferH * aspect) * p.width / bufferW
        val h = minOf(bufferH.toDouble(), bufferW / aspect) * p.height / bufferH
        val l = p.x + (p.width - w) / 2
        val t = p.y + (p.height - h) / 2
        return listOf(l, t, l + w, t + h)
    }

    private fun assertCovers(windowW: Int, windowH: Int, bufferW: Int, bufferH: Int, aspect: Double) {
        val p = PipFrame.place(windowW, windowH, bufferW, bufferH, aspect)
        val (l, t, r, b) = picture(p, bufferW, bufferH, aspect)
        assertTrue("$p shows bars: $l $t $r $b", l < 1 && t < 1 && r > windowW - 1 && b > windowH - 1)
        assertTrue("$p cuts the picture: $l $t $r $b", l > -6 && t > -6 && r < windowW + 6 && b < windowH + 6)
        // Never distorted.
        assertEquals(bufferW.toDouble() / bufferH, p.width.toDouble() / p.height, 0.02)
    }

    @Test
    fun pictureCoversTheWindowWithoutItsBars() {
        assertCovers(678, 284, 1080, 607, 1920.0 / 804) // wide film from the page player
        assertCovers(678, 284, 2400, 1080, 1920.0 / 804) // the same from landscape full screen
        assertCovers(678, 381, 1080, 607, 16.0 / 9)
        assertCovers(381, 678, 1080, 607, 9.0 / 16) // vertical video, bars at the sides
    }

    @Test
    fun videoWiderThanPipAllowsIsShownWhole() {
        val p = PipFrame.place(678, 284, 1080, 607, 3.5)
        val (l, t, r, b) = picture(p, 1080, 607, 3.5)
        assertTrue(l > -1 && t > -1 && r < 679 && b < 285)
    }

    @Test
    fun unknownSizesFillTheWindow() {
        assertEquals(PipFrame.Place(0, 0, 678, 284), PipFrame.place(678, 284, 0, 0, 2.0))
        assertEquals(PipFrame.Place(0, 0, 678, 284), PipFrame.place(678, 284, 1080, 607, 0.0))
    }
}
