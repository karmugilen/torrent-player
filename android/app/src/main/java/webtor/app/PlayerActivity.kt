package webtor.app

import webtor.app.PlayerGestures.Drag
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.roundToInt

/** Picture size in the built-in player, remembered between videos. */
enum class PlayerAspect(val label: String, val detail: String) {
    FIT("Best fit", "Whole picture, bars if needed"), CROP("Crop", "Fill the screen, edges cut"),
    STRETCH("Stretch", "Fill the screen, shape ignored"), R16_9("16:9", "Show as widescreen"),
    R4_3("4:3", "Show as classic TV");

    fun next(): PlayerAspect = entries[(ordinal + 1) % entries.size]

    companion object {
        private const val KEY = "playerAspect"
        fun load(context: Context): PlayerAspect =
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(KEY, null)
                ?.let { name -> entries.firstOrNull { it.name == name } } ?: FIT
        fun save(context: Context, value: PlayerAspect) {
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString(KEY, value.name).apply()
        }
    }
}

/** Settings flag for the built-in mpv player (experimental, on by default in this test build). */
object BuiltInPlayer {
    private const val KEY = "builtInPlayer"
    fun enabled(context: Context): Boolean =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(KEY, Policy.settings.builtInPlayer.default)
    /** False until the user picked built-in or external once (asked on first open). */
    fun chosen(context: Context): Boolean =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).contains(KEY)
    fun setEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
    }
    // Off by default, as in mpvEx.
    fun rememberBrightness(context: Context): Boolean =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("rememberBrightness", Policy.settings.rememberBrightness.default)
    fun setRememberBrightness(context: Context, value: Boolean) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("rememberBrightness", value).apply()
    }
    /** Level last set in the player, or -1 when none was saved. */
    fun savedBrightness(context: Context): Float =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).getFloat("savedBrightness", -1f)
    fun setSavedBrightness(context: Context, value: Float) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putFloat("savedBrightness", value).apply()
    }
}

/**
 * Built-in player on libmpv. It accepts the same intent the app sends to
 * external players (data, position, video_list, subs) and returns the same
 * result (data, position, duration), so resume and leases work unchanged.
 */
