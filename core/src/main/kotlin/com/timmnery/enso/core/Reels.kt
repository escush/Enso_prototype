package com.timmnery.enso.core

import java.net.URI
import java.nio.ByteBuffer
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** 조각난 영상의 조각 하나. [range]는 파일의 일부만 받을 때의 범위, [length]는 초예요. */
class Part(val url: String, val range: String? = null, val key: String? = null, val iv: ByteArray? = null, val length: Double = 0.0)
/** 이어 붙이면 파일 하나가 되는 조각들. [kind]는 ts, mp4, webm이에요. */
class Track(val parts: List<Part>, val kind: String) { val length get() = parts.sumOf { it.length } }
/** 고를 수 있는 화질 하나. HLS는 [list]와 [talk]에 재생 목록의 주소가, DASH는 [video]와 [sound]에 조각이 들어 있어요. */
class Take(val height: Int, val rate: Long, val list: String? = null, val talk: String? = null, val video: Track? = null, val sound: Track? = null)

/** 저장할 수 없는 까닭. */
enum class Why { LIVE, LOCKED, EMPTY, STRANGE }
class Refused(val why: Why) : Exception(why.name)

/** 스트리밍 영상의 차림표(HLS의 m3u8, DASH의 mpd)를 읽어요. 네트워크는 쓰지 않아요. */
object Reels {
    private fun attrs(line: String) = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim('"') }
    private fun lines(text: String): List<String> { if (!text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U")) throw Refused(Why.STRANGE); return text.lines().map { it.trim() }.filter { it.isNotEmpty() } }
    private fun String.on(at: String): String = runCatching { URI(at).resolve(this).toString() }.getOrElse { URI(at).resolve(replace(" ", "%20").replace("|", "%7C")).toString() }

    /** 화질을 고르는 목록이면 좋은 화질부터 돌려줘요. 조각이 바로 들어 있는 목록이면 null이에요. */
    fun master(text: String, at: String): List<Take>? {
        val l = lines(text); val media = l.filter { it.startsWith("#EXT-X-MEDIA:") }.map(::attrs)
        val all = l.indices.filter { l[it].startsWith("#EXT-X-STREAM-INF") }.ifEmpty { return null }.mapNotNull { i ->
            val a = attrs(l[i]); val url = l.drop(i + 1).firstOrNull { !it.startsWith("#") } ?: return@mapNotNull null
            // 소리가 따로 있으면 기본으로 정해진 것을 골라요. 주소가 없으면 화면 쪽에 이미 들어 있는 소리예요.
            val talks = media.filter { it["TYPE"] == "AUDIO" && it["GROUP-ID"] == a["AUDIO"] && a["AUDIO"] != null }
            val talk = (talks.firstOrNull { it["DEFAULT"] == "YES" } ?: talks.firstOrNull { it["AUTOSELECT"] == "YES" } ?: talks.firstOrNull())?.get("URI")
            Take(a["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: 0, a["BANDWIDTH"]?.toLongOrNull() ?: 0, url.on(at), talk?.on(at))
        }
        return best(all)
    }
    /** 좋은 것부터. 해상도가 같고 비트레이트도 거의 같은 것은 하나만 남겨요. */
    private fun best(all: List<Take>) = all.sortedWith(compareByDescending<Take> { it.height }.thenByDescending { it.rate }).fold(mutableListOf<Take>()) { kept, t ->
        val last = kept.lastOrNull(); if (last == null || last.height != t.height || t.rate < last.rate * .85) kept += t; kept
    }

    /** 조각이 들어 있는 재생 목록. [live]가 아니면 끝이 있는 영상만 받아요. */
    fun media(text: String, at: String, live: Boolean = false): Track {
        val l = lines(text); if (!live && l.none { it.startsWith("#EXT-X-ENDLIST") }) throw Refused(Why.LIVE)
        var key: String? = null; var iv: ByteArray? = null; var map: String? = null; var range: String? = null; var end = 0L; var length = 0.0
        var seq = l.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE") }?.substringAfter(':')?.trim()?.toLongOrNull() ?: 0
        val parts = mutableListOf<Part>()
        fun span(x: String): String { val n = x.substringBefore('@').toLong(); val from = x.substringAfter('@', "").toLongOrNull() ?: end; end = from + n; return "bytes=$from-${end - 1}" }
        for (x in l) when {
            x.startsWith("#EXT-X-KEY") || x.startsWith("#EXT-X-SESSION-KEY") -> { val a = attrs(x)
                when (a["METHOD"]) { "NONE" -> { key = null; iv = null }
                    "AES-128" -> { if (a["KEYFORMAT"].let { it != null && it != "identity" }) throw Refused(Why.LOCKED); key = a["URI"]!!.on(at); iv = a["IV"]?.drop(2)?.padStart(32, '0')?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray() }
                    else -> throw Refused(Why.LOCKED) } }
            x.startsWith("#EXT-X-MAP") -> { val a = attrs(x); val u = a["URI"]!!.on(at); val r = a["BYTERANGE"]?.let(::span); if ("$u$r" != map) parts += Part(u, r); map = "$u$r" }
            x.startsWith("#EXT-X-BYTERANGE") -> range = span(x.substringAfter(':'))
            x.startsWith("#EXTINF") -> length = x.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
            !x.startsWith("#") -> { parts += Part(x.on(at), range, key, key?.let { iv ?: ByteBuffer.allocate(16).putLong(0).putLong(seq).array() }, length); range = null; length = 0.0; seq++ }
        }
        if (parts.none { it.length > 0 } && parts.isEmpty()) throw Refused(Why.EMPTY)
        val first = parts.last().url.substringBefore('?').lowercase()
        return Track(parts, if (map != null) "mp4" else if (first.endsWith(".mp4") || first.endsWith(".m4s")) "mp4" else if (first.endsWith(".aac")) "aac" else "ts")
    }

    // ---- DASH ----

    private fun Element.kids(name: String): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }.filter { it.localName == name }
    private fun Element.at(name: String): String? = getAttribute(name).ifEmpty { null }
    private fun secs(t: String?): Double = Regex("P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?)?").matchEntire(t.orEmpty())?.groupValues?.drop(1)?.map { it.toDoubleOrNull() ?: 0.0 }?.let { it[0] * 86400 + it[1] * 3600 + it[2] * 60 + it[3] } ?: 0.0
    private fun fill(t: String, id: String, rate: String, number: Long, time: Long) = Regex("\\$(?:(RepresentationID|Number|Bandwidth|Time)(?:%0(\\d+)d)?)?\\$").replace(t) { m ->
        when (m.groupValues[1]) { "RepresentationID" -> id; "Bandwidth" -> rate; "Number" -> number.toString(); "Time" -> time.toString(); else -> "$" }.padStart(m.groupValues[2].toIntOrNull() ?: 0, '0') }

    /** mpd가 가리키는 파일들. 화면만, 소리만, 자막만 든 것이라 따로 저장할 영상이 아니에요. */
    fun files(xml: String, at: String): Set<String> {
        val mpd = parse(xml); val out = mutableSetOf<String>(); if (mpd.localName != "MPD") return out
        fun look(e: Element, on: String) {
            val own = e.kids("BaseURL").mapNotNull { it.textContent?.trim()?.on(on) }; val here = own.firstOrNull() ?: on
            if (e.localName == "Representation" && (own.isNotEmpty() || here != at)) out += own.ifEmpty { listOf(here) }
            e.kids("SegmentList").flatMap { it.kids("SegmentURL") }.forEach { s -> s.at("media")?.let { out += it.on(here) } }
            for (k in listOf("Period", "AdaptationSet", "Representation")) e.kids(k).forEach { look(it, here) }
        }
        look(mpd, at); return out
    }

    /** mpd에서 화질마다 받을 조각을 뽑아요. */
    fun dash(xml: String, at: String): List<Take> {
        val mpd = parse(xml); if (mpd.localName != "MPD") throw Refused(Why.STRANGE)
        if (mpd.at("type") == "dynamic") throw Refused(Why.LIVE); if (mpd.all("ContentProtection").isNotEmpty()) throw Refused(Why.LOCKED)
        val periods = mpd.kids("Period"); if (periods.size != 1) throw Refused(Why.STRANGE); val period = periods[0]
        val total = secs(period.at("duration")).takeIf { it > 0 } ?: secs(mpd.at("mediaPresentationDuration"))
        fun Element.base(on: String) = kids("BaseURL").firstOrNull()?.textContent?.trim()?.on(on) ?: on
        val root = period.base(mpd.base(at))
        class One(val sound: Boolean, val webm: Boolean, val codec: String, val height: Int, val rate: Long, val set: Int, val track: () -> Track)
        val all = period.kids("AdaptationSet").flatMapIndexed { n, set -> val home = set.base(root)
            set.kids("Representation").mapNotNull { rep ->
                fun of(name: String) = rep.at(name) ?: set.at(name)
                val type = of("mimeType") ?: of("contentType")?.let { "$it/mp4" } ?: return@mapNotNull null; val video = type.startsWith("video"); if (!video && !type.startsWith("audio")) return@mapNotNull null
                val levels = listOf(rep, set, period); val here = rep.base(home); val id = rep.at("id").orEmpty(); val rate = rep.at("bandwidth").orEmpty()
                One(!video, type.endsWith("webm"), of("codecs").orEmpty(), of("height")?.toIntOrNull() ?: 0, rate.toLongOrNull() ?: 0, n) {
                    val templates = levels.mapNotNull { it.kids("SegmentTemplate").firstOrNull() }; val lists = levels.mapNotNull { it.kids("SegmentList").firstOrNull() }; val parts = mutableListOf<Part>()
                    if (templates.isNotEmpty()) {
                        fun t(name: String) = templates.firstNotNullOfOrNull { it.at(name) }
                        val scale = t("timescale")?.toDoubleOrNull() ?: 1.0; val first = t("startNumber")?.toLongOrNull() ?: 1; val media = t("media") ?: throw Refused(Why.STRANGE)
                        t("initialization")?.let { parts += Part(fill(it, id, rate, 0, 0).on(here)) }
                        val line = templates.firstNotNullOfOrNull { it.kids("SegmentTimeline").firstOrNull() }; var number = first
                        if (line != null) { var time = 0L; val s = line.kids("S")
                            s.forEachIndexed { i, x -> x.at("t")?.toLongOrNull()?.let { time = it }; val d = x.at("d")!!.toLong(); if (d <= 0) throw Refused(Why.STRANGE); var r = x.at("r")?.toLongOrNull() ?: 0
                                // r이 음수면 다음 칸이나 영상 끝까지 되풀이해요.
                                if (r < 0) r = ((s.getOrNull(i + 1)?.at("t")?.toDoubleOrNull() ?: (total * scale + (t("presentationTimeOffset")?.toDoubleOrNull() ?: 0.0))).minus(time) / d).let { Math.ceil(it - 1e-6).toLong() - 1 }.coerceAtLeast(0)
                                repeat((r + 1).coerceAtMost(100_000).toInt()) { parts += Part(fill(media, id, rate, number++, time).on(here), length = d / scale); time += d } }
                        } else { val d = t("duration")?.toDoubleOrNull()?.div(scale)?.takeIf { it > 0 } ?: throw Refused(Why.STRANGE); repeat(Math.ceil(total / d - 1e-6).toInt().coerceAtMost(100_000)) { parts += Part(fill(media, id, rate, number, ((number - first) * d * scale).toLong()).on(here), length = d); number++ } }
                    } else if (lists.isNotEmpty()) { val l = lists[0]; val d = (l.at("duration")?.toDoubleOrNull() ?: 0.0) / (l.at("timescale")?.toDoubleOrNull() ?: 1.0)
                        l.kids("Initialization").firstOrNull()?.let { parts += Part(it.at("sourceURL")?.on(here) ?: here, it.at("range")?.let { r -> "bytes=$r" }) }
                        l.kids("SegmentURL").forEach { parts += Part(it.at("media")?.on(here) ?: here, it.at("mediaRange")?.let { r -> "bytes=$r" }, length = d) }
                    } else parts += Part(here, length = total)
                    if (parts.isEmpty()) throw Refused(Why.EMPTY); Track(parts, if (type.endsWith("webm")) "webm" else "mp4")
                }
            } }
        // 한 파일에 함께 담을 수 있는 짝만 골라요. 어디서나 열리는 mp4가 먼저예요.
        fun rank(o: One) = when { o.webm -> 3; o.codec.startsWith("avc") -> 0; o.codec.startsWith("hvc") || o.codec.startsWith("hev") -> 1; else -> 2 }
        val sounds = all.filter { it.sound }; val films = all.filter { !it.sound }
        fun talk(webm: Boolean) = sounds.filter { it.webm == webm }.let { s -> s.filter { it.set == s.minOfOrNull { x -> x.set } }.maxByOrNull { it.rate } }
        val picks = films.filter { sounds.isEmpty() || talk(it.webm) != null }.groupBy { it.height }.values.flatMap { l -> val top = l.minOf(::rank); l.filter { rank(it) == top } }
        if (picks.isEmpty()) throw Refused(if (films.isEmpty()) Why.EMPTY else Why.STRANGE)
        return best(picks.map { v -> val a = talk(v.webm); Take(v.height, v.rate + (a?.rate ?: 0), video = v.track(), sound = a?.track?.invoke()) })
    }
}

/** 옛 형식(ts)에 든 소리(AAC)의 한 토막. [at]부터 [size]만큼이 앞머리를 뺀 진짜 소리예요. */
class Sound(val at: Int, val size: Int, val hz: Int)

private val HZ = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

/**
 * ts에서 꺼낸 소리는 여러 토막이 앞머리(ADTS)를 단 채 한 덩어리로 와요. mp4는 앞머리 없는 토막을 하나씩 받아요.
 * @return 앞머리가 없는 소리면 빈 목록.
 */
fun sounds(size: Int, byte: (Int) -> Int): List<Sound> {
    val all = mutableListOf<Sound>(); var p = 0
    while (p + 7 <= size) {
        if (byte(p) and 255 != 255 || byte(p + 1) and 0xF6 != 0xF0) break
        val head = if (byte(p + 1) and 1 == 1) 7 else 9; val hz = HZ.getOrNull(byte(p + 2) and 255 shr 2 and 15) ?: break
        val long = (byte(p + 3) and 3 shl 11) or (byte(p + 4) and 255 shl 3) or (byte(p + 5) and 255 shr 5)
        if (long <= head || p + long > size) break
        all += Sound(p + head, long - head, hz); p += long
    }
    return all
}

private fun parse(xml: String): Element = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false
    // 바깥 파일을 끌어오는 문서는 읽지 않아요. 안드로이드의 읽는 도구는 이 설정을 몰라서, 모르면 넘어가요.
    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
}.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(xml.replace(Regex("<!DOCTYPE[^>]*>"), "")))).documentElement
private fun Element.all(name: String): List<Element> = getElementsByTagNameNS("*", name).let { n -> (0 until n.length).map { n.item(it) as Element } }
private fun Element.first(name: String): String? = all(name).firstOrNull()?.textContent
