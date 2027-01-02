package webtor.app

import android.content.Context

/**
 * Learns a series' intro from the viewer: skipping the same stretch near the start of two
 * episodes of a torrent makes it the intro, offered as "Skip intro" in the others.
 */
internal object IntroSkip {
    /** A forward skip near the start of episode [file]. */
    data class Skip(val file: Int, val from: Double, val to: Double) {
        val length get() = to - from
    }

    /** Offered between [showFrom] and [showUntil]. [end] is null when the intro moves between episodes. */
    data class Intro(val showFrom: Double, val showUntil: Double, val length: Double, val end: Double?) {
        /** Where pressing at [position] goes, null while there is nothing to offer. */
        fun target(position: Double, duration: Double): Double? =
            (end ?: (position + length)).takeIf { position in showFrom..showUntil && it < duration - 1 }
    }

    /** Skips closer together than this are one skip: ten-second taps, scrubbing. */
    const val SETTLE_MS = 5_000L
    /** Time for a seek to land before its position is read. */
    const val LAND_MS = 1_000L
    private const val LATEST_START = 600.0
    private val LENGTHS = 20.0..240.0
    private const val SAME_SEC = 12.0
    private const val KEEP = 6

    fun isIntroLike(skip: Skip) = skip.from in 0.0..LATEST_START && skip.length in LENGTHS

    /** Newest last; one skip per episode. */
    fun add(skips: List<Skip>, skip: Skip): List<Skip> =
        if (isIntroLike(skip)) (skips.filter { it.file != skip.file } + skip).takeLast(KEEP) else skips

    /** The intro the newest skip agrees on with at least one other episode. */
    fun learn(skips: List<Skip>): Intro? {
        for (newest in skips.asReversed()) {
            // Same end: the intro sits at a fixed time, however late the viewer reacted.
            val sameEnd = skips.filter { kotlin.math.abs(it.to - newest.to) <= SAME_SEC }
            if (sameEnd.size >= 2) {
                // The earliest end never cuts into the episode.
                val end = sameEnd.minOf { it.to }
                val from = sameEnd.minOf { it.from }
                return Intro((from - 5).coerceAtLeast(0.0), end - 5, end - from, end)
            }
            val sameLength = skips.filter { kotlin.math.abs(it.length - newest.length) <= SAME_SEC }
            if (sameLength.size >= 2) return Intro(
                (sameLength.minOf { it.from } - 15).coerceAtLeast(0.0), sameLength.maxOf { it.from } + 30,
                sameLength.minOf { it.length }, null)
        }
        return null
    }

    private val opening = Regex("^(op|opening)\\b", RegexOption.IGNORE_CASE)
    private val introTitle = Regex("^intro\\b", RegexOption.IGNORE_CASE)

    /** The opening as marked in the file: by name, or the usual 90 seconds near the start. */
    fun fromChapters(chapters: List<PlayerGestures.Chapter>, duration: Double): Intro? {
        val parts = chapters.sortedBy { it.timeSec }.zipWithNext()
            .map { (a, b) -> Triple(a.title.trim(), a.timeSec, b.timeSec) }
            .filter { (_, from, to) -> from <= LATEST_START && from < duration / 2 && to - from in LENGTHS }
        // "Intro" often names the scene before the opening, so it comes last.
        val part = parts.firstOrNull { opening.containsMatchIn(it.first) }
            ?: parts.firstOrNull { it.third - it.second in 85.0..95.0 }
            ?: parts.firstOrNull { introTitle.containsMatchIn(it.first) }
            ?: return null
        return Intro(part.second, part.third - 5, part.third - part.second, part.third)
    }

    fun encode(skips: List<Skip>): String = skips.joinToString(";") { "${it.file},${it.from},${it.to}" }

    fun decode(raw: String?): List<Skip> = raw.orEmpty().split(';').mapNotNull { part ->
        val f = part.split(',')
        Skip(f.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null,
            f.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null,
            f.getOrNull(2)?.toDoubleOrNull() ?: return@mapNotNull null)
    }.filter(::isIntroLike)

    // Beside the torrent's audio and subtitle choice, so it is cleared and backed up with it.
    private fun prefs(context: Context) = context.getSharedPreferences("trackPrefs", Context.MODE_PRIVATE)
    fun load(context: Context, torrent: String) = decode(prefs(context).getString("$torrent:intro", null))
    fun save(context: Context, torrent: String, skips: List<Skip>) =
        prefs(context).edit().putString("$torrent:intro", encode(skips)).apply()
}
