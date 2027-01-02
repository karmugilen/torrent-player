package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRamTest {
    private val mib = 1024L * 1024
    private val gib = 1024 * mib

    private fun memory(
        total: Long = 12 * gib,
        free: Long = 6 * gib,
        low: Boolean = false,
        swap: Long? = gib,
        swapTotal: Long? = null,
    ) = PlaybackRam.Memory(total, free, 300 * mib, low, swap, swapTotal)

    private fun PlaybackRam.Governor.at(second: Int, memory: PlaybackRam.Memory, metered: Boolean = false, held: Long = 0) =
        next(memory, held, 1, metered, second * 1000L)

    @Test fun growsOneStepPerCheckUpTo512() {
        val g = PlaybackRam.Governor()
        // Tick 0 clamps only; growth starts on the next check.
        assertEquals(listOf(128, 192, 256, 384, 512), (0..4).map { g.at(it * 15, memory()) })
    }

    @Test fun usesAtMostHalfOfWhatIsFreeAfterTheReserve() {
        // reserve = max(threshold, total/10) + 64 MiB player headroom
        assertEquals(352, PlaybackRam.budgetMiB(memory(8 * gib, 768 * mib + 8 * gib / 10), 0, 1))
        assertEquals(176, PlaybackRam.budgetMiB(memory(8 * gib, 768 * mib + 8 * gib / 10), 0, 2))
        // What the buffer holds itself is not missing memory.
        assertEquals(352, PlaybackRam.budgetMiB(memory(8 * gib, 468 * mib + 8 * gib / 10), 300 * mib, 1))
    }

    @Test fun lowAvailableIgnoresHeldBytesAndDropsToFloor() {
        // availableBytes alone is under the reserve; heldBytes must not mask LMKD pressure.
        assertEquals(64, PlaybackRam.budgetMiB(memory(8 * gib, 400 * mib), 2 * gib, 1))
        val g = PlaybackRam.Governor(512)
        assertEquals(64, g.at(0, memory(8 * gib, 400 * mib), held = 2 * gib))
    }

    @Test fun shrinksAtOnceAndGrowsBackSlowly() {
        val g = PlaybackRam.Governor(512)
        assertEquals(64, g.at(0, memory(low = true)))
        assertEquals(64, g.at(15, memory()))
        assertEquals(96, g.at(60, memory()))
    }

    @Test fun smallDipsDoNotThrowLoadedVideoAway() {
        val g = PlaybackRam.Governor(512)
        assertEquals(512, g.at(0, memory(free = 6 * gib)))
        assertEquals(384, g.at(15, memory(free = 12 * gib / 10 + 880 * mib)))
    }

    @Test fun growingSwapStepsDownWithoutUpwardRatchet() {
        val g = PlaybackRam.Governor(256)
        assertEquals(256, g.at(0, memory(swap = gib)))
        assertEquals(192, g.at(15, memory(swap = gib + 200 * mib)))
        // Still pressured, but the pause holds further steps.
        assertEquals(192, g.at(30, memory(swap = gib + 200 * mib)))
        // Pause expired: another step while growth remains above the low-water baseline.
        assertEquals(128, g.at(140, memory(swap = gib + 200 * mib)))
        // Pressure clears when swap falls back near the baseline; grow after pause.
        assertEquals(128, g.at(150, memory(swap = gib + 50 * mib)))
        assertEquals(192, g.at(270, memory(swap = gib + 50 * mib)))
    }

    @Test fun sustainedSwapPressureStepsDown() {
        val swapTotal = 1024 * mib
        val g = PlaybackRam.Governor(384)
        assertEquals(384, g.at(0, memory(swap = 100 * mib, swapTotal = swapTotal)))
        assertEquals(256, g.at(15, memory(swap = 600 * mib, swapTotal = swapTotal)))
        assertEquals(256, g.at(30, memory(swap = 600 * mib, swapTotal = swapTotal)))
        assertEquals(192, g.at(150, memory(swap = 600 * mib, swapTotal = swapTotal)))
    }

    @Test fun tick0StartsAtWhatFitsWithoutShrinkCooldown() {
        val g = PlaybackRam.Governor(512)
        // First tick clamps to what fits without arming the 60s shrink pause.
        assertEquals(64, g.at(0, memory(total = 2 * gib, free = 200 * mib)))
        assertEquals(96, g.at(15, memory()))
    }

    @Test fun mobileDataKeepsTo128() {
        val g = PlaybackRam.Governor(512)
        assertEquals(128, g.at(0, memory(), metered = true))
        assertEquals(128, g.at(600, memory(), metered = true))
    }

    @Test fun readsSwapFromMeminfo() {
        assertEquals(1024L * 300, PlaybackRam.swapUsedBytes("MemTotal:  8 kB\nSwapCached: 5 kB\nSwapTotal:   1000 kB\nSwapFree:    700 kB\n"))
        assertNull(PlaybackRam.swapUsedBytes("MemTotal: 8 kB\n"))
        val stats = PlaybackRam.swapStats("SwapTotal: 2000 kB\nSwapFree: 500 kB\n")!!
        assertEquals(1500L * 1024, stats.usedBytes)
        assertEquals(2000L * 1024, stats.totalBytes)
    }

    @Test fun torrentAndPlayerBuffersAreOneBuffer() {
        // The screenshot: the player read to 0.60, the torrent is ready to 0.87.
        val parts = PlayerGestures.bufferedParts(listOf(0.45f..0.87f, 0.99f..1f), 0.5f, 0.6f)
        assertEquals(listOf(0.45f..0.87f, 0.99f..1f), parts)
        assertEquals(0.87f, PlayerGestures.bufferedUntil(parts, 0.5f))
        // The player is a little ahead of the last torrent reading.
        assertEquals(listOf(0.45f..0.62f), PlayerGestures.bufferedParts(listOf(0.45f..0.6f), 0.5f, 0.62f))
        assertEquals(0.3f, PlayerGestures.bufferedUntil(parts, 0.3f))
        assertEquals(listOf(0.5f..0.6f), PlayerGestures.bufferedParts(emptyList(), 0.5f, 0.6f))
    }

    @Test fun whatThePlayerAlreadyReadIsNotAHole() {
        // The engine freed 0.73..0.745 after the player read it.
        val ready = listOf(0.745f..0.87f)
        assertEquals(listOf(0.6f..0.87f), PlayerGestures.bufferedParts(ready, 0.6f, 0.73f, read = 0.745f, readyTo = 0.87f))
        // Really missing video stays a hole, and so does a far reading spot.
        assertEquals(listOf(0.6f..0.73f, 0.745f..0.87f), PlayerGestures.bufferedParts(ready, 0.6f, 0.73f, read = 0.73f, readyTo = 0.73f))
        assertEquals(listOf(0.1f..0.2f, 0.745f..0.87f), PlayerGestures.bufferedParts(ready, 0.1f, 0.2f, read = 0.8f, readyTo = 0.87f))
    }

    @Test fun stepsStayWithinMeteredAndAbsoluteCaps() {
        assertTrue(PlaybackRam.STEPS_MIB.first() == 64)
        assertTrue(PlaybackRam.METERED_MAX_MIB == 128)
        val g = PlaybackRam.Governor(512)
        assertEquals(128, g.at(0, memory(), metered = true))
        assertEquals(128, g.at(15, memory(), metered = true))
    }
}
