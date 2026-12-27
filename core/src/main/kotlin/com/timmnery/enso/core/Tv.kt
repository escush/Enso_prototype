package com.timmnery.enso.core

import java.io.Closeable
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.serialization.json.*

/** 같은 와이파이에 있는 크롬캐스트나 구글 TV. */
data class Tv(val id: String, val name: String, val host: String, val port: Int)
/** TV에서 재생하는 모습. 시간은 초예요. [volume]은 0~1이고, 모르면 음수예요. */
data class Shown(val playing: Boolean = false, val at: Double = 0.0, val length: Double = 0.0, val volume: Float = -1f, val over: Boolean = false)
/** TV에 틀 것. [live]면 이어서 흘러가는 영상이라 앞뒤로 갈 수 없어요. [parts]는 스트리밍 조각의 형식이에요. */
data class Reel(val url: String, val type: String, val title: String, val from: Double = 0.0, val live: Boolean = false, val parts: String = "")

/** 크롬캐스트와 구글 TV가 쓰는 말. 구글의 부품 없이 바로 이야기해요. */
object Chromecast {
    const val TYPE = "_googlecast._tcp"
    private const val APP = "CC1AD845"
    private const val NS = "urn:x-cast:com.google.cast."

    class Word(val from: String, val to: String, val space: String, val text: String)
    /** 크롬캐스트가 주고받는 글 하나를 바이트로 바꿔요. */
    fun pack(w: Word): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        fun num(n: Int) { var v = n; while (v > 127) { o.write(v and 127 or 128); v = v ushr 7 }; o.write(v) }
        fun text(tag: Int, s: String) { val b = s.toByteArray(); num(tag shl 3 or 2); num(b.size); o.write(b) }
        num(1 shl 3); num(0); text(2, w.from); text(3, w.to); text(4, w.space); num(5 shl 3); num(0); text(6, w.text)
        return o.toByteArray()
    }
    fun unpack(b: ByteArray): Word {
        var i = 0; val t = arrayOfNulls<String>(8)
        fun num(): Int { var v = 0; var s = 0; while (true) { val c = b[i++].toInt(); v = v or ((c and 127) shl s); if (c >= 0) return v; s += 7; check(s < 35) } }
        while (i < b.size) { val tag = num(); when (tag and 7) { 0 -> num(); 2 -> { val n = num(); check(n >= 0 && i + n <= b.size); if (tag ushr 3 < 8) t[tag ushr 3] = String(b, i, n); i += n }; else -> error("bad word") } }
        return Word(t[2].orEmpty(), t[3].orEmpty(), t[4].orEmpty(), t[6].orEmpty())
    }

    /** 크롬캐스트 한 대에 시키는 일. 모두 네트워크를 쓰니 화면 스레드에서 부르지 않아요. */
    class Box(private val socket: Socket) : Closeable {
        private val out: OutputStream = socket.getOutputStream(); private val input = DataInputStream(socket.getInputStream().buffered())
        private val next = AtomicInteger(1); private val waits = java.util.concurrent.ConcurrentHashMap<Int, java.util.concurrent.CompletableFuture<JsonObject>>()
        private var room = ""; private var media = 0; private var loud = -1f; @Volatile private var last = Shown(); @Volatile private var since = 0L; @Volatile private var gone = false; private var begun = false
        init {
            tell("receiver-0", "tp.connection", buildJsonObject { put("type", "CONNECT") })
            thread(isDaemon = true, name = "tv-in") { runCatching { while (true) { val n = input.readInt(); check(n in 1..1_000_000); val b = ByteArray(n); input.readFully(b); hear(unpack(b)) } }; gone = true; waits.values.forEach { it.completeExceptionally(java.io.IOException("closed")) } }
            thread(isDaemon = true, name = "tv-beat") { runCatching { while (!gone) { tell("receiver-0", "tp.heartbeat", buildJsonObject { put("type", "PING") }); Thread.sleep(5_000) } } }
        }
        private fun tell(to: String, space: String, o: JsonObject) { val b = pack(Word("sender-enso", to, NS + space, o.toString())); synchronized(out) { out.write(byteArrayOf((b.size shr 24).toByte(), (b.size shr 16).toByte(), (b.size shr 8).toByte(), b.size.toByte())); out.write(b); out.flush() } }
        private fun ask(to: String, space: String, kind: String, more: JsonObjectBuilder.() -> Unit = {}): JsonObject {
            val id = next.getAndIncrement(); val f = java.util.concurrent.CompletableFuture<JsonObject>(); waits[id] = f
            return try { tell(to, space, buildJsonObject { put("type", kind); put("requestId", id); more() }); f.get(12, java.util.concurrent.TimeUnit.SECONDS) } finally { waits.remove(id) }
        }
        private fun hear(w: Word) {
            val o = runCatching { Json.parseToJsonElement(w.text).jsonObject }.getOrNull() ?: return
            when (o["type"]?.jsonPrimitive?.contentOrNull) {
                "PING" -> tell(w.from, "tp.heartbeat", buildJsonObject { put("type", "PONG") })
                "RECEIVER_STATUS" -> { val s = o["status"] as? JsonObject; (s?.get("volume") as? JsonObject)?.get("level")?.jsonPrimitive?.floatOrNull?.let { loud = it }
                    // 다른 사람이 TV에서 다른 앱을 열면 여기서 끝나요.
                    val apps = (s?.get("applications") as? JsonArray).orEmpty(); if (begun && apps.none { it.jsonObject["transportId"]?.jsonPrimitive?.contentOrNull == room }) last = last.copy(playing = false, over = true) }
                "MEDIA_STATUS" -> (o["status"] as? JsonArray)?.firstOrNull()?.jsonObject?.let { s ->
                    media = s["mediaSessionId"]?.jsonPrimitive?.intOrNull ?: media; val state = s["playerState"]?.jsonPrimitive?.contentOrNull
                    val length = ((s["media"] as? JsonObject)?.get("duration") as? JsonPrimitive)?.doubleOrNull ?: last.length
                    val over = state == "IDLE" && s["idleReason"]?.jsonPrimitive?.contentOrNull != null
                    last = Shown(state == "PLAYING" || state == "BUFFERING", s["currentTime"]?.jsonPrimitive?.doubleOrNull ?: last.at, length, loud, over); since = System.nanoTime()
                }
                "CLOSE" -> if (w.from == room) last = last.copy(playing = false, over = true)
            }
            o["requestId"]?.jsonPrimitive?.intOrNull?.let { waits[it]?.complete(o) }
        }
        private fun ok(o: JsonObject) = o.also { val t = it["type"]?.jsonPrimitive?.contentOrNull.orEmpty(); check(!t.endsWith("FAILED") && !t.endsWith("ERROR") && !t.startsWith("INVALID") && t != "LOAD_CANCELLED") { t } }
        fun load(reel: Reel) {
            begun = false
            val s = ok(ask("receiver-0", "receiver", "LAUNCH") { put("appId", APP) })["status"]?.jsonObject
            room = (s?.get("applications") as? JsonArray).orEmpty().map { it.jsonObject }.firstOrNull { it["appId"]?.jsonPrimitive?.contentOrNull == APP }?.get("transportId")?.jsonPrimitive?.contentOrNull ?: error("no app")
            tell(room, "tp.connection", buildJsonObject { put("type", "CONNECT") }); begun = true; last = Shown(volume = loud)
            ok(ask(room, "media", "LOAD") {
                put("autoplay", true); if (reel.from > 5 && !reel.live) put("currentTime", reel.from)
                putJsonObject("media") { put("contentId", reel.url); put("contentType", reel.type); put("streamType", if (reel.live) "LIVE" else "BUFFERED"); if (reel.parts == "mp4") { put("hlsSegmentFormat", "fmp4"); put("hlsVideoSegmentFormat", "fmp4") }; putJsonObject("metadata") { put("metadataType", 0); put("title", reel.title) } }
            })
        }
        private fun act(kind: String, more: JsonObjectBuilder.() -> Unit = {}) { ok(ask(room, "media", kind) { put("mediaSessionId", media); more() }) }
        fun play() = act("PLAY"); fun pause() = act("PAUSE"); fun seek(to: Double) = act("SEEK") { put("currentTime", to) }
        fun volume(v: Float) { ask("receiver-0", "receiver", "SET_VOLUME") { putJsonObject("volume") { put("level", v.coerceIn(0f, 1f)) } } }
        fun stop() { if (begun) ask("receiver-0", "receiver", "GET_STATUS")["status"]?.jsonObject?.get("applications")?.jsonArray?.firstOrNull { it.jsonObject["transportId"]?.jsonPrimitive?.contentOrNull == room }?.jsonObject?.get("sessionId")?.jsonPrimitive?.contentOrNull?.let { id -> ask("receiver-0", "receiver", "STOP") { put("sessionId", id) } } }
        fun look(): Shown {
            if (gone) return last.copy(playing = false, over = true)
            if (begun && !last.over) runCatching { ask(room, "media", "GET_STATUS") }
            val s = last; return if (s.playing) s.copy(at = s.at + (System.nanoTime() - since) / 1e9, volume = loud) else s.copy(volume = loud)
        }
        override fun close() { gone = true; runCatching { socket.close() } }
    }
}

