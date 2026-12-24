package webtor.app

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CastTest {
    private val home = InetAddress.getByName("127.0.0.1")
    private val bytes = ByteArray(300_000) { (it * 31).toByte() }
    private val video = object : CastSource {
        override val length = bytes.size.toLong()
        override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size)
    }
    private val description = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
        <friendlyName>Living &amp; room</friendlyName><serviceList>
        <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/rc</controlURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>av/control</controlURL></service>
        </serviceList></device></root>"""

    /** A TV that answers each request with [answer] and remembers what it was asked. */
    private inner class FakeTv(val answer: (String) -> String) : AutoCloseable {
        val asked = java.util.concurrent.LinkedBlockingQueue<String>()
        private val server = ServerSocket(0, 5, home)
        val url = URL("http://127.0.0.1:${server.localPort}/dmr/desc.xml")
        init {
            Thread {
                while (!server.isClosed) try {
                    server.accept().use { s ->
                        val input = s.getInputStream()
                        val first = Dlna.line(input)
                        var length = 0
                        val headers = StringBuilder(first)
                        while (true) {
                            val h = Dlna.line(input)
                            if (h.isEmpty()) break
                            headers.append('\n').append(h)
                            if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toInt()
                        }
                        val body = ByteArray(length); var at = 0
                        while (at < length) at += input.read(body, at, length - at)
                        val request = "$headers\n\n${String(body)}"
                        asked += request
                        s.getOutputStream().write(answer(request).toByteArray())
                    }
                } catch (_: java.io.IOException) {
                }
            }.apply { isDaemon = true }.start()
        }
        override fun close() = server.close()
    }
    private fun ok(body: String) = "HTTP/1.1 200 OK\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body"

    private fun get(link: String, range: String? = null, method: String = "GET"): Triple<Int, ByteArray, HttpURLConnection> {
        val c = URL(link).openConnection() as HttpURLConnection
        c.requestMethod = method
        range?.let { c.setRequestProperty("Range", it) }
        val code = c.responseCode
        return Triple(code, runCatching { c.inputStream.readBytes() }.getOrDefault(ByteArray(0)), c)
    }

    @Test fun tvReadsAnyPartOfTheVideo() = CastServer(home, home, video, "video/mp4", "mp4").use { server ->
        assertTrue(server.link.endsWith("/video.mp4"))
        val (code, all, c) = get(server.link)
        assertEquals(200, code); assertArrayEquals(bytes, all)
        assertEquals(Dlna.FEATURES, c.getHeaderField("contentFeatures.dlna.org"))
        val (part, middle, r) = get(server.link, "bytes=100000-199999")
        assertEquals(206, part); assertArrayEquals(bytes.copyOfRange(100_000, 200_000), middle)
        assertEquals("bytes 100000-199999/300000", r.getHeaderField("Content-Range"))
        assertArrayEquals(bytes.copyOfRange(299_990, 300_000), get(server.link, "bytes=-10").second)
        assertEquals(416, get(server.link, "bytes=300000-").first)
        val (headCode, nothing, h) = get(server.link, method = "HEAD")
        assertEquals(200, headCode); assertEquals(0, nothing.size); assertEquals("300000", h.getHeaderField("Content-Length"))
    }

    @Test fun nothingElseIsServed() {
        CastServer(home, home, video, "video/mp4", "mp4").use { server ->
            assertEquals(404, get(server.link.substringBeforeLast('/') + "/other").first)
            assertEquals(404, get(server.link.replace(Regex("/[0-9a-f]{32}/"), "/" + "0".repeat(32) + "/")).first)
        }
        // Another device on the Wi-Fi, even with the right link.
        CastServer(home, InetAddress.getByName("192.0.2.9"), video, "video/mp4", "mp4").use { server ->
            assertThrows(java.io.IOException::class.java) { get(server.link) }
        }
    }

    @Test fun closingStopsTheVideo() {
        val server = CastServer(home, home, video, "video/mp4", "mp4")
        server.close()
        assertThrows(java.io.IOException::class.java) { get(server.link) }
    }

    @Test fun rangesOutsideTheFileAreRefused() {
        assertEquals(5L..9L, CastServer.byteRange("bytes=5-9", 100))
        assertEquals(5L..99L, CastServer.byteRange("bytes=5-", 100))
        assertEquals(5L..99L, CastServer.byteRange("bytes=5-900", 100))
        assertEquals(0L..99L, CastServer.byteRange("bytes=-900", 100))
        for (bad in listOf("bytes=100-", "bytes=9-5", "bytes=-", "bytes=-0", "bytes=1-2,4-5", "items=1-2", "bytes=x-"))
            assertNull(bad, CastServer.byteRange(bad, 100))
    }

    @Test fun findsATvAndDrivesIt() {
        FakeTv { request ->
            when {
                request.startsWith("GET") -> ok(description)
                "GetTransportInfo" in request -> ok("<e><CurrentTransportState>PLAYING</CurrentTransportState></e>")
                "GetPositionInfo" in request -> ok("<e><TrackDuration>1:30:00.500</TrackDuration><RelTime>0:01:05</RelTime></e>")
                else -> ok("<e/>")
            }
        }.use { fake ->
            val tv = Dlna().describe(fake.url, home)!!
            assertEquals("Living & room", tv.name)
            assertEquals("/dmr/av/control", tv.control.path)
            fake.asked.clear()
            Dlna().load(tv, "http://10.0.0.2:9/a/video.mkv", "Tom & <Jerry>", "video/x-matroska", 5)
            val load = fake.asked.take()
            assertTrue(load, "SOAPACTION: \"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"" in load)
            assertTrue(load, "<CurrentURI>http://10.0.0.2:9/a/video.mkv</CurrentURI>" in load)
            assertTrue(load, "Tom &amp;amp; &amp;lt;Jerry&amp;gt;" in load) // escaped twice: XML inside XML
            Dlna().seek(tv, 3725.9)
            assertTrue("<Target>01:02:05</Target>" in fake.asked.take())
            assertEquals(DlnaStatus("PLAYING", 65.0, 5400.5), Dlna().status(tv))
        }
    }

    @Test fun aRefusalCarriesTheTvsWords() {
        val fault = "<f><errorCode>716</errorCode><errorDescription>Format not supported</errorDescription></f>"
        FakeTv { "HTTP/1.1 500 Error\r\nContent-Length: ${fault.length}\r\n\r\n$fault" }.use { fake ->
            val tv = DlnaTv("TV", home, fake.url)
            assertEquals("Format not supported", assertThrows(DlnaException::class.java) { Dlna().play(tv) }.message)
        }
    }

    @Test fun aReplyCannotPointAtAnotherDevice() {
        val elsewhere = description.replace("av/control", "http://192.0.2.7/control")
        assertNull(Dlna.parseDevice(elsewhere, URL("http://127.0.0.1/d.xml"), home))
        assertNull(Dlna().describe(URL("http://192.0.2.7/d.xml"), home))
        assertThrows(DlnaException::class.java) {
            Dlna.parseDevice("<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>", URL("http://127.0.0.1/"), home)
        }
        assertNull(Dlna.location("HTTP/1.1 200 OK\r\nLOCATION: file:///etc/passwd\r\n"))
        assertEquals("http://10.0.0.5:80/d.xml", Dlna.location("HTTP/1.1 200 OK\r\nLocation: http://10.0.0.5:80/d.xml\r\n"))
    }

    @Test fun repliesInEveryShape() {
        fun reply(s: String) = Dlna.readReply(s.byteInputStream())
        assertEquals(200 to "hello world", reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n6\r\n world\r\n0\r\n\r\n"))
        assertEquals(200 to "to the end", reply("HTTP/1.0 200 OK\r\n\r\nto the end"))
        assertThrows(DlnaException::class.java) { reply("HTTP/1.1 200 OK\r\nContent-Length: 99999999\r\n\r\n") }
    }

    @Test fun timesAsTvsWriteThem() {
        assertEquals("00:00:00", Dlna.time(-3.0)); assertEquals("10:00:01", Dlna.time(36_001.0))
        assertEquals(3723.5, Dlna.seconds("1:02:03.500")!!, 0.001)
        assertNull(Dlna.seconds("NOT_IMPLEMENTED")); assertNull(Dlna.seconds(null)); assertNull(Dlna.seconds(""))
    }
}
