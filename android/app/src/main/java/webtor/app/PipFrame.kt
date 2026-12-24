package webtor.app

import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the video view goes inside the picture-in-picture window. Pure, so it is unit tested. */
object PipFrame {
    data class Place(val x: Int, val y: Int, val width: Int, val height: Int)

    /**
     * The video buffer keeps its full-size shape in PiP, black bars included, so mpv never has
     * to reallocate and redraw during the switch (that showed a frame at the wrong scale).
     * Instead the view is made larger than the window until the picture inside the bars
     * covers it; the bars fall outside and are clipped.
     */
    fun place(windowW: Int, windowH: Int, bufferW: Int, bufferH: Int, videoAspect: Double): Place {
        if (windowW <= 0 || windowH <= 0 || bufferW <= 0 || bufferH <= 0 || videoAspect <= 0) {
            return Place(0, 0, windowW.coerceAtLeast(0), windowH.coerceAtLeast(0))
        }
        // The picture inside the buffer, as mpv's best fit draws it.
        val pictureW = minOf(bufferW.toDouble(), bufferH * videoAspect)
        val pictureH = minOf(bufferH.toDouble(), bufferW / videoAspect)
        val sx = windowW / pictureW
        val sy = windowH / pictureH
        // Same shape but for rounding: cover, so no hairline of the bars shows. Another shape
        // (wider than Android allows for PiP, or the window not resized yet): show it whole.
        val scale = if (abs(sx / sy - 1) < 0.03) maxOf(sx, sy) else minOf(sx, sy)
        val w = (bufferW * scale).roundToInt()
        val h = (bufferH * scale).roundToInt()
        return Place(((windowW - w) / 2.0).roundToInt(), ((windowH - h) / 2.0).roundToInt(), w, h)
    }
}