/** 폰이 받아서 TV에 건네주는 작은 창구. TV는 로그인 쿠키나 ‘어디서 왔는지’를 보낼 수 없어서, 폰이 대신 받아 줘요. 알려 준 주소 말고는 아무것도 내주지 않아요. */
class Relay(private val home: InetAddress, private val fetch: (url: String, range: String?, use: (Got) -> Unit) -> Unit) : Closeable {
    class Got(val status: Int, val headers: Map<String, String>, val body: java.io.InputStream)
    private val server = java.net.ServerSocket(0, 20, home); private val key = java.util.UUID.randomUUID().toString().replace("-", "")
    private val links = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val pool = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r, "tv-relay").apply { isDaemon = true } }
    @Volatile private var shut = false
    init { pool.execute { while (!shut) { val s = runCatching { server.accept() }.getOrNull() ?: break; runCatching { pool.execute { runCatching { s.use(::serve) } } } } } }

    private fun name(url: String) = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    /** 이 주소를 TV가 받을 수 있는 주소로 바꿔요. */
    fun link(url: String): String { val end = url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all { c -> c.isLetterOrDigit() } }; val n = name(url) + if (end != null) ".$end" else ""; links[n] = url; return at(n) }
    private fun at(n: String) = "http://${home.hostAddress}:${server.localPort}/$key/$n"

    private fun serve(s: Socket) {
        s.soTimeout = 15_000; val input = s.getInputStream().buffered(); val lines = mutableListOf<String>()
        while (true) { val l = line(input) ?: return; if (l.isEmpty()) break; lines += l; if (lines.size > 100) return }
        val (method, path) = lines.firstOrNull()?.split(' ')?.takeIf { it.size >= 2 } ?: return; val out = s.getOutputStream().buffered(1 shl 16)
        val name = path.substringBefore('?').removePrefix("/$key/"); val heads = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        fun head(status: String, more: Map<String, String>) { out.write(("HTTP/1.1 $status\r\n" + (more + mapOf("Access-Control-Allow-Origin" to "*", "Access-Control-Allow-Headers" to "*", "Access-Control-Expose-Headers" to "*", "Connection" to "close")).map { "${it.key}: ${it.value}\r\n" }.joinToString("") + "\r\n").toByteArray()) }
        if (path.startsWith("/$key/") && method == "OPTIONS") { head("204 No Content", emptyMap()); out.flush(); return }
        val url = links[name]
        if (!path.startsWith("/$key/") || method != "GET" && method != "HEAD" || url == null) { head("404 Not Found", mapOf("Content-Length" to "0")); out.flush(); return }
        fetch(url, heads["range"]) { got ->
            val type = got.headers["content-type"].orEmpty(); val list = "mpegurl" in type.lowercase() || url.substringBefore('?').endsWith(".m3u8", true)
            if (list && got.status in 200..299) {
                val b = rewrite(got.body.readBytes().decodeToString(), url).toByteArray(); head("200 OK", mapOf("Content-Type" to "application/x-mpegURL", "Content-Length" to b.size.toString())); if (method == "GET") out.write(b)
            } else {
                val keep = listOf("content-length" to "Content-Length", "content-range" to "Content-Range", "accept-ranges" to "Accept-Ranges").mapNotNull { (k, v) -> got.headers[k]?.let { v to it } }.toMap()
                head("${got.status} ${if (got.status == 206) "Partial Content" else if (got.status in 200..299) "OK" else "Error"}", mapOf("Content-Type" to type.ifEmpty { "application/octet-stream" }) + keep)
                if (method == "GET") got.body.copyTo(out, 1 shl 16)
            }
            out.flush()
        }
    }
    private fun line(i: java.io.InputStream): String? { val b = StringBuilder(); while (true) { val c = i.read(); if (c < 0) return null; if (c == 10) return b.toString().trimEnd('\r'); b.append(c.toChar()); if (b.length > 8_000) return null } }
    /** 재생 목록 안의 주소도 모두 이 창구를 지나게 바꿔요. */
    fun rewrite(text: String, at: String): String = text.lines().joinToString("\n") { raw ->
        val l = raw.trim()
        when { l.isEmpty() -> l; l.startsWith("#") -> Regex("URI=\"([^\"]+)\"").replace(l) { m -> if (m.groupValues[1].startsWith("data:")) m.value else "URI=\"${link(URI(at).resolve(m.groupValues[1]).toString())}\"" }; else -> link(URI(at).resolve(l).toString()) }
    }
    override fun close() { shut = true; runCatching { server.close() }; pool.shutdownNow() }
}
