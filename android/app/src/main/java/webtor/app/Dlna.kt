package webtor.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import javax.net.SocketFactory
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** A TV (UPnP media renderer) on this Wi-Fi; [control] is its AVTransport address. */
data class DlnaTv(val name: String, val address: InetAddress, val control: URL)

/** What a TV reports while it plays; times in seconds, null when it does not say. */
data class DlnaStatus(val state: String, val position: Double?, val duration: Double?)

/** A TV's refusal, with its own words when it gave any. */
class DlnaException(message: String) : IOException(message)

/**
 * The part of UPnP AV that plays one video on a TV: find it (SSDP), give it a link, and
 * play, pause, seek and stop. Plain sockets, since the app's network rules allow no plain
 * http and TVs speak nothing else; they also let a cast use Wi-Fi while a VPN is on.
 */
class Dlna(private val sockets: SocketFactory = SocketFactory.getDefault()) {

    /** Ask the network for TVs for [millis]; [found] gets each once, on this thread. */
    fun discover(socket: DatagramSocket, millis: Int = 4_000, found: (DlnaTv) -> Unit) {
        val group = InetSocketAddress(InetAddress.getByName("239.255.255.250"), 1900)
        fun ask() = searchMessage().toByteArray().let { runCatching { socket.send(DatagramPacket(it, it.size, group)) } }
        val seen = HashSet<String>()
        val end = System.nanoTime() + millis * 1_000_000L
        var again = System.nanoTime() + 1_000_000_000L
        ask()
        val buffer = ByteArray(4096)
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0) return
            // UDP gets lost on busy Wi-Fi: ask a second time.
            if (System.nanoTime() > again) { ask(); again = Long.MAX_VALUE }
            socket.soTimeout = left.coerceIn(1, 500).toInt()
            val packet = DatagramPacket(buffer, buffer.size)
            try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
            val location = location(String(packet.data, 0, packet.length)) ?: continue
            if (!seen.add(location)) continue
            runCatching { describe(URL(location), packet.address) }.getOrNull()?.let(found)
        }
    }

    /** The TV described at [url]. A reply may only name the device that sent it. */
    fun describe(url: URL, from: InetAddress): DlnaTv? {
        if (url.protocol != "http" || InetAddress.getByName(url.host) != from) return null
        val reply = http("GET", url, emptyMap(), null)
        return if (reply.first == 200) parseDevice(reply.second, url, from) else null
    }

    fun load(tv: DlnaTv, link: String, title: String, mime: String, length: Long) {
        call(tv, "SetAVTransportURI", "CurrentURI" to link, "CurrentURIMetaData" to didl(link, title, mime, length))
    }
    fun play(tv: DlnaTv) { call(tv, "Play", "Speed" to "1") }
    fun pause(tv: DlnaTv) { call(tv, "Pause") }
    fun stop(tv: DlnaTv) { call(tv, "Stop") }
    fun seek(tv: DlnaTv, seconds: Double) { call(tv, "Seek", "Unit" to "REL_TIME", "Target" to time(seconds)) }

    fun status(tv: DlnaTv): DlnaStatus {
        val state = call(tv, "GetTransportInfo")
        val at = call(tv, "GetPositionInfo")
        return DlnaStatus(state.text("CurrentTransportState").orEmpty(), seconds(at.text("RelTime")),
            seconds(at.text("TrackDuration"))?.takeIf { it > 0 })
    }

    private fun call(tv: DlnaTv, action: String, vararg values: Pair<String, String>): Element {
        val (code, body) = http("POST", tv.control, mapOf(
            "Content-Type" to "text/xml; charset=\"utf-8\"",
            "SOAPACTION" to "\"$AV_TRANSPORT#$action\"",
        ), soap(action, *values).toByteArray())
        if (code == 200) return parse(body)
        val said = runCatching { parse(body).text("errorDescription") }.getOrNull()
        throw DlnaException(said?.takeIf { it.isNotBlank() } ?: "The TV answered $action with error $code")
    }

    private fun http(method: String, url: URL, headers: Map<String, String>, body: ByteArray?): Pair<Int, String> {
        val port = if (url.port > 0) url.port else 80
        sockets.createSocket().use { socket ->
            socket.connect(InetSocketAddress(url.host, port), 4_000)
            socket.soTimeout = 8_000
            val head = buildString {
                append("$method ${url.file.ifEmpty { "/" }} HTTP/1.1\r\nHost: ${url.host}:$port\r\nConnection: close\r\n")
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                if (body != null) append("Content-Length: ${body.size}\r\n")
                append("\r\n")
            }
            socket.getOutputStream().apply { write(head.toByteArray() + (body ?: ByteArray(0))); flush() }
            return readReply(socket.getInputStream())
        }
    }

    companion object {
        const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
        /** Seekable by byte range, served as a stream; TVs refuse to seek without it. */
        const val FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
        private const val MAX_REPLY = 512 * 1024

        fun searchMessage() = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\nST: $AV_TRANSPORT\r\n\r\n"

        fun location(reply: String): String? = reply.lineSequence()
            .firstOrNull { it.startsWith("location:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.takeIf { it.startsWith("http://", ignoreCase = true) }

        fun parseDevice(xml: String, base: URL, from: InetAddress): DlnaTv? {
            val root = parse(xml)
            val services = root.getElementsByTagName("service")
            val service = (0 until services.length).map { services.item(it) as Element }
                .firstOrNull { it.text("serviceType")?.startsWith("urn:schemas-upnp-org:service:AVTransport:") == true } ?: return null
            val at = root.text("URLBase")?.takeIf { it.isNotBlank() } ?: base.toString()
            val control = URL(URI(at).resolve(service.text("controlURL") ?: return null).toString())
            // Never send commands anywhere but to the device that answered.
            if (control.protocol != "http" || InetAddress.getByName(control.host) != from) return null
            return DlnaTv(root.text("friendlyName")?.ifBlank { null } ?: from.hostAddress.orEmpty(), from, control)
        }

        fun soap(action: String, vararg values: Pair<String, String>) =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"$AV_TRANSPORT\">" +
                "<InstanceID>0</InstanceID>" + values.joinToString("") { (k, v) -> "<$k>${escape(v)}</$k>" } +
                "</u:$action></s:Body></s:Envelope>"

        fun didl(link: String, title: String, mime: String, length: Long) =
            "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
                "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"><item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
                "<dc:title>${escape(title)}</dc:title><upnp:class>object.item.videoItem</upnp:class>" +
                "<res protocolInfo=\"http-get:*:$mime:$FEATURES\" size=\"$length\">${escape(link)}</res></item></DIDL-Lite>"

        fun escape(text: String): String = buildString {
            for (c in text) when {
                c == '&' -> append("&amp;"); c == '<' -> append("&lt;"); c == '>' -> append("&gt;"); c == '"' -> append("&quot;")
                c < ' ' && c != '\t' -> {} // not allowed in XML at all
                else -> append(c)
            }
        }

        fun time(seconds: Double): String {
            val s = seconds.coerceAtLeast(0.0).toLong()
            return "%02d:%02d:%02d".format(java.util.Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
        }

        /** "1:02:03.500" in seconds; null for "NOT_IMPLEMENTED" and the like. */
        fun seconds(time: String?): Double? {
            val parts = time?.trim()?.split(':')?.takeIf { it.size == 3 } ?: return null
            val n = parts.map { it.toDoubleOrNull() ?: return null }
            return (n[0] * 3600 + n[1] * 60 + n[2]).takeIf { it >= 0 && it.isFinite() }
        }

        private fun parse(xml: String): Element {
            // No document type: that is where XML can point at other files.
            if (xml.contains("<!DOCTYPE", ignoreCase = true)) throw DlnaException("Unexpected reply from the TV")
            return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(xml.trim().byteInputStream()).documentElement
        }

        private fun Element.text(tag: String): String? = getElementsByTagName(tag).item(0)?.textContent?.trim()

        internal fun readReply(input: InputStream): Pair<Int, String> {
            val code = line(input).split(' ').getOrNull(1)?.toIntOrNull() ?: throw DlnaException("Unexpected reply from the TV")
            var length = -1L
            var chunked = false
            while (true) {
                val header = line(input)
                if (header.isEmpty()) break
                val value = header.substringAfter(':').trim()
                if (header.startsWith("content-length:", true)) length = value.toLongOrNull() ?: -1
                if (header.startsWith("transfer-encoding:", true)) chunked = value.contains("chunked", true)
            }
            val out = ByteArrayOutputStream()
            fun copy(count: Long) {
                if (count > MAX_REPLY - out.size()) throw DlnaException("Reply from the TV is too long")
                val part = ByteArray(8192)
                var left = count
                while (left > 0) {
                    val n = input.read(part, 0, minOf(left, part.size.toLong()).toInt())
                    if (n < 0) return
                    out.write(part, 0, n); left -= n
                }
            }
            if (chunked) while (true) {
                val size = line(input).substringBefore(';').trim().toLongOrNull(16) ?: break
                if (size <= 0) break
                copy(size); line(input)
            } else if (length >= 0) copy(length) else {
                while (true) { val b = input.read(); if (b < 0) break; if (out.size() >= MAX_REPLY) throw DlnaException("Reply from the TV is too long"); out.write(b) }
            }
            return code to out.toString("UTF-8")
        }

        /** One header line, without its line end; shared with [CastServer]. */
        internal fun line(input: InputStream): String {
            val out = StringBuilder()
            while (true) {
                val b = input.read()
                if (b < 0 || b == '\n'.code) return out.toString().trimEnd('\r')
                if (out.length > 8192) throw DlnaException("Header too long")
                out.append(b.toChar())
            }
        }
    }
}
