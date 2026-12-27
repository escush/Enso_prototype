package com.timmnery.enso.core

import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.*
import kotlinx.serialization.json.*

class TvTest {
    private val here = InetAddress.getByName("127.0.0.1")
    private fun get(url: String, range: String? = null, method: String = "GET") = (URI(url).toURL().openConnection() as HttpURLConnection).apply { requestMethod = method; range?.let { setRequestProperty("Range", it) } }

    @Test fun `크롬캐스트와 주고받아요`() {
        val w = Chromecast.unpack(Chromecast.pack(Chromecast.Word("a", "b", "c", "가".repeat(200)))); assertEquals(listOf("a", "b", "c", "가".repeat(200)), listOf(w.from, w.to, w.space, w.text))
        val server = ServerSocket(0, 1, here); val said = CopyOnWriteArrayList<JsonObject>()
        thread(isDaemon = true) {
            val s = server.accept(); val i = DataInputStream(s.getInputStream()); val o = s.getOutputStream(); var state = "PLAYING"; var at = 0.0; var open = false
            fun say(q: Chromecast.Word, t: String) { val b = Chromecast.pack(Chromecast.Word(q.to, q.from, q.space, t)); o.write(byteArrayOf(0, 0, (b.size shr 8).toByte(), b.size.toByte())); o.write(b); o.flush() }
            while (true) {
                val b = ByteArray(i.readInt()); i.readFully(b); val q = Chromecast.unpack(b); val m = Json.parseToJsonElement(q.text).jsonObject; val id = m["requestId"]?.jsonPrimitive?.int; val type = m["type"]!!.jsonPrimitive.content; if (type != "PING") said += m
                fun apps() = if (open) """[{"appId":"CC1AD845","transportId":"room-1","sessionId":"s-1"}]""" else "[]"
                when {
                    type == "PING" -> say(q, """{"type":"PONG"}"""); type == "CONNECT" -> {}
                    q.space.endsWith("receiver") -> { if (type == "LAUNCH") open = true; if (type == "STOP") open = false; say(q, """{"type":"RECEIVER_STATUS","requestId":$id,"status":{"applications":${apps()},"volume":{"level":0.5}}}""") }
                    else -> { when (type) { "LOAD" -> at = m["currentTime"]?.jsonPrimitive?.double ?: 0.0; "PAUSE" -> state = "PAUSED"; "PLAY" -> state = "PLAYING"; "SEEK" -> at = m["currentTime"]!!.jsonPrimitive.double }
                        say(q, """{"type":"MEDIA_STATUS","requestId":$id,"status":[{"mediaSessionId":7,"playerState":"$state","currentTime":$at,"media":{"duration":600}}]}""") }
                }
            }
        }
        Chromecast.Box(java.net.Socket(here, server.localPort)).use { b ->
            b.load(Reel("http://x/a.m3u8", "application/x-mpegURL", "제목", 90.0)); val s = b.look(); assertTrue(s.playing); assertTrue(s.at in 90.0..91.0); assertEquals(600.0, s.length); assertEquals(.5f, s.volume)
            b.pause(); assertFalse(b.look().playing); b.seek(20.0); assertEquals(20.0, b.look().at); b.volume(.2f); b.stop(); assertTrue(b.look().over)
            assertTrue(said.any { it["type"]!!.jsonPrimitive.content == "LOAD" && it["media"]!!.jsonObject["contentId"]!!.jsonPrimitive.content == "http://x/a.m3u8" }); assertEquals(7, said.first { it["type"]!!.jsonPrimitive.content == "PAUSE" }["mediaSessionId"]!!.jsonPrimitive.int)
        }
        server.close()
    }

    @Test fun `폰이 영상을 받아 건네줘요`() {
        val data = ByteArray(5_000) { it.toByte() }; val asked = CopyOnWriteArrayList<String>()
        Relay(here) { url, range, use -> asked += "$url $range"
            if (url.endsWith(".m3u8")) use(Relay.Got(200, mapOf("content-type" to "application/vnd.apple.mpegurl"), "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k.key\"\n#EXTINF:4,\nseg/1.ts?t=2\n".byteInputStream()))
            else { val r = range?.removePrefix("bytes=")?.split('-'); val from = r?.get(0)?.toInt() ?: 0; use(Relay.Got(if (r == null) 200 else 206, buildMap { put("content-type", "video/mp4"); put("content-length", "${data.size - from}"); if (r != null) put("content-range", "bytes $from-4999/5000") }, data.copyOfRange(from, data.size).inputStream())) }
        }.use { r ->
            val a = r.link("https://site.example/v/a.mp4?k=1"); assertTrue(a.endsWith(".mp4")); assertEquals(a, r.link("https://site.example/v/a.mp4?k=1"))
            assertContentEquals(data, get(a).inputStream.readBytes()); val part = get(a, "bytes=1000-"); assertEquals(206, part.responseCode); assertEquals("bytes 1000-4999/5000", part.getHeaderField("Content-Range")); assertEquals(4_000, part.inputStream.readBytes().size)
            val list = get(r.link("https://site.example/v/list.m3u8")).inputStream.readBytes().decodeToString(); val seg = list.lines().first { it.startsWith("http") }; assertTrue("site.example" !in list); assertEquals(5_000, get(seg).inputStream.readBytes().size); assertTrue(asked.any { it.startsWith("https://site.example/v/seg/1.ts?t=2") })
            assertEquals(404, get(a.substringBeforeLast('/') + "/nothing").responseCode); assertEquals(404, get("http://127.0.0.1:${URI(a).port}/etc/passwd").responseCode)
        }
    }
}
