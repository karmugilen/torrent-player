package webtor.app

import java.io.Closeable
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** The video being cast: its size, and its bytes from any point. */
interface CastSource {
    val length: Long
    fun open(offset: Long): InputStream
}

/**
 * Hands one video to one TV while it is cast. The engine's own stream server stays inside
 * the phone; this one listens on the Wi-Fi address only, answers only [tv], and only on a
 * link nobody can guess. Closing it cuts every transfer.
 */
class CastServer(
    local: InetAddress, private val tv: InetAddress, private val source: CastSource,
    private val mime: String, extension: String,
) : Closeable {
    private val listener = ServerSocket().apply { bind(InetSocketAddress(local, 0)) }
    private val path = "/" + ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) } +
        "/video" + extension.filter { it.isLetterOrDigit() }.take(5).let { if (it.isEmpty()) "" else ".$it" }
    private val open = Collections.synchronizedSet(HashSet<Closeable>())
    private val activeSockets = ArrayDeque<Socket>()
    private val threads = Executors.newCachedThreadPool { r -> Thread(r, "cast").apply { isDaemon = true } }
    private val slots = Semaphore(MAX_CONNECTIONS)
    val link = "http://${local.hostAddress}:${listener.localPort}$path"

    init { threads.execute(::accept) }

    private fun accept() {
        while (!listener.isClosed) {
            val socket = runCatching { listener.accept() }.getOrNull() ?: continue
            if (socket.inetAddress != tv) { runCatching { socket.close() }; continue }
            var acquired = runCatching { slots.tryAcquire(200, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!acquired) {
                val oldest = synchronized(activeSockets) { activeSockets.removeFirstOrNull() }
                if (oldest != null) {
                    open -= oldest
                    runCatching { oldest.close() }
                }
                acquired = runCatching { slots.tryAcquire(250, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            }
            if (!acquired) { runCatching { socket.close() }; continue }
            synchronized(activeSockets) { activeSockets.addLast(socket) }
            open += socket
            runCatching { threads.execute { try { serve(socket) } finally { slots.release() } } }
                .onFailure {
                    synchronized(activeSockets) { activeSockets.remove(socket) }
                    open -= socket
                    slots.release()
                    runCatching { socket.close() }
                }
        }
    }

    private fun serve(socket: Socket) {
        var body: InputStream? = null
        try {
            socket.soTimeout = 20_000
            val input = socket.getInputStream().buffered()
            val out = socket.getOutputStream()
            val request = Dlna.line(input).split(' ')
            var range: String? = null
            for (i in 0..MAX_HEADERS) {
                val header = Dlna.line(input)
                if (header.isEmpty()) break
                if (i == MAX_HEADERS) return
                if (header.startsWith("range:", true)) range = header.substringAfter(':').trim()
            }
            fun head(status: String, vararg more: String) = out.write((listOf("HTTP/1.1 $status", "Connection: close") + more)
                .joinToString("\r\n", postfix = "\r\n\r\n").toByteArray())
            val method = request[0]
            if (request.getOrNull(1) != path) return head("404 Not Found", "Content-Length: 0")
            if (method != "GET" && method != "HEAD") return head("405 Method Not Allowed", "Content-Length: 0")
            val total = source.length
            val span = if (range == null) 0L until total else byteRange(range, total)
                ?: return head("416 Range Not Satisfiable", "Content-Range: bytes */$total", "Content-Length: 0")
            val size = span.last - span.first + 1
            if (method == "GET") body = source.open(span.first).also { open += it }
            head(if (range == null) "200 OK" else "206 Partial Content", *listOfNotNull(
                "Content-Type: $mime", "Content-Length: $size", "Accept-Ranges: bytes",
                if (range == null) null else "Content-Range: bytes ${span.first}-${span.last}/$total",
                "transferMode.dlna.org: Streaming", "contentFeatures.dlna.org: ${Dlna.FEATURES}",
            ).toTypedArray())
            val from = body ?: return
            val buffer = ByteArray(64 * 1024)
            var left = size
            while (left > 0) {
                val n = from.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (n < 0) return
                out.write(buffer, 0, n)
                left -= n
            }
            out.flush()
        } catch (_: Exception) {
            // The TV hung up (it does on every seek), or the cast ended.
        } finally {
            body?.let { open -= it; runCatching { it.close() } }
            synchronized(activeSockets) { activeSockets.remove(socket) }
            open -= socket
            runCatching { socket.close() }
        }
    }

    override fun close() {
        runCatching { listener.close() }
        synchronized(activeSockets) { activeSockets.clear() }
        synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
        threads.shutdownNow()
    }

    companion object {
        private const val MAX_CONNECTIONS = 6
        private const val MAX_HEADERS = 64

        /** "bytes=5-9", "bytes=5-" or "bytes=-5" inside a file of [total]; null when it does not fit. */
        fun byteRange(header: String, total: Long): LongRange? {
            val spec = header.removePrefix("bytes=").takeIf { it.length < header.length && ',' !in it } ?: return null
            val (from, to) = spec.split('-').takeIf { it.size == 2 }?.map { it.trim() } ?: return null
            if (from.isEmpty()) {
                val tail = to.toLongOrNull()?.takeIf { it > 0 } ?: return null
                return if (total > 0) (total - tail).coerceAtLeast(0) until total else null
            }
            val start = from.toLongOrNull()?.takeIf { it in 0 until total } ?: return null
            val end = if (to.isEmpty()) total - 1 else to.toLongOrNull()?.coerceAtMost(total - 1) ?: return null
            return if (end >= start) start..end else null
        }
    }
}
