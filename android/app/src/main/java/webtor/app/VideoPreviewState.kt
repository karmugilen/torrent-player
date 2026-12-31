package webtor.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

@Composable
fun rememberVideoPreviews(entry: DownloadEntry, fileIndex: Int? = null): List<Bitmap>? {
    val repository = (LocalContext.current.applicationContext as WebtorApp).thumbnails
    val owner = LocalLifecycleOwner.current
    val video = previewVideo(entry, fileIndex)
    val identity = video?.let { ThumbnailRepository.cacheKey(entry, it) }
    val latest by rememberUpdatedState(entry)
    var frames by remember(identity) { mutableStateOf(repository.cached(entry, video?.index)) }
    LaunchedEffect(identity, video?.isVerifiedComplete, entry.complete, entry.paused, entry.engineId, owner) {
        if (video == null) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val since = android.os.SystemClock.elapsedRealtime()
            while (true) {
                val current = latest
                val next = repository.previews(current, video.index)
                if (next.isNotEmpty()) frames = next else if (frames == null) frames = emptyList()
                if (next.size >= 3) break
                if (current.directPlay && current.paused) break
                if ((!current.directPlay && previewVideo(current, video.index)?.isVerifiedComplete == true) ||
                    current.engineId == null) break
                // Paused fetches nothing new, but the engine may still be reading
                // the saved frames (Direct Play cache or downloaded pieces): look until they show.
                if (current.paused && next.isNotEmpty()) break
                // Waiting for the engine's keyframe: look again soon, most of all in the first minute.
                val fresh = android.os.SystemClock.elapsedRealtime() - since < 60_000L
                delay(when {
                    next.isEmpty() -> if (current.paused) 5_000L else if (fresh) 400L else 1_500L
                    next.size < 3 && fresh -> 1_500L
                    else -> 4_000L
                })
            }
        }
    }
    return frames
}

/**
 * The first video's three pictures to swipe through, for one video or a pack.
 */
@Composable
fun EpisodeVideoPreview(
    entry: DownloadEntry,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    tvSlideable: Boolean = false,
    /** Drawn on top of the pictures. */
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    // Always the first video's 3 frames, for a pack too.
    val frames = rememberVideoPreviews(entry, firstPreviewVideo(entry)?.index)
    Box(modifier) {
        VideoPreviewPager(entry, frames, Modifier.fillMaxSize(), large, tvSlideable)
        overlay()
    }
}
