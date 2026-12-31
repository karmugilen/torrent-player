package webtor.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One video from this phone on a TV. The player keeps its own screen and buttons and sends
 * them here; [onStatus] brings the TV's place and state back about once a second.
 * Every call is made on the UI thread; the TV is spoken to off it, one command at a time.
 */
class TvCast(
    private val context: Context, private val scope: CoroutineScope,
    private val onStatus: (DlnaStatus) -> Unit, private val onEnded: () -> Unit, private val onLost: (String?) -> Unit,
) {
    data class Video(val uri: Uri, val name: String, val length: Long, val mime: String, val duration: Double? = null)

    val tvs = mutableStateListOf<DlnaTv>()
    val searching = mutableStateOf(false)
    /** The TV in use, from the moment it is picked. */
    val tv = mutableStateOf<DlnaTv?>(null)
    /** Waiting for the TV to start, or to move to a new place. */
    val busy = mutableStateOf(false)

    private var search: Job? = null
    private var session: Job? = null
    private var server: CastServer? = null
    private val line = Mutex()
    @Volatile private var dlna = Dlna()
    private var quietUntil = 0L

    /** The Wi-Fi (or cable) network and this phone's address on it, also while a VPN is on. */
    private fun lan(): Pair<android.net.Network, Inet4Address>? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstNotNullOfOrNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            ) return@firstNotNullOfOrNull null
            cm.getLinkProperties(network)?.linkAddresses?.firstNotNullOfOrNull { it.address as? Inet4Address }?.let { network to it }
        }
    }

    fun search() {
        if (search?.isActive == true) return
        tvs.clear()
        searching.value = true
        search = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val (network, address) = lan() ?: return@withContext
                    val multicast = runCatching {
                        context.applicationContext.getSystemService(WifiManager::class.java)
                            ?.createMulticastLock("webtor:dlna")
                            ?.apply { setReferenceCounted(false); acquire() }
                    }.getOrNull()
                    try {
                        runCatching {
                            DatagramSocket(null).use { socket ->
                                network.bindSocket(socket)
                                socket.bind(InetSocketAddress(address, 0))
                                Dlna(network.socketFactory).discover(socket) { found ->
                                    scope.launch { if (tvs.none { it.control == found.control }) tvs += found }
                                }
                            }
                        }.onFailure { android.util.Log.w(TAG, "TV search failed", it) }
                    } finally {
                        runCatching { multicast?.let { if (it.isHeld) it.release() } }
                    }
                }
            } finally { searching.value = false }
        }
    }

    /** Play [video] on [target] from [start] seconds; also used for the next episode. */
    fun play(target: DlnaTv, video: Video, start: Double) {
        val before = session
        tv.value = target
        busy.value = true
        session = scope.launch {
            before?.cancel(); before?.join()
            try {
                withContext(Dispatchers.IO) {
                    val (network, address) = lan() ?: throw IOException(context.getString(R.string.cast_no_wifi))
                    dlna = Dlna(network.socketFactory)
                    server?.close()
                    val next = CastServer(address, target.address, source(video), video.mime, video.name.substringAfterLast('.', ""))
                    server = next
                    line.withLock {
                        // Some TVs refuse a new video while the last one still plays.
                        runCatching { dlna.stop(target) }
                        dlna.load(target, next.link, video.name, video.mime, video.length)
                        dlna.play(target)
                    }
                }
                watch(target, start, video.duration)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                android.util.Log.w(TAG, "cast failed", e)
                release()
                onLost(e.message)
            }
        }
    }

    private suspend fun watch(target: DlnaTv, start: Double, knownDuration: Double? = null) {
        var seekTo = start.takeIf { it > 5 }
        var started = false
        var misses = 0
        var last = 0.0
        lengthSeen = knownDuration?.takeIf { it > 0 }
        val opened = android.os.SystemClock.elapsedRealtime()
        while (scope.isActive) {
            delay(1_000)
            val status = try {
                withContext(Dispatchers.IO) { line.withLock { dlna.status(target) } }.also { misses = 0 }
            } catch (e: IOException) {
                // A busy TV or weak Wi-Fi drops a reply now and then.
                if (++misses < 8) continue
                throw IOException(context.getString(R.string.cast_lost, target.name))
            }
            status.duration?.let { lengthSeen = it }
            val effectiveStatus = if (status.duration == null && lengthSeen != null) {
                status.copy(duration = lengthSeen)
            } else status
            when (effectiveStatus.state) {
                "PLAYING", "PAUSED_PLAYBACK" -> {
                    started = true
                    val to = seekTo
                    if (to != null) {
                        // Only a video that plays can be moved; some TVs need its length first.
                        if (effectiveStatus.duration == null && android.os.SystemClock.elapsedRealtime() - opened < 15_000) continue
                        seekTo = null
                        seek(to)
                        continue
                    }
                    if (android.os.SystemClock.elapsedRealtime() < quietUntil) continue
                    busy.value = false
                    effectiveStatus.position?.let { last = it }
                    onStatus(effectiveStatus)
                }
                "STOPPED", "NO_MEDIA_PRESENT" -> {
                    if (!started) {
                        if (android.os.SystemClock.elapsedRealtime() - opened < 30_000) continue
                        throw IOException(context.getString(R.string.cast_cannot_play, target.name))
                    }
                    if (android.os.SystemClock.elapsedRealtime() < quietUntil) continue
                    // Stopped on the TV itself, unless the video was at its end.
                    val length = lengthSeen
                    if (length != null && last >= length - 20) { release(keepTv = true); onEnded() } else { release(); onLost(null) }
                    return
                }
                else -> busy.value = true // TRANSITIONING: loading
            }
        }
    }
    private var lengthSeen: Double? = null

    fun pause() = send { dlna.pause(it) }
    fun resume() = send { dlna.play(it) }
    fun seek(seconds: Double) {
        busy.value = true
        // The place it reports right after is still the old one.
        quietUntil = android.os.SystemClock.elapsedRealtime() + 2_000
        send { dlna.seek(it, seconds) }
    }

    private fun send(command: (DlnaTv) -> Unit) {
        val target = tv.value ?: return
        scope.launch(Dispatchers.IO) {
            line.withLock { runCatching { command(target) }.onFailure { android.util.Log.w(TAG, "TV command failed", it) } }
        }
    }

    /** Stop the TV and hand nothing more out. Outlives the player's own scope. */
    fun stop() {
        val target = tv.value ?: return
        val from = dlna
        release()
        Thread { runCatching { from.stop(target) } }.start()
    }

    private fun release(keepTv: Boolean = false) {
        if (session?.isActive == true) session?.cancel()
        val old = server
        server = null
        Thread { old?.close() }.start()
        lengthSeen = null
        busy.value = false
        if (!keepTv) tv.value = null
    }

    private fun source(video: Video) = object : CastSource {
        override val length = video.length
        override fun open(offset: Long): InputStream {
            if (video.uri.scheme == "http") { // The engine's stream, inside this phone.
                val c = URL(video.uri.toString()).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 120_000
                c.setRequestProperty("Range", "bytes=$offset-")
                val code = c.responseCode
                val ok = code == 206 || (offset == 0L && code == 200)
                if (!ok) { c.disconnect(); throw IOException("stream answered $code") }
                return object : FilterInputStream(c.inputStream) {
                    override fun close() {
                        try { super.close() } finally { c.disconnect() }
                    }
                }
            }
            val file = context.contentResolver.openFileDescriptor(video.uri, "r") ?: throw IOException("file is gone")
            return android.os.ParcelFileDescriptor.AutoCloseInputStream(file).also { (it as FileInputStream).channel.position(offset) }
        }
    }

    private companion object { const val TAG = "webtor-cast" }
}