class PlayerActivity : ComponentActivity(), MPVLib.EventObserver {
    companion object {
        /** The libmpv instance is process-wide; only its current owner may tear it down. */
        @Volatile private var owner: PlayerActivity? = null
        /** mpv's warnings and errors in logcat (tag webtor-mpv); without it player failures are silent. */
        private val mpvLog = MPVLib.LogObserver { prefix, level, text ->
            when {
                level <= MPVLib.MPV_LOG_LEVEL_ERROR -> android.util.Log.e("webtor-mpv", "[$prefix] ${text.trimEnd()}")
                level <= MPVLib.MPV_LOG_LEVEL_WARN -> android.util.Log.w("webtor-mpv", "[$prefix] ${text.trimEnd()}")
            }
        }
        /** Calls share it; only create and destroy take it alone, so one slow call never blocks another. */
        private val lock = java.util.concurrent.locks.ReentrantReadWriteLock()
        private val commands = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "mpv-commands") }

        /**
         * Tapping a torrent whose video is playing in the small window brings that player
         * back full size, still playing, with its page, like YouTube. False when there is none.
         */
        /** Page to show under the next player when one page player hands over to another. */
        @Volatile private var nextDetailKey: String? = null
        @Volatile private var nextDetailAt = 0L
        /** The next player started within a few seconds shows [key]'s page under the video. */
        /** A live player shows torrent [key]. */
        fun playing(key: String): Boolean = owner?.let { it.torrentKey == key && it.alive && !it.finishing } == true
        fun showPageFor(key: String) { nextDetailKey = key; nextDetailAt = android.os.SystemClock.elapsedRealtime() }
        fun takeNextDetailKey(): String? {
            val key = nextDetailKey; nextDetailKey = null
            return key?.takeIf { android.os.SystemClock.elapsedRealtime() - nextDetailAt < 30_000 }
        }

        fun expandIfPlaying(context: Context, key: String): Boolean {
            val p = owner ?: return false
            if (p.detailKey != key || !p.alive || p.finishing || p.isFinishing || !p.inPip.value) return false
            android.util.Log.i("webtor-player", "card tap: expanding the small window for $key")
            // Started from itself, inside its own small-window task: Android expands that task
            // to full screen and hands the intent to the running player (singleTop), no reload.
            val ok = runCatching {
                p.startActivity(Intent(p, PlayerActivity::class.java)
                    .putExtra("expand_only", true)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }.onFailure { android.util.Log.w("webtor-player", "expand from small window failed", it) }.isSuccess
            if (!ok) {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                return runCatching { am.moveTaskToFront(p.taskId, 0) }.isSuccess
            }
            return true
        }
    }

    @Volatile private var alive = false

    /** Run [block] on mpv only while this activity owns a live instance (else null). Not from mpv's own callbacks. */
    private inline fun <T> mpv(block: () -> T): T? = lock.read { if (alive) block() else null }

    /**
     * Same as [mpv] but off the UI thread, in order. Buttons and gestures use this:
     * mpv commands wait for the player core, which can be busy reading a slow stream,
     * and waiting on the UI thread made taps look dead.
     */
    private fun mpvSend(block: () -> Unit) { commands.execute { mpv(block) } }

    /** Destroy the native mpv instance if this activity still owns it. Caller must hold [lock].write. */
    private fun destroyNativeIfOwned() {
        if (owner !== this) return
        alive = false
        // Waits for any callback in progress, so none runs for this activity afterwards.
        runCatching { MPVLib.removeObserver(this) }
        runCatching { MPVLib.setPropertyString("vo", "null") }
        runCatching { MPVLib.setOptionString("force-window", "no") }
        runCatching { MPVLib.detachSurface() }
        runCatching { MPVLib.destroy() }
        owner = null
    }

    /**
     * Release the player once. By default runs MPVLib.destroy() off the main thread so
     * pressing Back on a stalled torrent never freezes or ANRs the UI. Pass [sync] = true
     * when another PlayerActivity is about to call MPVLib.create().
     */
    private fun teardown(sync: Boolean = false) {
        loadJob?.cancel()
        switchJob?.cancel()
        alive = false
        if (sync) {
            lock.write { destroyNativeIfOwned() }
        } else {
            commands.execute { lock.write { destroyNativeIfOwned() } }
        }
    }

    private data class Item(val uri: Uri, val name: String)

    private var items: List<Item> = emptyList()
    private var subtitles: List<Uri> = emptyList()
    private var startSeconds = 0.0
    private var firstFileLoaded = false
    /** Playlist place of the video picked to play; its sidecar subtitles come with the intent. */
    private var startIndex = 0
    /** Library key of the torrent playing, for per-torrent audio and subtitle choices. */
    private var torrentKey: String? = null
    /** Episode end reached and handled (saved, card shown or player closed). */
    private var endHandled = false
    /** Playlist place of the next episode while the "Up next" card shows. */
    private val nextCard = mutableStateOf<Int?>(null)
    private var finishing = false

    /**
     * Opened from a torrent's page: portrait shows the video at the top with the page
     * below it, like YouTube; landscape or the fullscreen button makes the same player
     * fill the screen (one mpv, nothing reloads).
     */
    private var detailKey: String? = null
    private val isTv by lazy { isTvDevice() }
    private val pageMode get() = detailKey != null && !isTv
    /** On landscape tablets, Fullscreen toggles split-screen vs 100% fullscreen without rotating. */
    private val tabletFullscreen = mutableStateOf(false)
    private fun isTablet(): Boolean = !isTv && resources.configuration.smallestScreenWidthDp >= 600
    /** After the fullscreen buttons force a side, follow the sensor again once the phone is turned that way: 1 portrait, 2 landscape. */
    @Volatile private var unlockWhen = 0
    private val orientationListener by lazy {
        object : android.view.OrientationEventListener(this) {
            override fun onOrientationChanged(deg: Int) {
                val want = unlockWhen
                if (deg < 0 || want == 0) return
                val portrait = deg < 25 || deg > 335
                val land = deg in 65..115 || deg in 245..295
                if ((want == 1 && portrait) || (want == 2 && land && autoRotate())) {
                    unlockWhen = 0
                    runOnUiThread { if (!rotationLocked.value) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER }
                }
            }
        }
    }
    private fun autoRotate(): Boolean =
        android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    private fun isLandscape() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun setFullscreen(on: Boolean) {
        if (isTablet() && isLandscape()) {
            tabletFullscreen.value = on
            return
        }
        rotationLocked.value = false
        unlockWhen = if (on) 2 else 1
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private val castExitDialog = mutableStateOf(false)

    private fun confirmExit() {
        if (!isTv && pageMode) (application as WebtorApp).session.closeFiles()
        close()
    }

    /** Back: fullscreen goes back to the page; the page closes the video and goes to the library. */
    private fun back() {
        if (isTv || !pageMode) {
            if (cast.tv.value != null) { castExitDialog.value = true; return }
            return close()
        }
        if (isTablet() && isLandscape()) {
            if (tabletFullscreen.value) { tabletFullscreen.value = false; return }
            if (cast.tv.value != null) { castExitDialog.value = true; return }
            (application as WebtorApp).session.closeFiles()
            return close()
        }
        if (isLandscape()) { setFullscreen(false); return }
        if (cast.tv.value != null) { castExitDialog.value = true; return }
        // The page and the video leave together, like leaving a detail page.
        (application as WebtorApp).session.closeFiles()
        close()
    }

    /** A file tapped in the page below the video: switch in place when it is in this playlist. */
    private fun playFile(index: Int) {
        val app = application as WebtorApp
        val entry = app.session.ui.value.library.find { it.key == detailKey } ?: return
        val name = entry.files.find { it.index == index }?.name
        val at = items.indexOfFirst { torrentOf(it.uri)?.second == index || (name != null && it.name == name) }
        if (at >= 0) {
            switchTo(at)
            return
        }
        detailKey?.let { showPageFor(it) }
        close()
        app.session.play(entry, index)
    }

    private val title = mutableStateOf("")
    private val position = mutableDoubleStateOf(0.0)
    private val duration = mutableDoubleStateOf(0.0)
    private val cached = mutableDoubleStateOf(0.0)
    private val paused = mutableStateOf(false)
    /** Opening, data, seek and length waits: the rules live in [PlaybackGate]. */
    private val waits = mutableStateOf(PlaybackGate.View())
    private val gate = PlaybackGate { waits.value = it }
    private fun obey(commands: List<PlaybackGate.Command>?) = commands?.forEach { c ->
        if (casting && !castPhoneWatch.value && c == PlaybackGate.Command.PLAY) return@forEach
        if (casting && castPhoneWatch.value && c == PlaybackGate.Command.PLAY && paused.value) return@forEach
        mpvSend { MPVLib.setPropertyBoolean("pause", c == PlaybackGate.Command.PAUSE) }
    }
    private var lengthReported: Uri? = null
    /** Tell the engine once per file that the length is known, so it stops fetching the index first. */
    private fun reportLength() {
        val uri = items.getOrNull(playlistPos.intValue)?.uri ?: return
        if (uri == lengthReported) return
        lengthReported = uri
        val (id, index) = torrentOf(uri) ?: return
        lifecycleScope.launch(Dispatchers.IO) { runCatching { (application as WebtorApp).engineClient.lengthKnown(id, index) } }
    }
    private val playlistPos = mutableIntStateOf(0)

    // ---- Casting: this screen becomes the TV's remote, mpv waits paused (or mirrors in Dual Watch) ----

    private val cast by lazy {
        TvCast(applicationContext, lifecycleScope, onStatus = status@{ status ->
            if (switching) return@status // still about the episode being left
            status.position?.let { position.doubleValue = it }
            status.duration?.let { duration.doubleValue = it }
            val stopped = status.state != "PLAYING"
            if (paused.value != stopped) {
                paused.value = stopped
                if (castPhoneWatch.value) {
                    mpvSend { MPVLib.setPropertyBoolean("pause", stopped) }
                    if (!stopped && !castPhoneMuted.value) requestAudioFocus() else abandonAudioFocus()
                }
                updateMediaSessionState()
            }
        }, onEnded = { if (!switching) onEpisodeEnd() }, onLost = { why ->
            leaveCast(resumeOnPhone = false)
            why?.let { android.widget.Toast.makeText(this, it, android.widget.Toast.LENGTH_LONG).show() }
        })
    }
    /** Also read from mpv's own thread. */
    @Volatile private var casting = false
    private val castPhoneWatch = mutableStateOf(false)
    private val castPhoneMuted = mutableStateOf(true)
    private var castLease: AutoCloseable? = null

    private fun startCast(tv: DlnaTv, from: Double = position.doubleValue) {
        val item = items.getOrNull(playlistPos.intValue) ?: return
        val target = fileOf(item)
        val entry = target?.first
        val file = target?.second
        if (file == null || file.length <= 0) {
            android.widget.Toast.makeText(this, getString(R.string.cast_not_this_video), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val nextLease = entry?.let { (application as WebtorApp).playbackLeases.acquire(it.key) }
        castLease?.close()
        castLease = nextLease
        casting = true
        castPhoneWatch.value = false
        castPhoneMuted.value = true
        resumeAfterFocusLoss = false
        mpvSend {
            MPVLib.setPropertyBoolean("pause", true)
            MPVLib.setPropertyBoolean("mute", true)
        }
        abandonAudioFocus()
        paused.value = false
        val knownDuration = duration.doubleValue.takeIf { it > 0 }
            ?: file.playbackDurationMs.takeIf { it > 0 }?.div(1000.0)
        cast.play(tv, TvCast.Video(item.uri, item.name, file.length, mimeFor(file.name), knownDuration), from)
        updateMediaSessionState()
        updatePip()
    }

    private fun setCastPhoneWatch(watch: Boolean) {
        if (!casting) return
        if (watch) {
            castPhoneWatch.value = true
            val at = position.doubleValue
            val muted = castPhoneMuted.value
            val isPaused = paused.value
            mpvSend {
                if (at > 0) {
                    MPVLib.command(arrayOf("seek", "%.3f".format(java.util.Locale.ROOT, at), "absolute+keyframes"))
                }
                MPVLib.setPropertyBoolean("mute", muted)
                MPVLib.setPropertyBoolean("pause", isPaused)
            }
            if (!muted && !isPaused) requestAudioFocus() else abandonAudioFocus()
        } else {
            castPhoneWatch.value = false
            resumeAfterFocusLoss = false
            mpvSend {
                MPVLib.setPropertyBoolean("pause", true)
                MPVLib.setPropertyBoolean("mute", true)
            }
            abandonAudioFocus()
        }
    }

    private fun toggleCastPhoneMute() {
        if (!casting) return
        val muted = !castPhoneMuted.value
        castPhoneMuted.value = muted
        mpvSend { MPVLib.setPropertyBoolean("mute", muted) }
        if (!muted && castPhoneWatch.value && !paused.value) {
            requestAudioFocus()
        } else if (muted) {
            resumeAfterFocusLoss = false
            abandonAudioFocus()
        }
    }

    /** Back to the phone: either resume regularly where the TV was or stay paused. */
    private fun leaveCast(resumeOnPhone: Boolean) {
        castExitDialog.value = false
        castLease?.close()
        castLease = null
        if (!casting) return
        val wasDualWatch = castPhoneWatch.value
        val wasPlaying = !paused.value
        val at = position.doubleValue
        casting = false
        castPhoneWatch.value = false
        castPhoneMuted.value = true
        savePosition()
        mpvSend { MPVLib.setPropertyBoolean("mute", false) }
        if (resumeOnPhone && wasPlaying) {
            if (at > 0 && !wasDualWatch) {
                gate.seekRequested()
                mpvSend {
                    MPVLib.command(arrayOf("seek", "%.3f".format(java.util.Locale.ROOT, at), "absolute+keyframes"))
                }
            }
            paused.value = false
            requestAudioFocus()
            mpvSend { MPVLib.setPropertyBoolean("pause", false) }
        } else {
            paused.value = true
            mpvSend { MPVLib.setPropertyBoolean("pause", true) }
            if (at > 0 && !wasDualWatch) seekTo(at)
        }
        updateMediaSessionState()
        updatePip()
    }

    /** True when the latest touch began on a system gesture edge (home pill, status bar). */
    private var edgeTouch = false

    /**
     * Swiping up from the home pill or down from the top belongs to the system.
     * The gesture layer ignores touches that start there, so they cannot seek,
     * change volume or pop up the time overlay; buttons there still work.
     */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            val h = window.decorView.height.toFloat()
            val minEdge = 40 * resources.displayMetrics.density
            val g = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
                ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemGestures())
            val bottom = maxOf(minEdge, (g?.bottom ?: 0).toFloat())
            val top = maxOf(minEdge * 0.6f, (g?.top ?: 0).toFloat())
            edgeTouch = h > 0 && (ev.y >= h - bottom || ev.y <= top)
        }
        // Buttons near the edges still get the touch; only the gesture layer skips it.
        return super.dispatchTouchEvent(ev)
    }

    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        detailKey = if (isTv) null else intent.getStringExtra("detail_key")
        if (BuiltInPlayer.rememberBrightness(this)) BuiltInPlayer.savedBrightness(this).takeIf { it >= 0f }?.let { saved ->
            window.attributes = window.attributes.apply { screenBrightness = saved }
        }
        requestedOrientation = if (pageMode) ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (pageMode) orientationListener.takeIf { it.canDetectOrientation() }?.enable()
        if (pageMode && Build.VERSION.SDK_INT >= 34) {
            // In and out with no slide: the page player stands in for the detail page.
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        readIntent(intent)
        if (isFinishing) return // no video to play
        initMediaSessionAndAudioFocus()
        startMpv()
        androidx.core.content.ContextCompat.registerReceiver(this, pipReceiver, android.content.IntentFilter(pipAction),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            becomingNoisyReceiver,
            android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        getSystemService(android.hardware.display.DisplayManager::class.java).registerDisplayListener(screenTurned, null)
        // Paused video needs neither the CPU nor the radio: the session lets both sleep.
        lifecycleScope.launch {
            snapshotFlow { !paused.value || waits.value.waitingForLength }.distinctUntilChanged()
                .collect { if (!finishing) (application as WebtorApp).playbackLeases.setPlaying(this@PlayerActivity, it) }
        }
        // Auto RAM follows the phone's free memory while a video is open.
        lifecycleScope.launch {
            val session = (application as WebtorApp).session
            while (alive && !finishing) {
                items.getOrNull(playlistPos.intValue)?.let(::fileOf)?.let { (entry, _) -> session.tunePlaybackRam(entry.key) }
                kotlinx.coroutines.delay(PlaybackRam.CHECK_MS)
            }
        }
        // Save playback position every 10 s in PiP and every 20 s during normal playback so a crash
        // or OS process kill never loses more than a few seconds.
        lifecycleScope.launch {
            var ticks = 0
            while (alive && !finishing) {
                kotlinx.coroutines.delay(10_000)
                ticks++
                if (!paused.value && position.doubleValue > 0.0 && (inPip.value || ticks % 2 == 0)) {
                    savePosition()
                }
            }
        }

        setContent {
            val app = application as WebtorApp
            // Only the theme here: the whole library state changes every second with download
            // stats, and the player (most of all in picture in picture) must not redraw for it.
            val look by remember {
                app.session.ui.map { Look(it.darkTheme, it.appTheme, it.reducedEffects, it.dynamicColors) }
                    .distinctUntilChanged()
            }.collectAsState(app.session.ui.value.let { Look(it.darkTheme, it.appTheme, it.reducedEffects, it.dynamicColors) })
            val cfg = androidx.compose.ui.platform.LocalConfiguration.current
            val landscape = cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val tabletSplit = pageMode && !isTv && cfg.smallestScreenWidthDp >= 600 &&
                landscape && !tabletFullscreen.value && !inPip.value
            val full = !pageMode || inPip.value || (landscape && !tabletSplit)
            LaunchedEffect(full) {
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    if (full) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
                }
            }
            GaleTheme(dark = look.dark, theme = look.theme, reducedEffects = look.reduced, dynamicColors = look.dynamic) {
                // How far the page has pushed the video up: 0 (all shown) down to minus its height.
                // The video scrolls away with the page and comes back when the list is at its top.
                val shift = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
                LaunchedEffect(full, tabletSplit) { shift.floatValue = 0f }
                androidx.compose.foundation.layout.BoxWithConstraints(
                    Modifier.fillMaxSize()
                        .background(if (full) Color.Black else MaterialTheme.colorScheme.background)
                        // The bar's room is kept even while it is hidden: coming back from PiP the
                        // video must not start under it and then jump down.
                        .then(if (full) Modifier else Modifier.background(Color.Black)
                            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility))
                        .clipToBounds(),
                ) {
                    val playerH = constraints.maxWidth * 9f / 16f
                    val scroll = remember(playerH) {
                        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset,
                                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                                if (available.y >= 0) return androidx.compose.ui.geometry.Offset.Zero
                                val next = (shift.floatValue + available.y).coerceAtLeast(-playerH)
                                val used = next - shift.floatValue; shift.floatValue = next
                                return androidx.compose.ui.geometry.Offset(0f, used)
                            }
                            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
                                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                                if (available.y <= 0) return androidx.compose.ui.geometry.Offset.Zero
                                val next = (shift.floatValue + available.y).coerceAtMost(0f)
                                val used = next - shift.floatValue; shift.floatValue = next
                                return androidx.compose.ui.geometry.Offset(0f, used)
                            }
                        }
                    }
                    // Single Layout node keeps the SurfaceView alive across phone portrait,
                    // tablet landscape split-screen, and fullscreen without rebuilding mpv.
                    androidx.compose.ui.layout.Layout(
                        modifier = Modifier.fillMaxSize().then(if (full || tabletSplit) Modifier else Modifier.nestedScroll(scroll)),
                        content = {
                            Box(Modifier.clipToBounds()) {
                                androidx.compose.material3.MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme(
                                    primary = Color.White, onPrimary = Color.Black,
                                )) { PlayerScreen(
                                    surface = { SurfaceView(it).apply {
                                        holder.addCallback(surfaceCallback)
                                        videoView = this
                                        // Keep the PiP hint on the video's real place on screen. A layout
                                        // listener is not enough: it misses the parent moving (status bar
                                        // back after PiP, page scroll), and PiP then zoomed on the wrong spot.
                                        viewTreeObserver.addOnPreDrawListener { trackPipHint(); true }
                                    } },
                                    onBack = ::back,
                                    compact = !full,
                                    tabletSplit = tabletSplit,
                                ) }
                            }
                            if (!full) {
                                // The detail page sits below the video on phones and to the right on landscape tablets.
                                // Slice only this torrent + error + deleteRequest so unrelated library updates don't recompose.
                                val detail by remember(detailKey) {
                                    app.session.ui.map { s ->
                                        DetailSlice(
                                            entry = s.library.find { it.key == detailKey },
                                            error = s.error,
                                            deleteRequest = s.deleteRequest?.takeIf { it.key == detailKey },
                                        )
                                    }.distinctUntilChanged()
                                }.collectAsState(
                                    initial = app.session.ui.value.let { s ->
                                        DetailSlice(
                                            entry = s.library.find { it.key == detailKey },
                                            error = s.error,
                                            deleteRequest = s.deleteRequest?.takeIf { it.key == detailKey },
                                        )
                                    },
                                )
                                val entry = detail.entry
                                Box(Modifier.background(MaterialTheme.colorScheme.background)) {
                                    if (entry != null) TorrentFilesScreen(
                                        entry = entry,
                                        error = detail.error,
                                        onBack = ::back,
                                        onPlay = ::playFile,
                                        onToggleFile = { index -> app.session.toggleDownloadFile(entry.key, index) },
                                        onPause = { app.session.pause(entry) },
                                        onResume = { app.session.resume(entry) },
                                        onDrop = { app.session.drop(entry) },
                                        onDelete = { app.session.requestDelete(entry) },
                                        embedded = true,
                                        playingIndex = items.getOrNull(playlistPos.intValue)?.let { fileOf(it)?.second?.index },
                                    )
                                }
                                detail.deleteRequest?.let { req ->
                                    DeleteDialog(
                                        title = req.title,
                                        onKeepFiles = {
                                            app.session.closeFiles()
                                            close()
                                            app.session.deleteKeep()
                                        },
                                        onEraseFiles = {
                                            app.session.closeFiles()
                                            close()
                                            app.session.deleteErase()
                                        },
                                        onDismiss = app.session::dismissDelete,
                                    )
                                }
                            }
                        },
                    ) { measurables, c ->
                        val w = c.maxWidth
                        val h = c.maxHeight
                        when {
                            full -> {
                                val player = measurables[0].measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                                layout(w, h) { player.place(0, 0) }
                            }
                            tabletSplit -> {
                                val leftW = (w * 0.60f).toInt().coerceAtLeast(1)
                                val rightW = (w - leftW).coerceAtLeast(0)
                                val player = measurables[0].measure(androidx.compose.ui.unit.Constraints.fixed(leftW, h))
                                val detail = measurables.getOrNull(1)?.measure(androidx.compose.ui.unit.Constraints.fixed(rightW, h))
                                layout(w, h) {
                                    player.place(0, 0)
                                    detail?.place(leftW, 0)
                                }
                            }
                            else -> {
                                val ph = (w * 9f / 16f).toInt().coerceIn(1, h)
                                val shown = (ph + shift.floatValue).toInt().coerceIn(0, ph)
                                val player = measurables[0].measure(androidx.compose.ui.unit.Constraints.fixed(w, ph))
                                val detail = measurables.getOrNull(1)?.measure(androidx.compose.ui.unit.Constraints.fixed(w, (h - shown).coerceAtLeast(0)))
                                layout(w, h) {
                                    player.place(0, shown - ph)
                                    detail?.place(0, shown)
                                }
                            }
                        }
                    }
                    val activeCastTv = cast.tv.value
                    if (castExitDialog.value && activeCastTv != null) {
                        CastExitDialog(
                            tvName = activeCastTv.name,
                            onPlayOnPhone = {
                                castExitDialog.value = false
                                cast.stop()
                                leaveCast(resumeOnPhone = true)
                            },
                            onStopAndExit = {
                                castExitDialog.value = false
                                cast.stop()
                                leaveCast(resumeOnPhone = false)
                                confirmExit()
                            },
                            onDismiss = { castExitDialog.value = false },
                        )
                    }
                }
            }
        }
        updatePip() // so leaving the app goes straight to picture in picture
    }

    @Suppress("DEPRECATION")
    private fun readIntent(intent: Intent) {
        val data = intent.data ?: run { finish(); return }
        val name = intent.getStringExtra("title") ?: data.lastPathSegment.orEmpty()
        val list = intent.getParcelableArrayExtra("video_list")?.mapNotNull { it as? Uri }.orEmpty()
        val names = intent.getStringArrayExtra("video_list.name")
        items = if (list.isEmpty()) listOf(Item(data, name)) else {
            val all = list.mapIndexed { i, u -> Item(u, names?.getOrNull(i) ?: u.lastPathSegment.orEmpty()) }
            // The whole run of episodes, starting at the chosen one, so Previous works too.
            val at = all.indexOfFirst { it.uri == data }
            if (at < 0) listOf(Item(data, name)) else { startIndex = at; all }
        }
        subtitles = intent.getParcelableArrayExtra("subs")?.mapNotNull { it as? Uri }.orEmpty()
        startSeconds = (intent.extras?.get("position") as? Number)?.toLong()?.div(1000.0) ?: 0.0
        torrentKey = intent.getStringExtra("detail_key") ?: intent.getStringExtra("entry_key")
        playlistPos.intValue = startIndex
        introJob?.cancel(); introFrom = null
        loadIntro()
        title.value = items[startIndex].name
    }

    /** mpv opens http directly; content URIs go through a descriptor mpv closes itself. */
    /**
     * External subtitles, fetched to a local file first, each given to mpv once whole.
     * mpv loads a subtitle in one go and does nothing else meanwhile: a torrent .srt not
     * downloaded yet held the first frame, play and seek for 40 s.
     */
    private fun addSubtitles(subs: List<Uri>) {
        if (subs.isEmpty()) return
        val episode = playlistPos.intValue
        lifecycleScope.launch(Dispatchers.IO) {
            // A kept subtitle choice picks the track once all are in; else the first file is shown.
            val kept = trackPref("sub") != null
            val dir = java.io.File(cacheDir, "player-subs").apply { deleteRecursively(); mkdirs() }
            subs.forEachIndexed { i, uri ->
                val name = (uri.lastPathSegment ?: "sub$i").substringAfterLast('/').ifBlank { "sub$i" }
                val file = java.io.File(dir, "$i-" + name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                val ok = runCatching {
                    val stream = if (uri.scheme == "http" || uri.scheme == "https") java.net.URL(uri.toString()).openStream()
                        else if (PlaybackProvider.isOwn(uri)) PlaybackProvider.openInApp(application as WebtorApp, uri)
                        else contentResolver.openInputStream(uri)
                    stream?.use { input ->
                        val raw = input.readBytes()
                        file.writeBytes(normalizeSubtitleBytes(raw, name))
                    } != null
                }.getOrDefault(false)
                if (!ok || !alive || episode != playlistPos.intValue) return@forEachIndexed
                mpvSend { MPVLib.command(arrayOf("sub-add", file.path, if (i == 0 && !kept) "select" else "auto")) }
            }
            if (kept && alive && episode == playlistPos.intValue) applyTrackPrefs(listOf("sub"))
        }
    }

    private fun mpvPath(uri: Uri): String = when (uri.scheme) {
        "content" -> try {
            contentResolver.openFileDescriptor(uri, "r")?.let { "fdclose://${it.detachFd()}" } ?: uri.toString()
        } catch (_: Exception) { uri.toString() }
        else -> uri.toString()
    }

    private fun startMpv() {
        // A previous player still open (e.g. left in picture in picture) must finish first,
        // and its native mpv handle must be completely destroyed before MPVLib.create().
        val prev = owner?.takeIf { it !== this }
        if (prev != null && !prev.isFinishing) prev.finish()
        lock.write {
            owner?.takeIf { it !== this }?.destroyNativeIfOwned()
            MPVLib.create(applicationContext)
            owner = this
            alive = true
        }
        // libass on Android has no system font lookup: with no font, picked subtitles
        // draw nothing. mpv falls back to ~~/subfont.ttf, so give it one (as mpv-android).
        MPVLib.removeLogObserver(mpvLog) // the observer list is process-wide: add once
        MPVLib.addLogObserver(mpvLog)
        val mpvDir = subtitleFontDir()
        MPVLib.setOptionString("config", "yes")
        val look0 = subtitleLook.value.mpv().toMap()
        MPVLib.setOptionString("config-dir", mpvDir.path)
        val roomy = roomForLargeBuffer()
        android.util.Log.i("webtor-player", "player buffer: ${if (roomy) "64+48" else "32+16"} MiB")
        listOf(
            // Same base as mpvEx: fast profile, hardware decode with software fallback.
            "profile" to "fast",
            // No picture output until the surface is attached; opening a file with no
            // surface aborts the whole app (vo_android_init asserts a window id).
            "vo" to "null",
            "gpu-context" to "android",
            "opengl-es" to "yes",
            // Zero-copy mediacodec (AImageReader) outputs green frames on Android emulators;
            // keep full hardware decode on real phones and Android TVs.
            "hwdec" to if (isAndroidEmulator()) "no" else "mediacodec,mediacodec-copy,no",
            "hwdec-codecs" to "all",
            "vd-lavc-film-grain" to "cpu",
            "ao" to "audiotrack,opensles",
            "audio-set-media-role" to "yes",
            "tls-verify" to "no",
            "cache" to "yes",
            // A jump inside mpv's own buffer needs nothing from the engine. The engine holds the
            // data too, so the larger size is only for phones with memory to spare.
            "demuxer-max-bytes" to if (roomy) "64MiB" else "32MiB",
            "demuxer-max-back-bytes" to if (roomy) "48MiB" else "16MiB",
            // Once full, let the buffer run down to 15 s before filling it again: the radio
            // sleeps between bursts instead of fetching a trickle all the time.
            "demuxer-hysteresis-secs" to "15",
            "hr-seek" to "no",
            "hr-seek-framedrop" to "yes",
            "cache-pause-initial" to "no",
            "network-timeout" to "0",
            // Stay on the last frame at the end: the app decides what comes next (Up next card).
            "keep-open" to "yes",
            "idle" to "yes",
            "force-window" to "no",
            "save-position-on-quit" to "no",
            "input-default-bindings" to "yes",
            "sub-auto" to "fuzzy",
            "sub-scale-with-window" to "yes",
            "sub-scale" to look0["sub-scale"]!!,
            "sub-pos" to look0["sub-pos"]!!,
            "osd-level" to "1",
            "osd-font-size" to "32",
            "screenshot-format" to "jpg",
            "screenshot-jpeg-quality" to "80",
        ).forEach { (k, v) -> MPVLib.setOptionString(k, v) }
        MPVLib.setOptionString("pause", "yes") // until the length is known
        gate.engineStarting()
        MPVLib.init()
        applyAspect(aspect.value)
        MPVLib.addObserver(this)
        listOf(
            "time-pos" to MPVLib.MPV_FORMAT_DOUBLE,
            "duration" to MPVLib.MPV_FORMAT_DOUBLE,
            "video-params/aspect" to MPVLib.MPV_FORMAT_DOUBLE,
            "container-fps" to MPVLib.MPV_FORMAT_DOUBLE,
            "demuxer-cache-time" to MPVLib.MPV_FORMAT_DOUBLE,
            "pause" to MPVLib.MPV_FORMAT_FLAG,
            "paused-for-cache" to MPVLib.MPV_FORMAT_FLAG,
            "seeking" to MPVLib.MPV_FORMAT_FLAG,
            "idle-active" to MPVLib.MPV_FORMAT_FLAG,
            "eof-reached" to MPVLib.MPV_FORMAT_FLAG,
        ).forEach { (k, f) -> MPVLib.observeProperty(k, f) }

        if (startSeconds > 1) MPVLib.setPropertyString("start", "%.3f".format(java.util.Locale.ROOT, startSeconds))
    }

    /**
     * mpv's config folder with subfont.ttf (bundled Latin/Greek/Cyrillic/Thai)
     * and any system Thai fonts in fonts/ for explicit ASS style matches.
     */
    private fun subtitleFontDir(): java.io.File {
        val dir = java.io.File(filesDir, "mpv").apply { mkdirs() }
        runCatching {
            installSubtitleFonts(dir, { assets.open("subfont.ttf") })
        }.onFailure { android.util.Log.w("webtor-player", "No subtitle font", it) }
        return dir
    }

    private var filesLoaded = false

    /** Open the files once a surface is attached. Off the main thread, as mpvEx does, so a slow stream never freezes the UI. */
    private var loadJob: kotlinx.coroutines.Job? = null
    private fun loadFilesOnce() {
        if (filesLoaded) return
        filesLoaded = true
        // One episode at a time in mpv; the app keeps the run and moves through it (switchTo).
        val uri = items[playlistPos.intValue].uri
        loadJob = lifecycleScope.launch(Dispatchers.Default) {
            if (!alive) return@launch
            val path = mpvPath(uri)
            // Under the lock: the activity may be torn down on the main thread meanwhile.
            mpv { MPVLib.command(arrayOf("loadfile", path, "replace")) }
        }
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            mpv {
                MPVLib.attachSurface(holder.surface)
                MPVLib.setOptionString("force-window", "yes")
                MPVLib.setPropertyString("vo", "gpu")
            } ?: return
            applyEffectiveFrameRate()
            loadFilesOnce()
        }
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            if (!inPip.value) bufferSize = androidx.compose.ui.unit.IntSize(width, height)
            mpv { MPVLib.setPropertyString("android-surface-size", "${width}x$height") }
        }
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            applySurfaceFrameRate(0f)
            lock.read {
                if (owner === this@PlayerActivity) {
                    runCatching { MPVLib.setPropertyString("vo", "null") }
                    runCatching { MPVLib.setOptionString("force-window", "no") }
                    runCatching { MPVLib.detachSurface() }
                }
            }
        }
    }

    // mpv calls these on its own thread.
    override fun eventProperty(property: String) {}
    override fun eventProperty(property: String, value: Long) {}
    override fun eventProperty(property: String, value: Double) {
        if (!alive) return
        when (property) {
            "video-params/aspect" -> videoAspect.doubleValue = value
            "container-fps" -> {
                val fps = value.toFloat()
                if (fps in 10f..144f && kotlin.math.abs(fps - videoFps) > 0.05f) {
                    videoFps = fps
                    runOnUiThread { applyEffectiveFrameRate() }
                }
            }
            // mpv reports this every frame; redrawing the controls that often costs CPU,
            // most of all in picture in picture or when controls are hidden. Small steps are enough.
            "time-pos" -> if (!casting && !switching) {
                val step = if (inPip.value || !controlsVisible) 1.0 else 0.25
                if (kotlin.math.abs(value - position.doubleValue) >= step) position.doubleValue = value
            }
            "duration" -> runOnUiThread {
                if (!alive || switching) return@runOnUiThread
                duration.doubleValue = value
                if (value > 0) android.util.Log.i("webtor-player", "length on screen: $value s")
                if (value > 0) { reportLength(); obey(gate.lengthKnown(value)); updateMediaSessionMetadata() }
                // Chapters often arrive with the length; refresh if we still have none.
                if (value > 0 && chapters.value.isEmpty()) { val gen = chapterGen.get(); mpvSend { refreshChapters(gen) } }
            }
            // Also reported many times a second while the buffer fills.
            "demuxer-cache-time" -> if (!casting && !switching) {
                val step = if (inPip.value || !controlsVisible) 1.0 else 0.25
                if (kotlin.math.abs(value - cached.doubleValue) >= step) cached.doubleValue = value
            }
        }
    }
    override fun eventProperty(property: String, value: Boolean) {
        if (!alive) return
        when (property) {
            "pause" -> if (casting) {
                if (!castPhoneWatch.value && !value) {
                    mpvSend {
                        MPVLib.setPropertyBoolean("pause", true)
                        MPVLib.setPropertyBoolean("mute", true)
                    }
                    runOnUiThread { abandonAudioFocus() }
                }
            } else {
                paused.value = value
                runOnUiThread {
                    if (!value) requestAudioFocus() else abandonAudioFocus()
                    updateMediaSessionState()
                    updatePip()
                }
            }
            "paused-for-cache" -> gate.cacheWait(value)
            "seeking" -> gate.mpvSeeking(value)
            "idle-active" -> if (value && firstFileLoaded) runOnUiThread { if (alive) close() }
            "eof-reached" -> runOnUiThread {
                if (!alive || casting || switching) return@runOnUiThread
                if (value) onEpisodeEnd() else { endHandled = false; nextCard.value = null }
            }
        }
    }
    override fun eventProperty(property: String, value: String) {}
    override fun event(eventId: Int) {
        if (!alive) return
        when (eventId) {
            MPVLib.MPV_EVENT_FILE_LOADED -> {
                if (switching) return // already left for another episode
                // Nothing here may wait on mpv: this thread also delivers the duration,
                // and mpv can be busy for many seconds fetching the first frame. Calls
                // made here used to hold the end time back until playback had begun.
                gate.fileLoaded()
                val chapterGenAtLoad = chapterGen.get()
                mpvSend {
                    // mpv only reports duration when it changes, so an episode with the same
                    // length as the last one may send nothing: read it once here as well.
                    val known = MPVLib.getPropertyDouble("duration")
                    obey(gate.lengthAtOpen(known))
                    if (known != null && known > 0) runOnUiThread {
                        if (!alive) return@runOnUiThread
                        duration.doubleValue = known
                        reportLength()
                        updateMediaSessionMetadata()
                    }
                    refreshChapters(chapterGenAtLoad)
                }
                runOnUiThread {
                    if (!alive) return@runOnUiThread
                    updateMediaSessionMetadata()
                    updateMediaSessionState()
                }
                firstFileLoaded = true
                // Each episode sets its own start (switchTo); none carries over.
                mpvSend { MPVLib.setPropertyString("start", "none") }
                applyTrackPrefs(listOf("audio", "sub"))
                addSubtitles(subtitlesFor(playlistPos.intValue))
            }
            MPVLib.MPV_EVENT_START_FILE -> {
                // Paused before mpv gets far with the file: the next episode must not
                // play a moment before its length is known. Queued, never waited on here.
                obey(gate.fileStarting())
                chapterGen.incrementAndGet() // chapter reads queued for the last file are stale
                // On the UI thread, like every duration update, so this reset never wipes
                // a length that already arrived.
                runOnUiThread {
                    duration.doubleValue = 0.0
                    chapters.value = emptyList()
                }
            }
            MPVLib.MPV_EVENT_PLAYBACK_RESTART -> gate.playbackRestarted()
            MPVLib.MPV_EVENT_VIDEO_RECONFIG -> runOnUiThread { updatePip() }
        }
    }

    data class Track(val id: String, val name: String, val detail: String, val selected: Boolean)

    /** Audio or subtitle tracks from mpv's track-list; subtitles get an "Off" row. */
    fun tracks(type: String): List<Track> = mpv { readTracks(type) } ?: emptyList()

    private fun readTracks(type: String): List<Track> {
        val count = MPVLib.getPropertyInt("track-list/count") ?: 0
        val list = (0 until count).mapNotNull { i ->
            if (MPVLib.getPropertyString("track-list/$i/type") != type) return@mapNotNull null
            val id = MPVLib.getPropertyInt("track-list/$i/id") ?: return@mapNotNull null
            val title = MPVLib.getPropertyString("track-list/$i/title")
            val lang = MPVLib.getPropertyString("track-list/$i/lang")
            val codec = MPVLib.getPropertyString("track-list/$i/codec")
            val channels = if (type == "audio") MPVLib.getPropertyInt("track-list/$i/demux-channel-count")?.let { c ->
                when (c) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "$c ch" } } else null
            val external = MPVLib.getPropertyBoolean("track-list/$i/external") == true
            val name = listOfNotNull(
                lang?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifBlank { it } },
                title?.takeIf { it.isNotBlank() && it != lang },
            ).joinToString(" · ").ifBlank { getString(R.string.player_track, id) }
            val detail = listOfNotNull(codec?.uppercase(), channels, if (external) getString(R.string.player_from_file) else null).joinToString(" · ")
            Track(id.toString(), name, detail, MPVLib.getPropertyBoolean("track-list/$i/selected") == true)
        }
        return if (type == "sub") listOf(Track("no", getString(R.string.settings_off), "", list.none { it.selected })) + list else list
    }

    fun selectTrack(type: String, id: String) {
        mpvSend {
            MPVLib.setPropertyString(if (type == "audio") "aid" else "sid", id)
            // Kept for the next episode and, per torrent, for the next time it plays.
            val pref = if (id == "no") TrackPrefs.Pref(true, null, null, false)
                else trackInfos(type).firstOrNull { it.id.toString() == id }?.let { TrackPrefs.Pref(false, it.lang, it.title, it.external) }
            if (pref != null) {
                synchronized(sessionPrefs) { sessionPrefs[type] = pref }
                if (!(application as WebtorApp).session.ui.value.noLibrary) {
                    torrentKey?.let { TrackPrefs.save(this, it, type, pref) }
                }
            }
        }
    }

    private class TrackInfo(val id: Int, val lang: String?, val title: String?, val external: Boolean)

    /** Only on mpv's command thread or under [mpv]. */
    private fun trackInfos(type: String): List<TrackInfo> {
        val count = MPVLib.getPropertyInt("track-list/count") ?: 0
        return (0 until count).mapNotNull { i ->
            if (MPVLib.getPropertyString("track-list/$i/type") != type) return@mapNotNull null
            TrackInfo(
                MPVLib.getPropertyInt("track-list/$i/id") ?: return@mapNotNull null,
                MPVLib.getPropertyString("track-list/$i/lang")?.ifBlank { null },
                MPVLib.getPropertyString("track-list/$i/title")?.ifBlank { null },
                MPVLib.getPropertyBoolean("track-list/$i/external") == true,
            )
        }
    }

    /** Choices made in this player; used on the command thread only. */
    private val sessionPrefs = HashMap<String, TrackPrefs.Pref>()

    private fun trackPref(type: String): TrackPrefs.Pref? =
        if ((application as WebtorApp).session.ui.value.noLibrary) {
            synchronized(sessionPrefs) { sessionPrefs[type] }
        } else {
            torrentKey?.let { TrackPrefs.load(this, it, type) } ?: synchronized(sessionPrefs) { sessionPrefs[type] }
        }

    /**
     * The kept audio and subtitle choice on this episode: the same track by language and
     * name, else the same language, else mpv's default. Subtitles Off stays off.
     */
    private fun applyTrackPrefs(types: List<String>) = mpvSend {
        types.forEach { type ->
            val p = trackPref(type) ?: return@forEach
            val prop = if (type == "audio") "aid" else "sid"
            if (p.off) { if (type == "sub") MPVLib.setPropertyString("sid", "no"); return@forEach }
            val list = trackInfos(type)
            val match = list.firstOrNull { it.lang == p.lang && it.title == p.title && it.external == p.external }
                ?: (if (p.external) list.firstOrNull { it.external && (p.lang == null || it.lang == p.lang) } else null)
                ?: p.lang?.let { l -> list.firstOrNull { it.lang == l } }
            match?.let { MPVLib.setPropertyString(prop, it.id.toString()) }
        }
    }

    fun togglePause() {
        if (casting) {
            val nextPaused = !paused.value
            if (nextPaused) cast.pause() else cast.resume()
            paused.value = nextPaused
            if (castPhoneWatch.value) {
                mpvSend { MPVLib.setPropertyBoolean("pause", nextPaused) }
                if (!nextPaused && !castPhoneMuted.value) requestAudioFocus() else abandonAudioFocus()
            }
            updateMediaSessionState()
            return
        }
        // No playing before the end time is known.
        gate.playPressed()?.let { obey(it); return }
        mpvSend { MPVLib.command(arrayOf("cycle", "pause")) }
    }
    fun seekBy(seconds: Int) {
        noteSeek()
        if (casting) { seekTo((position.doubleValue + seconds).coerceIn(0.0, maxOf(0.0, duration.doubleValue - 1))); return }
        gate.seekRequested()
        mpvSend { MPVLib.command(arrayOf("seek", seconds.toString(), "relative+keyframes")) }
        updateMediaSessionState()
    }
    /** The intro learned for this torrent. */
    private val intro = mutableStateOf<IntroSkip.Intro?>(null)
    private var introJob: kotlinx.coroutines.Job? = null
    private var introFrom: Double? = null
    private var introSkips = emptyList<IntroSkip.Skip>()

    private fun noLibrary() = (application as WebtorApp).session.ui.value.noLibrary

    /** What the viewer showed, else the opening marked in this episode's chapters. */
    private fun introNow(): IntroSkip.Intro? = intro.value ?: chapterIntro.value
    private val chapterIntro = derivedStateOf {
        if (items.size < 2) null else IntroSkip.fromChapters(chapters.value, duration.doubleValue)
    }

    private fun loadIntro() {
        val torrent = torrentKey?.takeIf { items.size > 1 }
        introSkips = if (torrent == null || noLibrary()) emptyList() else IntroSkip.load(this, torrent)
        intro.value = IntroSkip.learn(introSkips)
    }

    /** The viewer moved: taps and scrubbing in a row count as one skip, kept if it looks like an intro. */
    private fun noteSeek() {
        if (casting || switching || duration.doubleValue <= 0 || items.size < 2) return
        val torrent = torrentKey ?: return
        val from = introFrom ?: position.doubleValue.also { introFrom = it }
        introJob?.cancel()
        introJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(IntroSkip.LAND_MS)
            val to = position.doubleValue
            kotlinx.coroutines.delay(IntroSkip.SETTLE_MS - IntroSkip.LAND_MS)
            introFrom = null
            val file = items.getOrNull(playlistPos.intValue)?.let(::fileOf)?.second?.index ?: return@launch
            val skip = IntroSkip.Skip(file, from, to)
            if (!IntroSkip.isIntroLike(skip)) return@launch
            introSkips = IntroSkip.add(introSkips, skip)
            if (!noLibrary()) IntroSkip.save(this@PlayerActivity, torrent, introSkips)
            intro.value = IntroSkip.learn(introSkips)
        }
    }

    /** At least 1.5 GiB free above Android's low-memory mark, on a phone with about 6 GB or more. */
    private fun roomForLargeBuffer(): Boolean = runCatching {
        val manager = getSystemService(android.app.ActivityManager::class.java)
        val memory = android.app.ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        !manager.isLowRamDevice && !memory.lowMemory && memory.totalMem >= 5L shl 30 &&
            memory.availMem - memory.threshold >= 3L shl 29
    }.getOrDefault(false)

    fun seekTo(seconds: Double) {
        noteSeek()
        if (casting) {
            position.doubleValue = seconds
            cast.seek(seconds)
            if (castPhoneWatch.value) {
                mpvSend { MPVLib.command(arrayOf("seek", "%.3f".format(java.util.Locale.ROOT, seconds), "absolute+keyframes")) }
            }
            updateMediaSessionState()
            return
        }
        gate.seekRequested()
        mpvSend { MPVLib.command(arrayOf("seek", "%.3f".format(java.util.Locale.ROOT, seconds), "absolute+keyframes")) }
        updateMediaSessionState()
    }
    /** For the intro's end: the keyframe before it would replay what was skipped. */
    private fun seekExactly(seconds: Double) {
        if (casting) { seekTo(seconds); return }
        gate.seekRequested()
        mpvSend { MPVLib.command(arrayOf("seek", "%.3f".format(java.util.Locale.ROOT, seconds), "absolute+exact")) }
        updateMediaSessionState()
    }
    fun cycle(what: String) { mpvSend { MPVLib.command(arrayOf("osd-msg", "cycle", what)) } }
    fun next() = switchTo(playlistPos.intValue + 1)
    fun previous() = switchTo(playlistPos.intValue - 1)

    /** Library torrent and file behind a playlist item (engine stream or app content URI). */
    private fun fileOf(item: Item): Pair<DownloadEntry, SavedFile>? {
        val library = (application as WebtorApp).session.ui.value.library
        val (entry, index) = torrentOf(item.uri)?.let { (id, i) -> (library.find { it.engineId == id } ?: return null) to i }
            ?: item.uri.takeIf { it.scheme == "content" && it.pathSegments.size >= 2 }?.let { u ->
                (library.find { it.key == u.pathSegments[0] } ?: return null) to (u.pathSegments[1].toIntOrNull() ?: return null)
            }
            ?: return null
        return entry to (entry.files.find { it.index == index } ?: return null)
    }

    /** Sidecar subtitles of episode [at]: the picked one's came with the intent, others are looked up. */
    private fun subtitlesFor(at: Int): List<Uri> {
        if (at == startIndex) return subtitles.toList()
        val (entry, file) = items.getOrNull(at)?.let(::fileOf) ?: return emptyList()
        return runCatching { playbackFiles(entry, file).subtitles.map { PlaybackProvider.uriFor(entry, it) } }.getOrDefault(emptyList())
    }

    /** Keep where the current episode is, as the library bookmark (no Play next from here: the player does that). */
    private fun savePosition(atEnd: Boolean = false) {
        val item = items.getOrNull(playlistPos.intValue) ?: return
        val dur = duration.doubleValue
        if (dur <= 0) return
        val posSec = if (atEnd) dur else position.doubleValue
        if (!atEnd && posSec <= 0.0) return
        val (entry, file) = fileOf(item) ?: return
        val posMs = (posSec * 1000).toLong()
        (application as WebtorApp).session.recordPlaybackPosition(
            PlaybackProvider.uriFor(entry, file).toString(), posMs, (dur * 1000).toLong(), autoNext = false)
    }

    /**
     * From leaving one episode until mpv is told to open the next: what mpv and the TV report
     * meanwhile is about the old one. Also read from mpv's own thread.
     */
    @Volatile private var switching = false
    /** Counts switches: only the newest one may end [switching]. */
    @Volatile private var switchCount = 0
    private var switchJob: kotlinx.coroutines.Job? = null

    /** Move to episode [at] in this same player: save the one left, open the new one at its own bookmark. */
    private fun switchTo(at: Int) {
        if (at !in items.indices || finishing || !alive) return
        nextCard.value = null
        if (at == playlistPos.intValue) return
        savePosition()
        switchJob?.cancel()
        prefetchJob?.cancel()
        introJob?.cancel(); introFrom = null
        val turn = ++switchCount
        switching = true
        endHandled = false
        if (subtitleLook.value.delayMs != 0) setSubtitleLook(subtitleLook.value.copy(delayMs = 0)) // belongs to one video
        playlistPos.intValue = at
        val item = items[at]
        title.value = item.name
        position.doubleValue = 0.0; cached.doubleValue = 0.0
        duration.doubleValue = 0.0 // the old episode's length must not show under the new title
        videoFps = 0f
        applySurfaceFrameRate(0f)
        spans.value = emptyList(); fileDone.value = null; currentFile = null; ram.value = null
        chapterGen.incrementAndGet()
        chapters.value = emptyList()
        val target = fileOf(item)
        val start = target?.second?.takeIf { it.playbackPositionMs > 1000 }?.playbackPositionMs?.div(1000.0)
        val told = target?.let { (entry, file) -> (application as WebtorApp).session.playerSwitched(entry.key, file.index) }
        gate.switching()
        mpvSend { MPVLib.setPropertyBoolean("pause", true) } // the old episode must not play on under the new title
        updateMediaSessionMetadata()
        updateMediaSessionState()
        switchJob = lifecycleScope.launch {
            // The engine points its readers and next-episode warm-up at this file first, so the
            // player's first request does not race it. A busy engine never holds the player long.
            told?.let { withTimeoutOrNull(SWITCH_WAIT_MS) { it.join() } }
            if (!alive || finishing) return@launch
            openSwitched(item, start, turn)
        }
    }

    private fun openSwitched(item: Item, start: Double?, turn: Int) {
        val keepPhoneWatch = casting && castPhoneWatch.value
        val keepPhoneMuted = castPhoneMuted.value
        val tvOnly = casting && !keepPhoneWatch
        mpvSend {
            if (turn != switchCount) return@mpvSend
            MPVLib.setPropertyString("start", start?.let { "%.3f".format(java.util.Locale.ROOT, it) } ?: "none")
            // Off just before the load: the new file's own events must count.
            switching = false
            MPVLib.command(arrayOf("loadfile", mpvPath(item.uri), "replace"))
            if (tvOnly) {
                MPVLib.setPropertyBoolean("pause", true)
                MPVLib.setPropertyBoolean("mute", true)
            }
        }
        if (casting) {
            cast.tv.value?.let { tv ->
                startCast(tv, start ?: 0.0)
                if (keepPhoneWatch) {
                    castPhoneMuted.value = keepPhoneMuted
                    setCastPhoneWatch(true)
                }
            }
        }
    }

    /** End of an episode: keep it as watched, then the Up next card, or close after the last one. */
    private fun onEpisodeEnd() {
        if (finishing || endHandled || duration.doubleValue <= 0) return
        endHandled = true
        savePosition(atEnd = true)
        if (sleep.value == Sleep.EndOfVideo) { sleep.value = null; close(); return }
        val next = playlistPos.intValue + 1
        if (next >= items.size) { close(); return }
        nextCard.value = next
    }

    private fun close() {
        if (finishing) return
        finishing = true
        val item = items.getOrNull(playlistPos.intValue) ?: items.firstOrNull()
        val result = Intent().apply {
            item?.let { data = it.uri }
            putExtra("position", (position.doubleValue * 1000).toLong())
            putExtra("duration", (duration.doubleValue * 1000).toLong())
            putExtra("webtor_builtin", true)
        }
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    // ---- Audio focus, MediaSession, Becoming Noisy & Refresh-Rate Matching ----

    @Volatile private var activityStarted = false
    @Volatile private var controlsVisible = true
    @Volatile private var playbackSpeed = 1.0
    @Volatile private var videoFps = 0f

    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var mediaSession: MediaSession? = null
    @Volatile private var resumeAfterFocusLoss = false

    private val becomingNoisyReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                resumeAfterFocusLoss = false
                if (casting) {
                    if (castPhoneWatch.value && !castPhoneMuted.value) {
                        castPhoneMuted.value = true
                        mpvSend { MPVLib.setPropertyBoolean("mute", true) }
                        abandonAudioFocus()
                    }
                    return
                }
                gate.stopped()
                mpvSend { MPVLib.setPropertyBoolean("pause", true) }
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterFocusLoss = false
                if (casting) {
                    if (castPhoneWatch.value && !castPhoneMuted.value) {
                        castPhoneMuted.value = true
                        mpvSend { MPVLib.setPropertyBoolean("mute", true) }
                        abandonAudioFocus()
                    }
                    return@OnAudioFocusChangeListener
                }
                gate.stopped()
                mpvSend { MPVLib.setPropertyBoolean("pause", true) }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (casting) {
                    resumeAfterFocusLoss = false
                    if (castPhoneWatch.value && !castPhoneMuted.value) {
                        castPhoneMuted.value = true
                        mpvSend { MPVLib.setPropertyBoolean("mute", true) }
                        abandonAudioFocus()
                    }
                    return@OnAudioFocusChangeListener
                }
                resumeAfterFocusLoss = !paused.value
                gate.stopped()
                mpvSend { MPVLib.setPropertyBoolean("pause", true) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                val shouldResume = resumeAfterFocusLoss && activityStarted && !finishing &&
                    (!casting || (castPhoneWatch.value && !castPhoneMuted.value))
                resumeAfterFocusLoss = false
                if (shouldResume) {
                    mpvSend { MPVLib.setPropertyBoolean("pause", false) }
                }
            }
        }
    }

    private fun initMediaSessionAndAudioFocus() {
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        mediaSession = MediaSession(this, "TorrentPlayer").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (paused.value) togglePause() }
                override fun onPause() { if (!paused.value) togglePause() }
                override fun onSkipToNext() { next() }
                override fun onSkipToPrevious() { previous() }
                override fun onFastForward() { seekBy(10) }
                override fun onRewind() { seekBy(-10) }
                override fun onSeekTo(pos: Long) { seekTo(pos / 1000.0) }
            })
            isActive = true
        }
        updateMediaSessionMetadata()
        updateMediaSessionState()
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        val req = audioFocusRequest ?: return
        when (runCatching { am.requestAudioFocus(req) }.getOrNull()) {
            AudioManager.AUDIOFOCUS_REQUEST_FAILED -> {
                resumeAfterFocusLoss = false
                gate.stopped()
                mpvSend { MPVLib.setPropertyBoolean("pause", true) }
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                resumeAfterFocusLoss = true
                gate.stopped()
                mpvSend { MPVLib.setPropertyBoolean("pause", true) }
            }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        val req = audioFocusRequest ?: return
        runCatching { am.abandonAudioFocusRequest(req) }
    }

    private fun updateMediaSessionMetadata() {
        val session = mediaSession ?: return
        val durMs = (duration.doubleValue * 1000.0).toLong().coerceAtLeast(0L)
        val hideTitle = (application as WebtorApp).session.ui.value.noLibrary
        val shownTitle = if (hideTitle) getString(R.string.app_name) else title.value
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, shownTitle)
            .apply { if (durMs > 0L) putLong(MediaMetadata.METADATA_KEY_DURATION, durMs) }
            .build()
        runCatching { session.setMetadata(meta) }
    }

    private fun updateMediaSessionState() {
        val session = mediaSession ?: return
        val stateCode = if (paused.value) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or
            (if (playlistPos.intValue + 1 < items.size) PlaybackState.ACTION_SKIP_TO_NEXT else 0L) or
            (if (playlistPos.intValue > 0) PlaybackState.ACTION_SKIP_TO_PREVIOUS else 0L)
        val posMs = (position.doubleValue * 1000.0).toLong().coerceAtLeast(0L)
        val state = PlaybackState.Builder()
            .setActions(actions)
            .setState(stateCode, posMs, if (paused.value) 0f else playbackSpeed.toFloat())
            .build()
        runCatching { session.setPlaybackState(state) }
    }

    /**
     * Native Refresh-Rate Matching (Android 11+): hints the Surface's exact video frame rate
     * using seamless switching on Android 12+ to eliminate 3:2 pulldown judder without
     * black-screen flicker. Clears the hint when playing at non-1x speed.
     */
    private fun applyEffectiveFrameRate() {
        val fps = if (videoFps > 0f && kotlin.math.abs(playbackSpeed - 1.0) < 0.01) videoFps else 0f
        applySurfaceFrameRate(fps)
    }

    private fun applySurfaceFrameRate(fps: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val surface = videoView?.holder?.surface ?: return
        if (!surface.isValid) return
        runCatching {
            val compat = if (fps > 0f) Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE else Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                surface.setFrameRate(fps, compat, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
            } else {
                surface.setFrameRate(fps, compat)
            }
        }
    }

    // ---- Picture in picture ----

    private val inPip = mutableStateOf(false)
    private val pipAction = "webtor.app.PIP_PLAY_PAUSE"
    private val pipReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { togglePause() }
    }

    private var videoView: SurfaceView? = null

    /**
     * Where the picture is on screen, in [ratio]'s shape. With it the system zooms the
     * real video into and out of the small window; without it Android 12+ shows the
     * app icon over a plain colour during the switch.
     */
    private fun videoRect(ratio: Double): android.graphics.Rect? {
        val view = videoView ?: return null
        val r = android.graphics.Rect()
        if (!view.getGlobalVisibleRect(r) || r.width() <= 0 || r.height() <= 0) return null
        val w = r.width().toDouble(); val h = r.height().toDouble()
        return if (w / h > ratio) {
            val fit = (h * ratio).toInt(); val x = r.left + (r.width() - fit) / 2
            android.graphics.Rect(x, r.top, x + fit, r.bottom)
        } else {
            val fit = (w / ratio).toInt(); val y = r.top + (r.height() - fit) / 2
            android.graphics.Rect(r.left, y, r.right, y + fit)
        }
    }

    /**
     * The place to give the system now, or null when it is not known. It is the full-size
     * place even while in PiP, because the way back out zooms to it.
     */
    private fun pipHint(ratio: Double): android.graphics.Rect? {
        val screen = screenSize()
        val upright = screen.y >= screen.x
        if (!inPip.value && !isInPictureInPictureMode) {
            // Partly off the screen: measured while the system was moving the window, so not a real place.
            val at = videoRect(ratio)?.takeIf { it.left >= 0 && it.top >= 0 && it.right <= screen.x && it.bottom <= screen.y }
                ?: return null
            if (upright) hintUpright = at else hintSideways = at
            return at
        }
        if (Build.VERSION.SDK_INT < 30) return null
        // The screen may have turned since (landscape video, portrait home screen).
        val at = (if (upright) hintUpright else hintSideways) ?: return null
        // On every update sent while in PiP the system adds the small window's own offset to the
        // place, even to the one it already had when none is given (seen on Android 16: it ran
        // off the screen, and the way back squashed the video). Taken off here to cancel that.
        val window = windowManager.currentWindowMetrics.bounds
        return android.graphics.Rect(at).apply { offset(-window.left, -window.top) }
    }

    private fun pipParams(): android.app.PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26 || !alive || finishing || isFinishing || isDestroyed) return null
        val aspect = shownAspect()
        val clamped = aspect.coerceIn(1 / 2.39, 2.39)
        val ratio = android.util.Rational((clamped * 1000).toInt(), 1000)
        val playing = !paused.value
        val action = android.app.RemoteAction(
            android.graphics.drawable.Icon.createWithResource(this,
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
            getString(if (playing) R.string.action_pause else R.string.action_play), getString(if (playing) R.string.action_pause else R.string.action_play),
            android.app.PendingIntent.getBroadcast(this, 1, Intent(pipAction).setPackage(packageName),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT),
        )
        return android.app.PictureInPictureParams.Builder().setAspectRatio(ratio).setActions(listOf(action)).apply {
            pipHint(ratio.toDouble())?.let { setSourceRectHint(it) }
            // Seamless resize on (Android's advice for video): off made the system lay a
            // still overlay on the window for ~0.6 s after every PiP resize.
            if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(!finishing && !casting).setSeamlessResizeEnabled(true)
        }.build()
    }

    fun enterPip() {
        if (Build.VERSION.SDK_INT < 26 || casting) return
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        pipParams()?.let { runCatching { enterPictureInPictureMode(it) } }
    }

    // Video shape as mpv reports it: kept here so the UI thread never asks a busy mpv.
    private val videoAspect = mutableDoubleStateOf(0.0)
    private fun shownAspect() = videoAspect.doubleValue.takeIf { it > 0 } ?: (16.0 / 9)

    /** The video buffer's size outside PiP. */
    private var bufferSize by mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)

    /**
     * In PiP the buffer stays exactly as it was and [PipFrame] places the view so the picture
     * fills the window. A new buffer size for PiP put one or more frames of the old size on
     * screen at the new scale, on the way in and out.
     */
    private fun pipBuffer(on: Boolean) {
        val holder = videoView?.holder ?: return
        val size = bufferSize
        if (on && size.width > 0 && size.height > 0) holder.setFixedSize(size.width, size.height)
        else holder.setSizeFromLayout()
        // Crop and Stretch are for the full screen; the small window has the video's own shape.
        if (aspect.value == PlayerAspect.CROP || aspect.value == PlayerAspect.STRETCH) {
            applyAspect(if (on) PlayerAspect.FIT else aspect.value)
        }
    }

    /** The video's full-size place with the screen upright and sideways, and where it was last drawn. */
    private var hintUpright: android.graphics.Rect? = null
    private var hintSideways: android.graphics.Rect? = null

    /** The whole screen's shape; the configuration has only the small window's while in PiP. */
    @Suppress("DEPRECATION")
    private fun screenSize() = android.graphics.Point().also { windowManager.defaultDisplay.getRealSize(it) }

    /** The screen turned under the small window: the way back now leads to another place. */
    private val screenTurned = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            val upright = screenSize().let { it.y >= it.x }
            if (upright == wasUpright) return
            wasUpright = upright
            if (inPip.value) updatePip()
        }
    }
    private var wasUpright: Boolean? = null

    private val drawnAt = android.graphics.Rect()
    private val drawnNow = android.graphics.Rect()
    private val sendPipHint = Runnable { if (!inPip.value) updatePip() }

    /** Before every frame, so only a compare; the system is told once the video rests. */
    private fun trackPipHint() {
        val view = videoView ?: return
        if (inPip.value || !view.getGlobalVisibleRect(drawnNow) || drawnNow == drawnAt) return
        drawnAt.set(drawnNow)
        view.removeCallbacks(sendPipHint)
        view.postDelayed(sendPipHint, 60)
    }

    private val retryPip = Runnable { updatePip() }
    /** Two seconds of waiting at most, for a phone that never tells the window's size. */
    private var pipRetries = 0

    private fun updatePip() {
        // Just gone small, but the app's own window size is still the full one: the offset that
        // [pipHint] takes off is not known yet.
        if (inPip.value && Build.VERSION.SDK_INT >= 30) {
            val window = windowManager.currentWindowMetrics.bounds
            val screen = screenSize()
            if (window.width() >= screen.x && window.height() >= screen.y && pipRetries++ < 40) {
                videoView?.run { removeCallbacks(retryPip); postDelayed(retryPip, 50) }
                return
            }
        }
        pipRetries = 0
        if (Build.VERSION.SDK_INT >= 26) pipParams()?.let { runCatching { setPictureInPictureParams(it) } }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Leaving the app: keep the video in a small window (older Android; 12+ auto-enters).
        if (Build.VERSION.SDK_INT in 26..30 && !finishing) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        pipBuffer(isInPictureInPictureMode)
        if (isInPictureInPictureMode) updatePip() // the way back, for the screen as it is now
        else drawnAt.setEmpty() // and give the real place again once back
        // The library shows behind the small window: give it this episode and spot now.
        if (isInPictureInPictureMode) savePosition()
        // The page went into the small window with its video: the app behind it goes back to
        // the library, not to a second copy of the same page. Tapping the card brings it back.
        if (isInPictureInPictureMode && pageMode) {
            val session = (application as WebtorApp).session
            if (session.ui.value.openTorrentKey == detailKey) session.closeFiles()
            if (session.ui.value.deleteRequest?.key == detailKey) session.dismissDelete()
        }
        // Closed from the small window: stop and report the position.
        if (!isInPictureInPictureMode && lifecycle.currentState == androidx.lifecycle.Lifecycle.State.CREATED) close()
    }

    override fun onStart() {
        super.onStart()
        activityStarted = true
    }

    override fun onPause() {
        super.onPause()
        if (!finishing) savePosition()
    }

    override fun onStop() {
        super.onStop()
        activityStarted = false
        prefetchJob?.cancel()
        resumeAfterFocusLoss = false
        abandonAudioFocus()
        gate.stopped()
        if (casting) {
            if (castPhoneWatch.value) setCastPhoneWatch(false)
            else if (!isFinishing) mpvSend { MPVLib.setPropertyBoolean("pause", true) }
        } else if (!isFinishing) {
            mpvSend { MPVLib.setPropertyBoolean("pause", true) }
        }
    }

    override fun finish() {
        if (!finishing) {
            // System back or idle end: still report where playback stopped.
            finishing = true
            val item = items.getOrNull(playlistPos.intValue) ?: items.firstOrNull()
            setResult(Activity.RESULT_OK, Intent().apply {
                item?.let { data = it.uri }
                putExtra("position", (position.doubleValue * 1000).toLong())
                putExtra("duration", (duration.doubleValue * 1000).toLong())
                putExtra("webtor_builtin", true)
            })
        }
        castLease?.close()
        castLease = null
        (application as WebtorApp).playbackLeases.playerClosed(this)
        if (casting) {
            casting = false
            castPhoneWatch.value = false
            castPhoneMuted.value = true
            cast.stop()
        }
        teardown() // free the player now, not later in onDestroy
        super.finish()
        // Same for the RAM: a player taking over keeps what is loaded.
        (application as WebtorApp).let { app ->
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val next = owner
                if (next == null || !next.alive || next.finishing) app.session.endPlaybackRam()
            }, 800)
        }
        // No video and no small window left on this torrent: Direct Play stops downloading.
        // A moment later, so a player taking over the same torrent (page <-> full screen) keeps it.
        torrentKey?.let { key ->
            val app = application as WebtorApp
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val next = owner
                if (next == null || !next.alive || next.finishing || next.torrentKey != key) app.session.pauseDirectPlayAfterPlayer(key)
            }, 800)
        }
        if (pageMode) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations && detailKey != null) {
            val session = (application as WebtorApp).session
            if (session.ui.value.deleteRequest?.key == detailKey) session.dismissDelete()
        }
        if (pageMode) runCatching { orientationListener.disable() }
        runCatching { unregisterReceiver(pipReceiver) }
        getSystemService(android.hardware.display.DisplayManager::class.java).unregisterDisplayListener(screenTurned)
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        abandonAudioFocus()
        castLease?.close()
        castLease = null
        (application as WebtorApp).playbackLeases.playerClosed(this)
        runCatching { mediaSession?.isActive = false; mediaSession?.release() }
        mediaSession = null
        teardown()
        super.onDestroy()
    }

    // ---- Torrent info for the playing file (http stream only) ----

    /** One stretch of the file with the share of verified pieces in it, positions 0..1. */
    data class Span(val from: Float, val to: Float, val done: Float)

    private val spans = mutableStateOf<List<Span>>(emptyList())
    /** Chapters from mpv's chapter-list for the open file (YouTube-style seek-bar ticks). */
    private val chapters = mutableStateOf<List<PlayerGestures.Chapter>>(emptyList())
    /** Bumped on every file change; a chapter read for an older file is dropped. */
    private val chapterGen = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var currentFile: Triple<String, Int, Long>? = null
    private var prefetchJob: kotlinx.coroutines.Job? = null

    /**
     * Read chapter markers from mpv. Indexed properties only: the JNI bridge has no
     * NODE format for chapter-list as a whole. Call on the mpv thread (mpvSend).
     */
    private fun refreshChapters(gen: Int) {
        if (gen != chapterGen.get()) return
        val count = (MPVLib.getPropertyInt("chapter-list/count") ?: 0).coerceIn(0, 1000)
        val raw = (0 until count).mapNotNull { i ->
            val time = MPVLib.getPropertyDouble("chapter-list/$i/time") ?: return@mapNotNull null
            val title = MPVLib.getPropertyString("chapter-list/$i/title").orEmpty()
            PlayerGestures.Chapter(time, title)
        }
        val list = PlayerGestures.sanitizeChapters(raw)
        // Checked again on the UI thread: a file switch may have happened in between.
        runOnUiThread { if (alive && gen == chapterGen.get()) chapters.value = list }
    }

    /**
     * While the user is still dragging, ask the engine for the bytes around the
     * spot they are aiming at, so the seek starts on data already arriving.
     * Time maps to bytes by the file's average bitrate.
     */
    private fun prefetchFor(targetSeconds: Double, durationSeconds: Double) {
        val file = currentFile ?: return
        val (id, index, length) = file
        if (durationSeconds <= 0) return
        // Already in mpv's own buffer: the seek needs nothing from the engine.
        if (targetSeconds in position.doubleValue..cached.doubleValue) return
        if (readyAt((targetSeconds / durationSeconds).toFloat()) == true) return
        prefetchJob?.cancel()
        prefetchJob = lifecycleScope.launch(Dispatchers.IO) {
            delay(150) // only the spot the finger rests on
            val estimate = (length * (targetSeconds / durationSeconds)).toLong()
            if (currentFile !== file) return@launch // another episode since
            // Kept small: with big pieces every extra MiB pulls in whole pieces nobody asked for.
            runCatching { (application as WebtorApp).engineClient.prefetch(id, index, (estimate - (1L shl 20)).coerceAtLeast(0L), 5L shl 20) }
        }
    }
    private val swarm = mutableStateOf<String?>(null)
    private val fileDone = mutableStateOf<Int?>(null)
    private val ram = mutableStateOf<RamInfo?>(null)

    /** Engine id and file index from http://127.0.0.1:port/torrent/<id>/file/<n>. */
    private fun torrentOf(uri: Uri): Pair<String, Int>? {
        if (uri.scheme != "http") return null
        val seg = uri.pathSegments
        val t = seg.indexOf("torrent")
        if (t < 0 || seg.size < t + 4 || seg[t + 2] != "file") return null
        return seg[t + 1] to (seg[t + 3].toIntOrNull() ?: return null)
    }

    private val directPlay = mutableStateOf(false)

    private fun libraryEntry(id: String): DownloadEntry? =
        (application as WebtorApp).session.ui.value.library.find { it.engineId == id }

    /** Peers, speed and progress; [withPieces] also reads which parts of the file are ready. */
    private fun refreshTorrentInfo(withPieces: Boolean) {
        val at = playlistPos.intValue
        val item = items.getOrNull(at) ?: return
        val (id, fileIndex) = torrentOf(item.uri) ?: run { spans.value = emptyList(); swarm.value = null; fileDone.value = null; return }
        val client = (application as WebtorApp).engineClient
        val status = runCatching { client.torrent(id) }.getOrNull() ?: return
        if (at != playlistPos.intValue) return // switched while reading: not this episode's numbers
        directPlay.value = libraryEntry(id)?.directPlay == true
        swarm.value = "${status.numPeers} peers · ${formatSpeed(status.downloadSpeed)}"
        val files = status.files.sortedBy { it.index }
        val file = files.find { it.index == fileIndex } ?: return
        if (file.length <= 0) return
        ram.value = status.buffer?.takeIf { it.limitBytes > 0 }?.let { b ->
            RamInfo(
                usedBytes = b.usedBytes, limitBytes = b.limitBytes,
                auto = (application as WebtorApp).session.ui.value.ramCacheAuto,
                read = if (b.fileIndex == fileIndex) (b.readBytes.toDouble() / file.length).toFloat() else 0f,
                readyTo = if (b.fileIndex == fileIndex) ((b.readBytes + b.aheadBytes).toDouble() / file.length).toFloat() else 0f,
                nextBytes = b.nextBytes,
                nextLength = files.find { it.index == b.nextFileIndex }?.length ?: 0L,
                resting = b.resting,
            )
        }
        fileDone.value = (file.progress * 100).toInt().coerceIn(0, 100)
        if (file.progress >= 1.0) { spans.value = listOf(Span(0f, 1f, 1f)); return }
        currentFile = Triple(id, fileIndex, file.length)
        if (!withPieces) return
        val offset = files.takeWhile { it.index != fileIndex }.sumOf { it.length }
        val pieces = runCatching { client.pieces(id, 4096) }.getOrNull() ?: return
        val pl = pieces.pieceLength.takeIf { it > 0 } ?: return
        if (at != playlistPos.intValue) return
        val end = offset + file.length
        spans.value = pieces.buckets.mapNotNull { b ->
            val a = maxOf(b.start * pl, offset); val z = minOf((b.end + 1L) * pl, end)
            if (z <= a || b.total <= 0) null
            else Span(((a - offset).toDouble() / file.length).toFloat(), ((z - offset).toDouble() / file.length).toFloat(),
                b.verified.toFloat() / b.total)
        }
    }

    /** True when the spot at [fraction] of the file is already downloaded. */
    private fun readyAt(fraction: Float): Boolean? {
        val list = spans.value.takeIf { it.isNotEmpty() } ?: return null
        return list.firstOrNull { fraction >= it.from && fraction <= it.to }?.let { it.done >= 0.99f }
    }

    // ---- Volume, brightness, speed ----

    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }

    // Brightness as in mpvEx: the player's own level for its window, never the phone's setting.
    // It starts from the phone's brightness (0-255 read as 0-1) and, with "Remember brightness"
    // on, every video opens at the level last set here.
    private fun currentBrightness(): Float {
        val w = window.attributes.screenBrightness
        if (w >= 0) return w
        return runCatching {
            android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0f)
    }

    private fun setBrightness(v: Float) {
        val level = v.coerceIn(0f, 1f)
        window.attributes = window.attributes.apply { screenBrightness = level }
        if (BuiltInPlayer.rememberBrightness(this)) BuiltInPlayer.setSavedBrightness(this, level)
    }

    private fun volumeFraction(): Float {
        val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
    }

    private fun setVolume(v: Float) {
        val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (v.coerceIn(0f, 1f) * max).roundToInt(), 0)
    }

    private fun setSpeed(x: Double) {
        playbackSpeed = x
        mpvSend { MPVLib.setPropertyDouble("speed", x) }
        applyEffectiveFrameRate()
        updateMediaSessionState()
    }

    /** Speed picked in the panel; holding for 2x returns to it. */
    private val normalSpeed = mutableStateOf(1.0)

    private val subtitleLook by lazy { mutableStateOf(SubtitleLook.load(this)) }

    private fun setSubtitleLook(look: SubtitleLook) {
        subtitleLook.value = look
        SubtitleLook.save(this, look)
        mpvSend { look.mpv().forEach { (k, v) -> MPVLib.setPropertyString(k, v) } }
    }

    // ---- Sleep timer ----

    private val sleep = mutableStateOf<Sleep?>(null)
    private var sleepJob: kotlinx.coroutines.Job? = null

    private fun sleepIn(minutes: Int?) {
        sleepJob?.cancel()
        sleep.value = minutes?.let { Sleep.At(it, android.os.SystemClock.elapsedRealtime() + it * 60_000L) }
        val at = sleep.value as? Sleep.At ?: return
        sleepJob = lifecycleScope.launch {
            delay(at.elapsedMs - android.os.SystemClock.elapsedRealtime())
            sleep.value = null
            nextCard.value = null // no countdown into the next episode
            if (!paused.value) togglePause()
            savePosition()
            // Let the screen turn off; playing again keeps it on (see PlayerScreen).
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun sleepAtEnd() { sleepJob?.cancel(); sleep.value = Sleep.EndOfVideo }

    private val aspect by lazy { mutableStateOf(PlayerAspect.load(this)) }
    private val rotationLocked = mutableStateOf(false)

    /** Fit keeps the whole picture, Crop fills the screen, Stretch ignores the video's shape. */
    private fun applyAspect(mode: PlayerAspect) = mpvSend {
        MPVLib.setPropertyString("keepaspect", if (mode == PlayerAspect.STRETCH) "no" else "yes")
        MPVLib.setPropertyString("panscan", if (mode == PlayerAspect.CROP) "1.0" else "0.0")
        MPVLib.setPropertyString("video-aspect-override", when (mode) {
            PlayerAspect.R16_9 -> "16:9"
            PlayerAspect.R4_3 -> "4:3"
            else -> "-1"
        })
    }

    private fun cycleAspect(): PlayerAspect = setAspect(aspect.value.next())

    /** Bumped on every user change, so the big center label shows once. */
    private val aspectFlash = mutableIntStateOf(0)

    private fun setAspect(mode: PlayerAspect): PlayerAspect {
        aspect.value = mode
        aspectFlash.intValue++
        PlayerAspect.save(this, mode)
        applyAspect(mode)
        return mode
    }

    /** Lock keeps the side the screen is on now; unlocked follows the sensor between both landscape sides. */
    private fun toggleRotationLock(): Boolean {
        val lock = !rotationLocked.value
        rotationLocked.value = lock
        unlockWhen = 0
        requestedOrientation = if (lock) ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else if (pageMode) ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        return lock
    }


    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun PlayerScreen(
        surface: (Context) -> SurfaceView,
        onBack: () -> Unit,
        compact: Boolean = false,
        tabletSplit: Boolean = false,
    ) {
        val tv = LocalIsTv.current
        var controls by remember { mutableStateOf(true) }
        var touchTick by remember { mutableIntStateOf(0) }
        val rootFocus = remember { FocusRequester() }
        val playFocus = remember { FocusRequester() }
        var sliderDragging by remember { mutableStateOf(false) }
        var sliderValue by remember { mutableFloatStateOf(0f) }
        var popup by remember { mutableStateOf<String?>(null) }
        var popupSub by remember { mutableStateOf<String?>(null) }
        var popupLevel by remember { mutableStateOf<Float?>(null) }
        var fast by remember { mutableStateOf(false) }
        // Hold speed as in mpvEx: starts at 2x, slide to change, swipe up while holding to keep it.
        var holdSpeed by remember { mutableStateOf(2.0) }
        var speedLocked by remember { mutableStateOf(false) }
        val view = androidx.compose.ui.platform.LocalView.current
        var trackSheet by remember { mutableStateOf<String?>(null) }
        // Double-tap skip streak, like MX Player: side (-1 / +1) and seconds so far.
        var skipSide by remember { mutableIntStateOf(0) }
        var skipTotal by remember { mutableIntStateOf(0) }
        var skipTick by remember { mutableIntStateOf(0) }
        var scrubOrigin by remember { mutableStateOf<Double?>(null) }
        // After release, hold the bar at the target until mpv gets there (no jump back).
        var pendingSeek by remember { mutableStateOf<Double?>(null) }
        var lastScrubAt by remember { mutableStateOf(0L) }
        // Read [position] and [cached] only in callbacks, effects, and the small time label and seek
        // bar below: a read here would recompose the whole screen on every step of the clock.
        val dur by duration
        val isPaused by paused
        val wait by waits
        val seekingNow = wait.seekPending
        // Never spin forever if mpv drops a seek.
        LaunchedEffect(seekingNow) { if (seekingNow) { delay(20_000); gate.seekGaveUp() } }

        // Touch lock: full screen only, and it holds the rotation too.
        var locked by remember { mutableStateOf(false) }
        var lockNudge by remember { mutableIntStateOf(0) }
        var lockTookRotation by remember { mutableStateOf(false) }
        fun lockTouch() {
            locked = true; controls = false; trackSheet = null
            lockTookRotation = !rotationLocked.value
            if (lockTookRotation) toggleRotationLock()
        }
        fun unlockTouch() {
            locked = false; controls = true; touchTick++
            if (lockTookRotation && rotationLocked.value) toggleRotationLock()
            lockTookRotation = false
        }
        LaunchedEffect(compact, nextCard.value) { if (locked && (compact || nextCard.value != null)) unlockTouch() }
        var guide by remember { mutableStateOf(!tv && !GestureGuide.seen(this@PlayerActivity)) }
        val isCasting = cast.tv.value != null
        val phoneWatch by castPhoneWatch
        val phoneMuted by castPhoneMuted
        // Opening a file also holds mpv paused; the screen stays on for that.
        // While casting to a TV without watching on the phone, let the phone screen sleep normally.
        LaunchedEffect(isPaused, wait.waitingForLength, isCasting, phoneWatch) {
            val keepScreenOn = (!isCasting || phoneWatch) && (!isPaused || wait.waitingForLength)
            if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        BackHandler(onBack = onBack)
        BackHandler(enabled = locked) { lockNudge++ }
        BackHandler(enabled = trackSheet != null) { trackSheet = null; controls = true; touchTick++ }
        BackHandler(enabled = nextCard.value != null) { nextCard.value = null; controls = true; touchTick++ }
        LaunchedEffect(controls, touchTick, isPaused, sliderDragging, trackSheet, isCasting, phoneWatch) {
            if (controls && !isPaused && !sliderDragging && trackSheet == null && (!isCasting || phoneWatch)) {
                delay(3500)
                controls = false
            }
        }
        LaunchedEffect(pendingSeek) {
            val target = pendingSeek ?: return@LaunchedEffect
            withTimeoutOrNull(4000) {
                // Only news counts: the place before the seek may already be near the target.
                snapshotFlow { position.doubleValue to waits.value }.drop(1)
                    .first { (at, wait) -> kotlin.math.abs(at - target) < 3 && !wait.mpvSeeking }
            }
            pendingSeek = null
        }
        LaunchedEffect(skipTick) {
            if (skipSide != 0) { delay(PlayerGestures.STREAK_MS); skipSide = 0; skipTotal = 0 }
        }
        LaunchedEffect(controls) { controlsVisible = controls }
        val currentPlaylistPos by playlistPos
        val pipNow by inPip
        // The piece list is the costly part and only a drag needs it fresh: read it as a drag
        // starts and every second during it, otherwise now and then while the bar is shown.
        // With the bar hidden only the loading circle needs news (peers and speed); with the
        // screen off or the app away, nothing does.
        val dragging = scrubOrigin != null || sliderDragging
        val barShown = controls || dragging
        val loading = wait.spinning(paused = isPaused, scrubbing = dragging)
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        // One read per episode even while hidden: a seek needs the file's size.
        LaunchedEffect(currentPlaylistPos) { if (!barShown) withContext(Dispatchers.IO) { refreshTorrentInfo(withPieces = false) } }
        LaunchedEffect(barShown, loading && !barShown, currentPlaylistPos, dragging, pipNow, lifecycleOwner) {
            if (pipNow || !(barShown || loading)) return@LaunchedEffect
            lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                var round = 0
                while (true) {
                    val withPieces = barShown && (dragging || round % 3 == 0)
                    withContext(Dispatchers.IO) { refreshTorrentInfo(withPieces) }
                    round++
                    delay(if (dragging) 1_000L else 2_000L)
                }
            }
        }

        /**
         * While dragging: show where it lands and move the picture like a normal
         * player when that spot is already downloaded or buffered. Spots not yet
         * downloaded are only prefetched, then seeked once on release.
         */
        fun seekPopup(target: Double) {
            val pos = position.doubleValue
            val origin = scrubOrigin ?: pos.also { scrubOrigin = it }
            val now = System.currentTimeMillis()
            val scrub = PlayerGestures.scrub(
                target = target, origin = origin, position = pos, bufferedUntil = cached.doubleValue,
                ready = if (dur > 0) readyAt((target / dur).toFloat()) else null,
                sinceLastSeekMs = now - lastScrubAt, mpvSeeking = gate.view.mpvSeeking,
            )
            val chapterName = PlayerGestures.chapterTitle(
                chapters.value,
                PlayerGestures.chapterAt(chapters.value, target),
            ) { getString(R.string.player_chapter, it) }
            // Chapter name under the clock (YouTube-style); keep "will buffer" beside it when needed.
            popup = scrub.label
            popupSub = listOfNotNull(chapterName, scrub.note).joinToString(" · ").ifEmpty { null }
            popupLevel = null
            when (scrub.action) {
                PlayerGestures.ScrubAction.SEEK_NOW -> { lastScrubAt = now; if (!casting) seekTo(target) } // a TV moves once, on release
                PlayerGestures.ScrubAction.PREFETCH -> prefetchFor(target, dur)
                PlayerGestures.ScrubAction.WAIT -> {}
            }
        }
        fun endScrub() { scrubOrigin = null; popup = null; popupSub = null }

        LaunchedEffect(controls, trackSheet, nextCard.value) {
            if (!tv) return@LaunchedEffect
            if (controls && trackSheet == null && nextCard.value == null) {
                runCatching { playFocus.requestFocus() }
            } else if (!controls && trackSheet == null && nextCard.value == null) {
                runCatching { rootFocus.requestFocus() }
            }
        }

        // Loading: waiting for data while playing, for the length, or for a seek (paused or not).
        val waiting = if (cast.tv.value != null) cast.busy.value
            else wait.spinning(paused = isPaused, scrubbing = scrubOrigin != null || sliderDragging)
        // A wait shorter than this shows nothing, so a quick jump does not flash the circle.
        // Opening a file shows it at once.
        var waitedLong by remember { mutableStateOf(waiting) }
        LaunchedEffect(waiting, wait.waitingForLength) {
            if (waiting && !waitedLong && !wait.waitingForLength) delay(250)
            waitedLong = waiting
        }
        val spinning = waiting && waitedLong
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black)
                .focusRequester(rootFocus)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    touchTick++
                    when (ev.key) {
                        Key.MediaPlayPause -> { togglePause(); controls = true; true }
                        Key.MediaPlay -> { if (isPaused) togglePause(); controls = true; true }
                        Key.MediaPause -> { if (!isPaused) togglePause(); controls = true; true }
                        Key.MediaStop -> { onBack(); true }
                        Key.MediaRewind -> {
                            seekBy(-PlayerGestures.SKIP_SECONDS)
                            skipSide = -1; skipTotal += PlayerGestures.SKIP_SECONDS; skipTick++
                            true
                        }
                        Key.MediaFastForward -> {
                            seekBy(PlayerGestures.SKIP_SECONDS)
                            skipSide = 1; skipTotal += PlayerGestures.SKIP_SECONDS; skipTick++
                            true
                        }
                        Key.MediaNext -> { next(); true }
                        Key.MediaPrevious -> { previous(); true }
                        Key.Captions, Key.C -> { trackSheet = "sub"; controls = false; true }
                        else -> {
                            if (trackSheet != null) {
                                if (ev.key == Key.Escape) { trackSheet = null; controls = true; touchTick++; true }
                                else false
                            } else if (nextCard.value != null) {
                                if (ev.key == Key.Escape) { nextCard.value = null; controls = true; touchTick++; true }
                                else false
                            } else if (!controls) {
                                when (ev.key) {
                                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                        togglePause(); controls = true; true
                                    }
                                    Key.DirectionLeft -> {
                                        seekBy(-PlayerGestures.SKIP_SECONDS)
                                        skipSide = -1; skipTotal += PlayerGestures.SKIP_SECONDS; skipTick++
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        seekBy(PlayerGestures.SKIP_SECONDS)
                                        skipSide = 1; skipTotal += PlayerGestures.SKIP_SECONDS; skipTick++
                                        true
                                    }
                                    Key.DirectionUp, Key.DirectionDown, Key.Menu -> {
                                        controls = true; true
                                    }
                                    else -> false
                                }
                            } else {
                                when (ev.key) {
                                    Key.Spacebar -> { togglePause(); true }
                                    Key.Back, Key.Escape -> {
                                        if (tv) { controls = false; true } else false
                                    }
                                    else -> false
                                }
                            }
                        }
                    }
                },
        ) {
            AndroidView(factory = surface, modifier = Modifier.fillMaxSize().layout { video, c ->
                val at = if (inPip.value) PipFrame.place(c.maxWidth, c.maxHeight, bufferSize.width, bufferSize.height, shownAspect())
                    else PipFrame.Place(0, 0, c.maxWidth, c.maxHeight)
                val placed = video.measure(androidx.compose.ui.unit.Constraints.fixed(at.width, at.height))
                layout(c.maxWidth, c.maxHeight) { placed.place(at.x, at.y) }
            })

            if (inPip.value) return@Box
            // Gesture layer: tap, double tap, hold for 2x, swipes.
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        var held = false
                        var streakPress = false
                        var edgePress = false
                        fun sideOf(x: Float) = PlayerGestures.side(x, size.width.toFloat())
                        val skip = PlayerGestures.SKIP_SECONDS
                        detectTapGestures(
                            onPress = press@{ o ->
                                held = false
                                edgePress = edgeTouch
                                if (edgePress) { streakPress = false; tryAwaitRelease(); return@press }
                                // During a skip streak every tap on the same side adds 10 s at once.
                                val side = sideOf(o.x)
                                streakPress = side != 0 && side == skipSide
                                if (streakPress) { seekBy(skip * side); skipTotal += skip; skipTick++ }
                                coroutineScope {
                                    val hold = launch {
                                        delay(PlayerGestures.HOLD_MS)
                                        held = true; speedLocked = false; holdSpeed = 2.0; fast = true; setSpeed(2.0)
                                    }
                                    tryAwaitRelease()
                                    hold.cancel()
                                    if (held) { if (!speedLocked) setSpeed(normalSpeed.value); fast = false }
                                }
                            },
                            onTap = { if (!held && !streakPress && !edgePress) { controls = !controls; touchTick++ } },
                            onDoubleTap = { o ->
                                if (!streakPress && !edgePress) {
                                    val side = sideOf(o.x)
                                    if (side == 0) togglePause()
                                    else { seekBy(skip * side); skipSide = side; skipTotal = skip; skipTick++ }
                                }
                            },
                        )
                    }
                    .pointerInput(compact) {
                        // Small player on the page: swipe up goes full screen, swipe down to PiP (as on YouTube);
                        // no brightness, volume or drag-seek there, the page scrolls instead.
                        // Swipes as in mpvEx: measured from where the finger went down.
                        // Clearly sideways (over 30 px and twice the vertical move) seeks
                        // 0.05 s per pixel with the video paused, and resumes on release.
                        // Up/down: left half brightness, right half volume.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (edgeTouch) return@awaitEachGesture // belongs to the system
                            val start = down.position
                            val startAt = System.currentTimeMillis()
                            var mode = Drag.NONE
                            var speedX = 0f
                            var speedY = 0f
                            var level = 0f
                            var origin = 0.0
                            var target = 0.0
                            var wasPaused = false
                            fun finish(apply: Boolean) {
                                if (mode == Drag.SEEK) {
                                    if (apply) { pendingSeek = target; seekTo(target) }
                                    if (!wasPaused && (!casting || castPhoneWatch.value)) {
                                        mpvSend { MPVLib.setPropertyBoolean("pause", false) }
                                    }
                                }
                                if (mode != Drag.NONE) { endScrub(); popupLevel = null }
                            }
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } > 1) { finish(false); break }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) { finish(true); break }
                                val dx = change.position.x - start.x
                                val dy = change.position.y - start.y
                                if (mode == Drag.NONE) {
                                    val decided = PlayerGestures.dragStart(
                                        dx = dx, dy = dy, elapsedMs = System.currentTimeMillis() - startAt,
                                        startX = start.x, width = size.width.toFloat(),
                                        holding = fast, sheetOpen = trackSheet != null, compact = compact,
                                    )
                                    mode = decided.mode
                                    when (decided.swipe) {
                                        PlayerGestures.Swipe.FULLSCREEN -> setFullscreen(true)
                                        // Swipe down: keep playing in the small window, the library behind it.
                                        PlayerGestures.Swipe.PIP -> { controls = false; enterPip() }
                                        PlayerGestures.Swipe.NONE -> {}
                                    }
                                    if (mode == Drag.SPEED) { speedX = change.position.x; speedY = change.position.y }
                                    when (mode) {
                                        Drag.VOLUME -> level = volumeFraction()
                                        Drag.BRIGHTNESS -> level = currentBrightness()
                                        Drag.SEEK -> {
                                            origin = position.doubleValue; target = origin
                                            wasPaused = paused.value
                                            if (!wasPaused && (!casting || castPhoneWatch.value)) {
                                                mpvSend { MPVLib.setPropertyBoolean("pause", true) }
                                            }
                                            controls = true; touchTick++ // show the bar while swiping
                                        }
                                        else -> {}
                                    }
                                }
                                when (mode) {
                                    Drag.VOLUME -> {
                                        val v = PlayerGestures.level(level, dy, size.height.toFloat())
                                        setVolume(v)
                                        popup = getString(R.string.player_volume, (v * 100).roundToInt()); popupSub = null; popupLevel = v
                                    }
                                    Drag.BRIGHTNESS -> {
                                        val v = PlayerGestures.level(level, dy, size.height.toFloat())
                                        setBrightness(v)
                                        popup = getString(R.string.player_brightness, (v * 100).roundToInt()); popupSub = null; popupLevel = v
                                    }
                                    Drag.SEEK -> {
                                        val next = PlayerGestures.seekTarget(origin, dx, dur)
                                        if (next.toInt() != target.toInt()) {
                                            target = next
                                            seekPopup(target)
                                            pendingSeek = target // bar follows the finger
                                        }
                                        touchTick++
                                    }
                                    Drag.SPEED -> if (fast) {
                                        // Right is faster, left is slower.
                                        val next = PlayerGestures.holdSpeed(change.position.x - speedX, size.width.toFloat())
                                        if (next != holdSpeed) {
                                            holdSpeed = next; setSpeed(next)
                                            view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                        }
                                        // Swipe up while holding keeps this speed after letting go.
                                        if (!speedLocked && speedY - change.position.y > 60.dp.toPx()) {
                                            speedLocked = true
                                            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                        }
                                    }
                                    Drag.NONE, Drag.IGNORE -> {}
                                }
                                // Once a swipe is decided, taps, double taps and hold-for-2x stand down.
                                // Speed sliding leaves the touch to the hold, which resets on release.
                                if (mode != Drag.NONE && mode != Drag.SPEED) change.consume()
                            }
                        }
                    },
            )

            // Spinner only when controls are hidden; with controls, the play button shows it.
            if (spinning && !controls) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(44.dp), color = Color.White, strokeWidth = 3.dp)
                    swarm.value?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(it, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
            }

            // The phone's own picture stands still while a TV plays: say where the video is instead.
            if (!inPip.value && !phoneWatch) cast.tv.value?.let { on ->
                val compactOverlayWithControls = compact && controls
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)),
                    contentAlignment = if (compact && !controls) Alignment.Center else Alignment.TopCenter,
                ) {
                    if (compactOverlayWithControls) {
                        Row(
                            Modifier.padding(top = 46.dp, start = 12.dp, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.CastConnected, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text(
                                stringResource(R.string.cast_playing_on, on.name),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            CastPill(Icons.Filled.Smartphone, stringResource(R.string.cast_watch_here), {
                                setCastPhoneWatch(true); touchTick++
                            }, compact = true, containerColor = Color.White.copy(alpha = 0.24f))
                            CastPill(Icons.Filled.Close, stringResource(R.string.cast_disconnect), {
                                cast.stop(); leaveCast(resumeOnPhone = true); touchTick++
                            }, compact = true, containerColor = Color.White.copy(alpha = 0.14f))
                        }
                    } else {
                        Column(
                            Modifier.padding(top = if (compact) 0.dp else 72.dp, start = 16.dp, end = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CastConnected, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.cast_playing_on, on.name),
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CastPill(Icons.Filled.Smartphone, stringResource(R.string.cast_watch_here), {
                                    setCastPhoneWatch(true); touchTick++
                                }, compact = compact, containerColor = Color.White.copy(alpha = 0.24f))
                                CastPill(Icons.Filled.Close, stringResource(R.string.cast_disconnect), {
                                    cast.stop(); leaveCast(resumeOnPhone = true); touchTick++
                                }, compact = compact, containerColor = Color.White.copy(alpha = 0.14f))
                            }
                        }
                    }
                }
            }
            // The intro is offered without a tap, for its first seconds; later it comes with the controls.
            val inIntro by remember { derivedStateOf { introNow()?.target(position.doubleValue, duration.doubleValue) != null } }
            var introOffer by remember { mutableStateOf(false) }
            LaunchedEffect(inIntro, playlistPos.intValue) {
                introOffer = inIntro
                if (inIntro) { delay(12_000); introOffer = false }
            }
            AnimatedVisibility(introOffer && inIntro && !controls && !locked && !compact && !inPip.value && trackSheet == null && nextCard.value == null,
                enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomEnd)) {
                SkipPill(Modifier.navigationBarsPadding().padding(end = 32.dp, bottom = 72.dp)) {
                    introNow()?.target(position.doubleValue, duration.doubleValue)?.let { pendingSeek = it; seekExactly(it) }
                }
            }
            AnimatedVisibility(controls && nextCard.value == null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize()) {
                    val iconSize = if (compact) 24.dp else 27.dp
                    // Shade only top and bottom so the picture stays clear.
                    Box(Modifier.fillMaxWidth().height(if (compact) 64.dp else 110.dp).align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))))
                    Box(Modifier.fillMaxWidth().height(if (compact) 80.dp else 170.dp).align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))

                    // Top: back, title, and optional Dual Watch status pills.
                    Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = if (compact) 4.dp else if (tv) 40.dp else 24.dp, vertical = if (compact) 0.dp else if (tv) 18.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onBack, modifier = Modifier.tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                                if (compact || pageMode) Icon(Icons.Filled.KeyboardArrowDown, stringResource(if (compact) R.string.action_back else R.string.player_exit_fullscreen),
                                    tint = Color.White, modifier = Modifier.size(30.dp))
                                else Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Color.White, modifier = Modifier.size(iconSize))
                            }
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                if (!compact) Text(episodeTitle(title.value), color = Color.White, style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                // Downloads show progress; Direct Play keeps video in RAM, so a percentage means nothing there.
                                val lead = if (directPlay.value) stringResource(R.string.player_direct_play_ram) else fileDone.value?.let { stringResource(R.string.player_downloaded_pct, it.toString()) }
                                val info = listOfNotNull(lead, swarm.value).joinToString("  ·  ")
                                if (info.isNotEmpty()) Text(info, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (!tv) IconButton(onClick = { trackSheet = "cast"; controls = false }) {
                                Icon(if (cast.tv.value != null) Icons.Filled.CastConnected else Icons.Filled.Cast,
                                    stringResource(R.string.cast_title), tint = Color.White, modifier = Modifier.size(iconSize))
                            }
                            IconButton(onClick = { trackSheet = "audio"; controls = false }, modifier = Modifier.tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                                Icon(Icons.Filled.Audiotrack, stringResource(R.string.player_audio), tint = Color.White, modifier = Modifier.size(iconSize))
                            }
                            IconButton(onClick = { trackSheet = "sub"; controls = false }, modifier = Modifier.tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                                Icon(Icons.Filled.Subtitles, stringResource(R.string.player_subtitles), tint = Color.White, modifier = Modifier.size(iconSize))
                            }
                            // Tap / D-pad center: next aspect. Long press: pick from a list, like audio and subtitles.
                            val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                            if (!compact) Box(
                                Modifier.size(48.dp)
                                    .tvFocusRing(shape = CircleShape, focusedColor = Color.White)
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = { cycleAspect(); touchTick++ },
                                        onLongClick = {
                                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                            trackSheet = "aspect"; controls = false
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.AspectRatio, stringResource(R.string.player_aspect_hold, aspect.value.displayLabel()),
                                    tint = Color.White, modifier = Modifier.size(iconSize))
                            }
                            if (!compact && !tv) IconButton(onClick = { toggleRotationLock(); touchTick++ }, modifier = Modifier.tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                                Icon(
                                    if (rotationLocked.value) Icons.Filled.ScreenLockRotation else Icons.Filled.ScreenRotation,
                                    stringResource(if (rotationLocked.value) R.string.player_unlock_rotation else R.string.player_lock_rotation),
                                    tint = Color.White, modifier = Modifier.size(iconSize),
                                )
                            }
                        }
                        if (!isCasting && !compact) ram.value?.let { RamPill(it, tv) { touchTick++ } }
                        if (isCasting && phoneWatch) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = if (compact) 8.dp else if (tv) 40.dp else 24.dp,
                                        vertical = if (compact) 2.dp else 4.dp,
                                    ),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CastPill(Icons.Filled.Tv, stringResource(R.string.cast_tv_only), {
                                    setCastPhoneWatch(false); touchTick++
                                }, compact = true, containerColor = Color.Black.copy(alpha = 0.58f))
                                Spacer(Modifier.width(8.dp))
                                CastPill(
                                    if (phoneMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    stringResource(if (phoneMuted) R.string.cast_phone_muted else R.string.cast_phone_sound),
                                    { toggleCastPhoneMute(); touchTick++ },
                                    compact = true,
                                    containerColor = if (phoneMuted) Color.Black.copy(alpha = 0.58f) else Color.White.copy(alpha = 0.26f),
                                )
                                Spacer(Modifier.width(8.dp))
                                CastPill(Icons.Filled.Close, stringResource(R.string.cast_disconnect), {
                                    cast.stop(); leaveCast(resumeOnPhone = true); touchTick++
                                }, compact = true, containerColor = Color.Black.copy(alpha = 0.58f))
                            }
                        }
                    }

                    // Center: rewind, play/pause, forward.
                    val side = if (compact) 52.dp else 64.dp
                    val sideIcon = if (compact) 32.dp else 40.dp
                    val mid = if (compact) 60.dp else 80.dp
                    val midIcon = if (compact) 38.dp else 50.dp
                    // A series adds Previous and Next episode on both sides.
                    val episodes = items.size > 1
                    val at = playlistPos.intValue
                    val gap = when { compact && episodes -> 14.dp; compact -> 40.dp; episodes -> 40.dp; else -> 56.dp }
                    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        if (episodes) IconButton(onClick = { previous(); touchTick++ }, enabled = at > 0, modifier = Modifier.size(side).tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                            Icon(Icons.Filled.SkipPrevious, stringResource(R.string.player_prev_episode), tint = Color.White.copy(alpha = if (at > 0) 1f else 0.35f),
                                modifier = Modifier.size(sideIcon))
                        }
                        IconButton(onClick = { seekBy(-10); touchTick++ }, modifier = Modifier.size(side).tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                            Icon(Icons.Filled.Replay10, stringResource(R.string.player_back_10), tint = Color.White, modifier = Modifier.size(sideIcon))
                        }
                        androidx.compose.material3.FilledTonalIconButton(
                            onClick = { togglePause(); touchTick++ },
                            modifier = Modifier.size(mid).focusRequester(playFocus).tvFocusRing(shape = CircleShape, focusedColor = Color.White),
                            colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.Black.copy(alpha = 0.4f), contentColor = Color.White),
                        ) {
                            when {
                                spinning -> CircularProgressIndicator(Modifier.size(if (compact) 34.dp else 44.dp), color = Color.White, strokeWidth = 3.dp)
                                isPaused -> Icon(Icons.Filled.PlayArrow, stringResource(R.string.action_play), modifier = Modifier.size(midIcon))
                                else -> Icon(Icons.Filled.Pause, stringResource(R.string.action_pause), modifier = Modifier.size(midIcon))
                            }
                        }
                        IconButton(onClick = { seekBy(10); touchTick++ }, modifier = Modifier.size(side).tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                            Icon(Icons.Filled.Forward10, stringResource(R.string.player_forward_10), tint = Color.White, modifier = Modifier.size(sideIcon))
                        }
                        if (episodes) IconButton(onClick = { next(); touchTick++ }, enabled = at < items.size - 1, modifier = Modifier.size(side).tvFocusRing(shape = CircleShape, focusedColor = Color.White)) {
                            Icon(Icons.Filled.SkipNext, stringResource(R.string.player_next_episode), tint = Color.White.copy(alpha = if (at < items.size - 1) 1f else 0.35f),
                                modifier = Modifier.size(sideIcon))
                        }
                    }

                    // Bottom: time, seek bar, then actions.
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(
                        when {
                            tabletSplit -> Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)
                            compact -> Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp)
                            else -> Modifier.navigationBarsPadding().padding(start = if (tv) 48.dp else 32.dp, end = if (tv) 48.dp else 32.dp, top = 14.dp, bottom = if (tv) 32.dp else 28.dp)
                        }
                    )) {
                        val shown = { if (sliderDragging) sliderValue.toDouble() else pendingSeek ?: position.doubleValue }
                        val introEnd by remember(dur) { derivedStateOf { introNow()?.target(shown(), dur) } }
                        if (!compact) introEnd?.let { target ->
                            SkipPill(Modifier.align(Alignment.End).padding(bottom = 6.dp)) {
                                pendingSeek = target; seekExactly(target); touchTick++
                            }
                        }
                        // As on YouTube: "0:03 / 1:34:17" on the left, the screen-size button on the right.
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            // The buttons keep their size; the text gives way on a narrow screen.
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            PlayedLabel(shown)
                            Text(" / " + clock(dur), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge)
                            BufferedLabel(compact)
                            }
                            val casting = cast.tv.value != null // a TV keeps its own speed
                            val button = Modifier.size(48.dp).tvFocusRing(shape = CircleShape, focusedColor = Color.White)
                            if (compact) IconButton(onClick = { trackSheet = "more"; controls = false }, modifier = button) {
                                Icon(Icons.Filled.MoreVert, stringResource(R.string.player_more), tint = Color.White)
                            } else {
                                if (!casting) IconButton(onClick = { trackSheet = "speed"; controls = false }, modifier = button) {
                                    if (normalSpeed.value == 1.0) Icon(Icons.Filled.Speed, stringResource(R.string.player_speed), tint = Color.White, modifier = Modifier.size(27.dp))
                                    else Text(speedLabel(normalSpeed.value), color = Color.White, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge)
                                }
                                IconButton(onClick = { trackSheet = "sleep"; controls = false }, modifier = button) {
                                    Icon(if (sleep.value != null) Icons.Filled.Bedtime else Icons.Outlined.Bedtime, stringResource(R.string.player_sleep),
                                        tint = Color.White, modifier = Modifier.size(25.dp))
                                }
                                if (!tv) IconButton(onClick = { lockTouch() }, modifier = button) {
                                    Icon(Icons.Outlined.Lock, stringResource(R.string.player_lock), tint = Color.White, modifier = Modifier.size(25.dp))
                                }
                            }
                            // Small window, then full screen in/out, side by side.
                            if (Build.VERSION.SDK_INT >= 26 && !tv) IconButton(onClick = { controls = false; enterPip() },
                                modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.PictureInPictureAlt, stringResource(R.string.player_pip), tint = Color.White,
                                    modifier = Modifier.size(if (compact) 24.dp else 27.dp))
                            }
                            if (compact) IconButton(onClick = { setFullscreen(true); touchTick++ }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Fullscreen, stringResource(R.string.player_fullscreen), tint = Color.White, modifier = Modifier.size(28.dp))
                            } else if (pageMode) IconButton(onClick = { setFullscreen(false); touchTick++ }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.FullscreenExit, stringResource(R.string.player_exit_fullscreen), tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                        }
                        SeekBar(
                            fraction = { if (dur > 0) (shown() / dur).toFloat().coerceIn(0f, 1f) else 0f },
                            buffered = { bufferedParts.value },
                            chapters = remember(chapters.value, dur) {
                                PlayerGestures.chapterMarkerFractions(chapters.value, dur)
                            },
                            onDrag = { f ->
                                sliderDragging = true; sliderValue = (f * dur).toFloat()
                                seekPopup(sliderValue.toDouble()); touchTick++
                            },
                            onDragEnd = {
                                pendingSeek = sliderValue.toDouble()
                                seekTo(sliderValue.toDouble()); sliderDragging = false; endScrub(); touchTick++
                            },
                            onStepSeek = { deltaSeconds ->
                                if (dur > 0) {
                                    val target = ((pendingSeek ?: position.doubleValue) + deltaSeconds).coerceIn(0.0, dur)
                                    pendingSeek = target
                                    prefetchFor(target, dur)
                                    seekTo(target)
                                    touchTick++
                                }
                            },
                        )
                    }
                }
            }

            // Up next: the following episode starts after a countdown (Play next on); Cancel stays on this one.
            nextCard.value?.let { upNext ->
                val auto = remember(upNext) { (application as WebtorApp).session.ui.value.playNext }
                var left by remember(upNext) { mutableIntStateOf(Policy.play.playNextCountdownSeconds) }
                // Counts in the small window too; only the card is hidden there.
                LaunchedEffect(upNext) {
                    if (!auto) return@LaunchedEffect
                    while (left > 0) { delay(1000); left-- }
                    switchTo(upNext)
                }
                if (!inPip.value) {
                    val nextPlayFocus = remember(upNext) { FocusRequester() }
                    LaunchedEffect(upNext, tv) {
                        if (tv) runCatching { nextPlayFocus.requestFocus() }
                    }
                    Column(
                        Modifier.align(Alignment.Center).padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.75f))
                            .padding(horizontal = if (compact) 14.dp else 20.dp, vertical = if (compact) 8.dp else 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(if (auto) stringResource(R.string.player_up_next_in, left) else stringResource(R.string.player_up_next), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                        Text(episodeTitle(items.getOrNull(upNext)?.name.orEmpty()), color = Color.White,
                            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { nextCard.value = null; controls = true }, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp), focusedColor = Color.White)) { Text(stringResource(R.string.action_cancel), color = Color.White) }
                            androidx.compose.material3.Button(
                                onClick = { switchTo(upNext) },
                                modifier = Modifier.focusRequester(nextPlayFocus).tvFocusRing(shape = RoundedCornerShape(20.dp), focusedColor = Color.White),
                            ) {
                                Icon(Icons.Filled.SkipNext, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.player_play_now))
                            }
                        }
                    }
                }
            }

            trackSheet?.let { type ->
                // The small player is too short for the list: show it over the whole window.
                if (compact) androidx.compose.ui.window.Popup(
                    onDismissRequest = { trackSheet = null },
                    properties = androidx.compose.ui.window.PopupProperties(focusable = true),
                ) { TrackSheet(type, onDismiss = { trackSheet = null }, compact = true, onSheet = { trackSheet = it }, onSpeed = { speedLocked = false }) }
                else TrackSheet(type, onDismiss = { trackSheet = null }, compact = false, onSheet = { trackSheet = it }, onSpeed = { speedLocked = false })
            }

            // Double-tap skip: a soft arc on that side with the running total, like MX Player.
            if (skipSide != 0) {
                val left = skipSide < 0
                Box(
                    Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd)
                        .fillMaxHeight().fillMaxWidth(0.36f)
                        .clip(if (left) RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)
                              else RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                        .background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (left) Icons.Filled.FastRewind else Icons.Filled.FastForward, null,
                            tint = Color.White, modifier = Modifier.size(32.dp))
                        Text(stringResource(R.string.player_skipped, skipTotal), color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Small player on the details page: one small line just above the
            // play button, clear of the title bar.
            if (compact) popup?.let { text ->
                Text(
                    text + (popupSub?.let { "  ·  $it" } ?: ""),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.Center).offset(y = (-48).dp)
                        .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
            // Small pop-up for swipes and seeking.
            if (!compact) popup?.let { text ->
                Column(
                    Modifier.align(Alignment.TopCenter).padding(top = if (compact) 12.dp else 72.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(text, color = Color.White, style = MaterialTheme.typography.titleSmall)
                    popupLevel?.let { lv ->
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.width(110.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxWidth(lv).height(3.dp).background(Color.White))
                        }
                    }
                    popupSub?.let {
                        Text(it, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Aspect change: show the new mode big in the center for a moment.
            var aspectLabel by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(aspectFlash.intValue) {
                if (aspectFlash.intValue == 0) return@LaunchedEffect
                aspectLabel = getString(aspect.value.labelRes)
                kotlinx.coroutines.delay(1200)
                aspectLabel = null
            }
            AnimatedVisibility(aspectLabel != null && !inPip.value, enter = fadeIn(), exit = fadeOut(),
                // Halfway between the top bar and the play button, so it never covers either.
                modifier = Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.5f))) {
                Text(aspectLabel.orEmpty(), color = Color.White, style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 24.dp, vertical = 12.dp))
            }

            // Hold speed: one small pill at the top. The hint shows briefly at the start of a hold.
            // Locked speed stays; tap the pill for normal speed.
            var speedHint by remember { mutableStateOf(false) }
            LaunchedEffect(fast) {
                speedHint = fast
                if (fast) { kotlinx.coroutines.delay(1500); speedHint = false }
            }
            if (fast || speedLocked) {
                Column(
                    Modifier.align(Alignment.TopCenter).padding(top = if (compact) 6.dp else 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f))
                            .then(if (speedLocked && !fast) Modifier.clickable { speedLocked = false; holdSpeed = 2.0; setSpeed(normalSpeed.value) } else Modifier)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(speedLabel(holdSpeed), color = Color.White, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(3.dp))
                        Icon(if (speedLocked) Icons.Filled.Lock else Icons.Filled.FastForward, null, tint = Color.White, modifier = Modifier.size(12.dp))
                        if (speedLocked && !fast) {
                            Spacer(Modifier.width(3.dp))
                            Icon(Icons.Filled.Close, stringResource(R.string.player_speed_normal), tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(12.dp))
                        }
                    }
                    if (speedHint && !speedLocked) {
                        Text(
                            stringResource(R.string.player_hold_hint),
                            color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.4f)).padding(horizontal = 8.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            if (locked && nextCard.value == null) TouchLockLayer(lockNudge, onUnlock = { unlockTouch() })
            else if (guide && !compact) GestureGuideLayer { guide = false; GestureGuide.markSeen(this@PlayerActivity) }
        }
    }

    /** Small and see-through, so it does not cover the picture. */
    @Composable
    private fun SkipPill(modifier: Modifier, onClick: () -> Unit) {
        val ink = Color.White.copy(alpha = 0.85f)
        Row(
            modifier.tvFocusRing(shape = RoundedCornerShape(50), focusedColor = Color.White)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.35f))
                .clickable(onClick = onClick)
                .heightIn(min = 30.dp).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.player_skip_intro), color = ink, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Filled.SkipNext, null, tint = ink, modifier = Modifier.size(16.dp))
        }
    }

    private data class RamInfo(
        val usedBytes: Long, val limitBytes: Long, val auto: Boolean,
        /** Parts of the file: where the player reads, and how far from there the video is ready. */
        val read: Float, val readyTo: Float,
        val nextBytes: Long, val nextLength: Long, val resting: Boolean,
    )

    /** Video RAM: a small pill, and what it holds when tapped. */
    @Composable
    private fun RamPill(info: RamInfo, tv: Boolean, onTouch: () -> Unit) {
        var open by remember { mutableStateOf(false) }
        val side = if (tv) 40.dp else 24.dp
        fun mb(bytes: Long) = (bytes / (1024 * 1024)).toString()
        Column(Modifier.padding(start = side + 12.dp, end = side)) {
            Row(
                Modifier.tvFocusRing(shape = RoundedCornerShape(50), focusedColor = Color.White)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))
                    .clickable { open = !open; onTouch() }
                    .heightIn(min = 32.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Filled.Memory, stringResource(R.string.player_ram), tint = Color.White, modifier = Modifier.size(16.dp))
                Text("${mb(info.usedBytes)} / ${mb(info.limitBytes)} MB", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
            if (open) Column(
                Modifier.padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val ahead by remember { derivedStateOf { clock(aheadSec().coerceAtLeast(0.0)) } }
                val toEnd by remember { derivedStateOf { duration.doubleValue > 0 && position.doubleValue + aheadSec() >= duration.doubleValue - 2 } }
                val lines = listOfNotNull(
                    stringResource(if (info.auto) R.string.player_ram_auto else R.string.player_ram_manual, mb(info.limitBytes)),
                    if (toEnd) stringResource(R.string.player_ram_to_end)
                    else stringResource(R.string.player_ram_ahead, ahead),
                    if (info.nextLength > 0) stringResource(R.string.player_ram_next, mb(info.nextBytes),
                        (info.nextBytes * 100 / info.nextLength).coerceIn(0, 100).toInt()) else null,
                    stringResource(if (info.resting) R.string.player_ram_resting else R.string.player_ram_loading),
                )
                lines.forEach { Text(it, color = Color.White, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    /** Time played. Recomposes once a second, when the text changes. */
    @Composable
    private fun PlayedLabel(shown: () -> Double) {
        val latest by rememberUpdatedState(shown)
        val text by remember { derivedStateOf { clock(latest()) } }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }

    private val readyParts = derivedStateOf { readyRanges(spans.value) }
    /** One buffer for the bar and the label: the torrent's ready parts and what mpv read. */
    private val bufferedParts = derivedStateOf {
        val dur = duration.doubleValue
        if (dur <= 0) readyParts.value
        else PlayerGestures.bufferedParts(readyParts.value, (position.doubleValue / dur).toFloat(), (cached.doubleValue / dur).toFloat().coerceAtMost(1f),
            ram.value?.read ?: 0f, ram.value?.readyTo ?: 0f)
    }

    private fun aheadSec(): Double {
        val dur = duration.doubleValue
        if (dur <= 0) return 0.0
        return PlayerGestures.bufferedUntil(bufferedParts.value, (position.doubleValue / dur).toFloat()) * dur - position.doubleValue
    }

    /** How long plays on without waiting; nothing under a second or when the whole file is here. */
    @Composable
    private fun BufferedLabel(compact: Boolean) {
        val ahead by remember { derivedStateOf {
            if (fileDone.value == 100) null else aheadSec().takeIf { it >= 1 }?.let(::clock)
        } }
        ahead?.let {
            Text((if (compact) "  ·  " else "   ·   ") + stringResource(R.string.player_buffered, it),
                color = Color.White.copy(alpha = 0.55f),
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    /** The stretches of the file that are fully here, neighbours joined, positions 0..1. */
    private fun readyRanges(list: List<Span>): List<ClosedFloatingPointRange<Float>> {
        val out = ArrayList<ClosedFloatingPointRange<Float>>()
        for (span in list) {
            if (span.done < 0.99f) continue
            val last = out.lastOrNull()
            if (last != null && span.from - last.endInclusive < 0.0001f) out[out.lastIndex] = last.start..span.to
            else out += span.from..span.to
        }
        return out
    }

    /**
     * Seek bar: dim track, light where the video is buffered, white for what was played, and
     * dark ticks for chapters (YouTube-style parts on the bar).
     */
    @Composable
    private fun SeekBar(
        fraction: () -> Float,
        buffered: () -> List<ClosedFloatingPointRange<Float>>,
        chapters: List<Float> = emptyList(),
        onDrag: (Float) -> Unit,
        onDragEnd: () -> Unit,
        onStepSeek: (Int) -> Unit = {},
    ) {
        var active by remember { mutableStateOf(false) }
        val drag by rememberUpdatedState(onDrag)
        val dragEnd by rememberUpdatedState(onDragEnd)
        val stepSeek by rememberUpdatedState(onStepSeek)
        Canvas(
            Modifier.fillMaxWidth().height(40.dp)
                .tvFocusRing(shape = RoundedCornerShape(8.dp), scaleOnFocus = 1.0f, focusedColor = Color.White)
                .focusable()
                .onKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> { stepSeek(-15); true }
                        Key.DirectionRight -> { stepSeek(15); true }
                        else -> false
                    }
                }
                .pointerInput(Unit) {
                    // One handler for tap and drag: the finger may leave the thin bar
                    // (up or down) and the seek still follows it and lands on release.
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        active = true
                        drag((down.position.x / size.width).coerceIn(0f, 1f))
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) { change.consume(); break }
                                if (change.positionChanged()) drag((change.position.x / size.width).coerceIn(0f, 1f))
                                change.consume()
                            }
                        } finally {
                            active = false
                            dragEnd()
                        }
                    }
                },
        ) {
            // Read here, so a step of the clock only redraws the bar.
            val fraction = fraction()
            val h = (if (active) 6.dp else 4.5.dp).toPx()
            val y = size.height / 2 - h / 2
            val r = CornerRadius(h / 2)
            drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, h), r)
            for (part in buffered()) {
                val width = ((part.endInclusive - part.start) * size.width).coerceAtLeast(1f)
                drawRoundRect(Color.White.copy(alpha = 0.4f), Offset(part.start * size.width, y), Size(width, h),
                    if (width > h) r else CornerRadius.Zero)
            }
            drawRoundRect(Color.White, Offset(0f, y), Size(fraction * size.width, h), r)
            // Chapter ticks on top, like YouTube / the desktop player: a thin dark notch
            // at each part start so segments read clearly on both played and unplayed track.
            val tick = 2.dp.toPx()
            for (at in chapters) {
                drawRect(Color.Black.copy(alpha = 0.7f), Offset(at * size.width - tick / 2, y), Size(tick, h))
            }
            drawCircle(Color.White, radius = (if (active) 10.dp else 8.dp).toPx(), center = Offset(fraction * size.width, size.height / 2))
        }
    }

    @Composable
    private fun CastPill(
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        label: String,
        onClick: () -> Unit,
        compact: Boolean = false,
        containerColor: Color = Color.White.copy(alpha = 0.14f),
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(containerColor)
                .clickable(onClick = onClick)
                .padding(
                    horizontal = if (compact) 10.dp else 14.dp,
                    vertical = if (compact) 5.dp else 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(if (compact) 14.dp else 16.dp))
            Spacer(Modifier.width(if (compact) 5.dp else 6.dp))
            Text(
                label,
                color = Color.White,
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    /** Material panel to pick an audio or subtitle track. */
    /** Confirmation shown when pressing Back would exit while casting to a TV. */
    @Composable
    private fun CastExitDialog(
        tvName: String,
        onPlayOnPhone: () -> Unit,
        onStopAndExit: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Filled.CastConnected, contentDescription = null) },
            title = { Text(stringResource(R.string.cast_exit_title, tvName)) },
            text = { Text(stringResource(R.string.cast_exit_body)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(
                        onClick = onPlayOnPhone,
                        modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp)),
                    ) {
                        Text(stringResource(R.string.cast_exit_play_on_phone))
                    }
                    TextButton(
                        onClick = onStopAndExit,
                        modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp)),
                    ) {
                        Text(
                            stringResource(R.string.cast_exit_stop_and_exit),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp)),
                    ) {
                        Text(stringResource(R.string.cast_exit_cancel))
                    }
                }
            },
        )
    }

    /** Pick a TV, or control/stop the one playing. */
    @Composable
    private fun CastSheet(onDismiss: () -> Unit) {
        LaunchedEffect(Unit) { cast.search() }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }, contentAlignment = Alignment.Center) {
            androidx.compose.material3.Surface(
                modifier = Modifier.width(360.dp).pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(vertical = 14.dp)) {
                    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Cast, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.cast_title), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        if (cast.searching.value) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else TextButton(onClick = { cast.search() }) { Text(stringResource(R.string.cast_search_again)) }
                    }
                    val on = cast.tv.value
                    val phoneWatch by castPhoneWatch
                    val phoneMuted by castPhoneMuted
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(8.dp)) {
                        if (on != null) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.CastConnected, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.cast_playing_on, on.name),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .clickable { setCastPhoneWatch(!phoneWatch); onDismiss() }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (phoneWatch) Icons.Filled.Tv else Icons.Filled.Smartphone,
                                    null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    stringResource(if (phoneWatch) R.string.cast_tv_only_battery else R.string.cast_watch_on_phone_too),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (phoneWatch) {
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                        .clickable { toggleCastPhoneMute() }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        if (phoneMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                        null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        stringResource(if (phoneMuted) R.string.cast_phone_muted else R.string.cast_phone_sound),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            TextButton(
                                onClick = { cast.stop(); leaveCast(resumeOnPhone = true); onDismiss() },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            ) {
                                Text(stringResource(R.string.cast_disconnect_play_phone))
                            }
                        }
                        cast.tvs.filter { it.control != on?.control }.forEach { found ->
                            Text(found.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .clickable { startCast(found); onDismiss() }.padding(horizontal = 12.dp, vertical = 14.dp))
                        }
                        if (on == null && cast.tvs.isEmpty()) Text(
                            stringResource(if (cast.searching.value) R.string.cast_searching else R.string.cast_none_found),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun TrackSheet(type: String, onDismiss: () -> Unit, compact: Boolean, onSheet: (String) -> Unit, onSpeed: () -> Unit) {
        if (type == "cast") return CastSheet(onDismiss)
        if (type == "sublook") return SubtitleLookPanel(subtitleLook.value, compact, ::setSubtitleLook, onDismiss)
        if (type == "speed" || type == "sleep" || type == "more") return SpeedSleepPanel(
            showSpeed = type != "sleep" && cast.tv.value == null, showSleep = type != "speed",
            speed = normalSpeed.value,
            onSpeed = { onSpeed(); normalSpeed.value = it; setSpeed(it) },
            sleep = sleep.value,
            sleepMinutesLeft = minutesLeft(sleep.value, android.os.SystemClock.elapsedRealtime()),
            onSleepMinutes = ::sleepIn, onSleepAtEnd = ::sleepAtEnd, onDismiss = onDismiss,
        )
        val tv = LocalIsTv.current
        val firstFocus = remember(type) { FocusRequester() }
        var list by remember(type) {
            mutableStateOf(if (type == "aspect") PlayerAspect.entries.map { Track(it.name, getString(it.labelRes), getString(it.detailRes), it == aspect.value) } else tracks(type))
        }
        val focusIndex = list.indexOfFirst { it.selected }.coerceAtLeast(0)
        LaunchedEffect(type, tv, list.isNotEmpty()) {
            if (tv && list.isNotEmpty()) runCatching { firstFocus.requestFocus() }
        }
        // Floating box in the centre; long lists scroll inside it instead of being cut off.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }, contentAlignment = Alignment.Center) {
            androidx.compose.material3.Surface(
                modifier = Modifier.width(360.dp)
                    .heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.85f).dp)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(24.dp),
                tonalElevation = 6.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(vertical = 14.dp)) {
                    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(when (type) { "audio" -> Icons.Filled.Audiotrack; "aspect" -> Icons.Filled.AspectRatio; else -> Icons.Filled.Subtitles }, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(when (type) { "audio" -> R.string.player_audio; "aspect" -> R.string.player_aspect; else -> R.string.player_subtitles }), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        val count = if (type == "sub") list.size - 1 else list.size
                        if (count > 0 && type != "aspect") Text("$count", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    if (list.isEmpty() || (type == "sub" && list.size == 1)) {
                        Text(stringResource(if (type == "audio") R.string.player_no_audio else R.string.player_no_subs),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                    }
                    if (type == "sub" && list.size > 1) TextButton(
                        onClick = { onSheet("sublook") },
                        modifier = Modifier.padding(horizontal = 8.dp).tvFocusRing(shape = RoundedCornerShape(20.dp)),
                    ) {
                        Icon(Icons.Filled.FormatSize, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.player_sub_look))
                    }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        list.forEachIndexed { idx, t ->
                            val pick = {
                                if (type == "aspect") PlayerAspect.entries.firstOrNull { it.name == t.id }?.let { setAspect(it) }
                                else { selectTrack(type, t.id); list = tracks(type) }
                                onDismiss()
                            }
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .then(if (idx == focusIndex) Modifier.focusRequester(firstFocus) else Modifier)
                                    .tvFocusRing(shape = RoundedCornerShape(14.dp), scaleOnFocus = 1.01f)
                                    .background(if (t.selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                    .clickable(onClick = pick).padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.RadioButton(selected = t.selected, onClick = pick, modifier = Modifier.size(48.dp))
                                Column(Modifier.padding(start = 4.dp)) {
                                    Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                    if (t.detail.isNotBlank()) Text(t.detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


private fun clock(seconds: Double): String = PlayerGestures.clock(seconds)

/** The few settings the player's theme needs, so it skips every other state change. */
private data class Look(val dark: Boolean, val theme: AppTheme, val reduced: Boolean, val dynamic: Boolean)
private data class DetailSlice(val entry: DownloadEntry?, val error: String?, val deleteRequest: DeleteRequest?)

/** Longest an episode switch waits for the engine before opening the file anyway. */
private const val SWITCH_WAIT_MS = 800L
private const val SUBFONT_VERSION = "2"
private val TEXT_SUBTITLE_EXTS = setOf("srt", "ass", "ssa", "vtt", "smi", "sub")
private val THAI_NAME_REGEX = Regex("""(^|[^a-zA-Z])(th|tha|thai)([^a-zA-Z]|$)""", RegexOption.IGNORE_CASE)

/**
 * Installs the bundled subfont.ttf (updating older unversioned installs) and copies any
 * system Thai fonts into mpv's fonts/ directory for explicit ASS style matching.
 */
internal fun installSubtitleFonts(
    mpvDir: java.io.File,
    openSubfontAsset: () -> java.io.InputStream?,
    systemFontsDir: java.io.File = java.io.File("/system/fonts"),
) {
    mpvDir.mkdirs()
    val font = java.io.File(mpvDir, "subfont.ttf")
    val stamp = java.io.File(mpvDir, "subfont.version")
    val currentVersion = runCatching { stamp.readText().trim() }.getOrNull()
    if (!font.isFile || font.length() == 0L || currentVersion != SUBFONT_VERSION) {
        val tmp = java.io.File(mpvDir, "subfont.ttf.tmp")
        var installed = false
        runCatching {
            openSubfontAsset()?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
                if (tmp.length() > 0L && tmp.renameTo(font)) installed = true
            }
        }
        if (!installed) {
            tmp.delete()
            val pick = listOf("Roboto-Regular.ttf", "NotoSans-Regular.ttf", "DroidSans.ttf", "Roboto-Medium.ttf")
                .map { java.io.File(systemFontsDir, it) }.firstOrNull { it.isFile && it.length() > 0L }
                ?: systemFontsDir.listFiles { f -> f.name.endsWith(".ttf", true) && f.name.contains("Sans", true) }?.firstOrNull()
                ?: systemFontsDir.listFiles { f -> f.name.endsWith(".ttf", true) }?.firstOrNull()
            if (pick != null) {
                pick.copyTo(tmp, overwrite = true)
                if (tmp.length() > 0L && tmp.renameTo(font)) installed = true
            }
        }
        if (installed) runCatching { stamp.writeText(SUBFONT_VERSION) }
    }

    val fontsDir = java.io.File(mpvDir, "fonts").apply { mkdirs() }
    val thaiFonts = systemFontsDir.listFiles { f ->
        f.isFile && f.length() > 0L && f.name.contains("Thai", ignoreCase = true) &&
            (f.name.endsWith(".ttf", ignoreCase = true) || f.name.endsWith(".otf", ignoreCase = true))
    }.orEmpty()
    for (src in thaiFonts) {
        val dst = java.io.File(fontsDir, src.name)
        if (!dst.isFile || dst.length() != src.length()) {
            runCatching {
                val tmp = java.io.File(fontsDir, "${src.name}.tmp")
                src.copyTo(tmp, overwrite = true)
                tmp.renameTo(dst)
            }
        }
    }
}

/**
 * Converts legacy Windows-874 / TIS-620 Thai text subtitles to UTF-8 because Android's
 * libmpv is built with iconv disabled. Already-valid UTF-8 and non-Thai files pass through.
 */
internal fun normalizeSubtitleBytes(
    bytes: ByteArray,
    fileName: String,
    localeLanguage: String = java.util.Locale.getDefault().language,
): ByteArray {
    if (bytes.isEmpty()) return bytes
    val ext = fileName.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
    if (ext !in TEXT_SUBTITLE_EXTS) return bytes
    val isUtf8 = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
        true
    }.getOrDefault(false)
    if (isUtf8) return bytes

    val maybeThai = localeLanguage.equals("th", ignoreCase = true) || THAI_NAME_REGEX.containsMatchIn(fileName)
    if (!maybeThai) return bytes

    val charsetName = listOf("windows-874", "x-windows-874", "TIS-620")
        .firstOrNull { java.nio.charset.Charset.isSupported(it) } ?: return bytes
    return runCatching {
        val decoded = java.nio.charset.Charset.forName(charsetName).newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
        decoded.toByteArray(Charsets.UTF_8)
    }.getOrDefault(bytes)
}
