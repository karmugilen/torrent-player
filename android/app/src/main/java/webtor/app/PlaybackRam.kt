package webtor.app

/**
 * Auto RAM while the built-in player streams. It grows one step at a time up to 512 MiB, using at
 * most half of what is free after a reserve, and gives RAM back at once when the phone needs it.
 * Outside the player [autoRamCacheMiB] applies.
 */
internal object PlaybackRam {
    val STEPS_MIB = listOf(64, 96, 128, 192, 256, 384, 512)
    const val START_MIB = 128
    const val METERED_MAX_MIB = 128
    const val CHECK_MS = 15_000L
    private const val MIB = 1024L * 1024L
    /** Conservative native headroom for libmpv and friends; never spend this on the torrent cache. */
    private const val PLAYER_HEADROOM_BYTES = 64 * MIB

    data class Memory(
        val totalBytes: Long,
        val availableBytes: Long,
        val thresholdBytes: Long,
        /** A low-RAM device, or Android says memory is low right now. */
        val low: Boolean,
        /** Swap in use, null when unknown. */
        val swapUsedBytes: Long?,
        /** Total zRAM/swap size when known; used for sustained-pressure detection. */
        val swapTotalBytes: Long? = null,
    )

    /** MiB this phone can spare per torrent now. [heldBytes]: what the video buffer already holds. */
    fun budgetMiB(memory: Memory, heldBytes: Long, activeTransfers: Int): Int {
        if (memory.low || memory.totalBytes <= 0) return STEPS_MIB.first()
        val reserve = maxOf(memory.thresholdBytes, memory.totalBytes / 10) + PLAYER_HEADROOM_BYTES
        // availableBytes alone is what LMKD sees; heldBytes must not mask imminent OOM.
        if (memory.availableBytes <= reserve) return STEPS_MIB.first()
        val free = (memory.availableBytes + heldBytes - reserve).coerceAtLeast(0)
        return (minOf(memory.totalBytes / 16, free / 2) / activeTransfers.coerceAtLeast(1) / MIB).toInt()
    }

    /** Swap in use from /proc/meminfo, null when it cannot be read. */
    fun swapUsedBytes(meminfo: String): Long? = swapStats(meminfo)?.usedBytes

    data class SwapStats(val usedBytes: Long, val totalBytes: Long)

    /** Swap used and total from /proc/meminfo, null when either field is missing. */
    fun swapStats(meminfo: String): SwapStats? {
        fun kib(key: String) = Regex("(?m)^$key:\\s+(\\d+) kB").find(meminfo)?.groupValues?.get(1)?.toLongOrNull()
        val total = kib("SwapTotal") ?: return null
        val free = kib("SwapFree") ?: return null
        return SwapStats(
            usedBytes = (total - free).coerceAtLeast(0) * 1024,
            totalBytes = total.coerceAtLeast(0) * 1024,
        )
    }

    class Governor(startMiB: Int = START_MIB) {
        var sizeMiB = startMiB
            private set
        private var growAfterMs = 0L
        private var swapBase: Long? = null
        private var firstTick = true

        fun next(memory: Memory, heldBytes: Long, activeTransfers: Int, metered: Boolean, nowMs: Long): Int {
            val budget = budgetMiB(memory, heldBytes, activeTransfers)
            val cap = if (metered) METERED_MAX_MIB else STEPS_MIB.last()
            val swap = memory.swapUsedBytes
            val swapTotal = memory.swapTotalBytes
            if (swap != null) {
                val base = swapBase
                // Low-water baseline only: never ratchet upward on a zRAM spike.
                if (base == null || swap < base) swapBase = swap
            }
            val growth = swap != null && swapBase?.let { swap - it > SWAP_GROWTH_BYTES } == true
            val sustained = swap != null && swapTotal != null && swapTotal > 0 &&
                swap > swapTotal / 2
            val swapping = growth || sustained
            val fits = STEPS_MIB.lastOrNull { it <= minOf(budget, cap) } ?: STEPS_MIB.first()
            val opening = firstTick
            if (firstTick) {
                firstTick = false
                // Clamp to what fits without arming the shrink cooldown.
                sizeMiB = minOf(sizeMiB, fits)
            }
            when {
                swapping -> {
                    // Free memory can look fine while Android pushes other apps out.
                    // One step per pause window so a stuck high watermark does not
                    // cascade to the floor every 15s check.
                    if (nowMs >= growAfterMs) {
                        sizeMiB = minOf(fits, STEPS_MIB.lastOrNull { it < sizeMiB } ?: STEPS_MIB.first())
                        growAfterMs = nowMs + SWAP_PAUSE_MS
                    } else {
                        sizeMiB = minOf(sizeMiB, fits)
                    }
                }
                // A little under is noise, not pressure: shrinking throws loaded video away.
                memory.low || sizeMiB > cap || budget < sizeMiB * 4 / 5 -> {
                    if (fits < sizeMiB) sizeMiB = fits
                    // Arm the pause even when already at the floor (e.g. low-RAM).
                    growAfterMs = nowMs + SHRINK_PAUSE_MS
                }
                // First tick only clamps; growth starts on the next check.
                !opening && nowMs >= growAfterMs ->
                    STEPS_MIB.firstOrNull { it > sizeMiB }?.takeIf { it <= fits }?.let { sizeMiB = it }
            }
            return sizeMiB
        }

        private companion object {
            const val SWAP_GROWTH_BYTES = 150 * MIB
            const val SWAP_PAUSE_MS = 120_000L
            const val SHRINK_PAUSE_MS = 60_000L
        }
    }
}
