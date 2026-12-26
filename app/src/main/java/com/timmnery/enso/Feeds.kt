package com.timmnery.enso

import com.timmnery.enso.core.*
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import mozilla.components.concept.fetch.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** 라이브 폴더. RSS 피드의 새 글을 폴더 안에 보여줘요. 설정은 PC와 함께 맞춰져요. */
class Feeds(private val core: Core) {
    class Config(val url: String, val max: Int, val range: Long, val interval: Long)

    fun config(folder: Rec): Config? {
        val live = folder.data.obj("live") ?: return null
        val state = live.obj("state") ?: return null
        if (live.str("type") != "rss") return null
        fun num(k: String) = (state[k] as? JsonPrimitive)?.longOrNull
        return Config(state.str("url") ?: return null, (num("maxItems") ?: 10).toInt(), num("timeRange") ?: 0, (num("interval") ?: 1_800_000).coerceAtLeast(60_000))
    }

    fun isLive(folder: Rec) = folder.data.obj("live") != null

    fun start() { core.scope.launch { while (true) { refresh(false); delay(60_000) } } }

    suspend fun refresh(force: Boolean, only: String? = null) {
        for (folder in core.browser.lib.folders) {
            if (only != null && folder.id != only) continue
            val c = config(folder) ?: continue
            val old = core.local.value.feeds[folder.id]
            if (!force && old != null && System.currentTimeMillis() - old.at < c.interval) continue
            val now = System.currentTimeMillis()
            val feed = runCatching { Feed(now, withContext(Dispatchers.IO) { fetch(c) }) }.getOrElse { Log.w(it); Feed(now, old?.items.orEmpty(), L("가져오지 못했어요")) }
            core.browser.set { it.copy(feeds = it.feeds + (folder.id to feed)) }
        }
    }

    private fun fetch(c: Config): List<FeedItem> {
        val text = core.client.fetch(Request(c.url, cookiePolicy = Request.CookiePolicy.OMIT)).use { r -> check(r.status in 200..299) { "HTTP ${r.status}" }; r.body.string() }
        val since = if (c.range > 0) System.currentTimeMillis() - c.range else 0
        return parse(text).filter { it.url.startsWith("http") && (c.range == 0L || it.at >= since) }.take(c.max)
    }

    /** 주소와 개수를 바꾸고 바로 다시 가져와요. */
    fun change(id: String, url: String, max: Int) {
        val live = core.browser.lib[id]?.data?.obj("live") ?: return
        val state = JsonObject(live.obj("state").orEmpty() + mapOf("url" to JsonPrimitive(url), "maxItems" to JsonPrimitive(max)))
        core.browser.edit { it.edit(id, "live" to JsonObject(live + ("state" to state))) }
        core.scope.launch { refresh(true, id) }
    }

    fun add(name: String, url: String, space: String): String {
        val id = Library.newFolderId()
        val live = buildJsonObject { put("type", "rss"); putJsonObject("state") { put("url", url); put("maxItems", 10); put("timeRange", 0); put("interval", 1_800_000) } }
        core.browser.edit { it.addFolder(name, Place(space), id = id).edit(id, "live" to live) }
        return id
    }

    companion object {
        fun parse(xml: String): List<FeedItem> {
            val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
            p.setInput(StringReader(xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t')))
            val out = mutableListOf<FeedItem>()
            var root: String? = null; var inItem = false; var title = ""; var link = ""; var date = ""
            while (p.next() != XmlPullParser.END_DOCUMENT) when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    val name = p.name
                    if (root == null) { root = name; require(name == "rss" || name == "feed" || name == "RDF") { L("피드가 아니에요") } }
                    else if (name == "item" || name == "entry") { inItem = true; title = ""; link = ""; date = "" }
                    else if (inItem) when (name) {
                        "title" -> if (title.isEmpty()) title = text(p)
                        "link" -> { val href = p.getAttributeValue(null, "href"); val rel = p.getAttributeValue(null, "rel"); if (href != null) { if (link.isEmpty() || rel == "alternate") link = href } else if (link.isEmpty()) link = text(p) }
                        "pubDate", "updated", "date" -> date = text(p)
                        "published" -> if (date.isEmpty()) date = text(p)
                    }
                }
                XmlPullParser.END_TAG -> if (p.name == "item" || p.name == "entry") { inItem = false; if (link.isNotBlank()) out += FeedItem(link.trim(), title.trim().ifBlank { link.short() }, time(date.trim())) }
                else -> Unit
            }
            return out
        }

        private fun text(p: XmlPullParser): String { val depth = p.depth; val sb = StringBuilder(); while (p.next() != XmlPullParser.END_TAG || p.depth > depth) if (p.eventType == XmlPullParser.TEXT) sb.append(p.text); return sb.toString() }
        private fun time(s: String): Long = listOf<(String) -> Instant>({ OffsetDateTime.parse(it).toInstant() }, { Instant.parse(it) }, { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }).firstNotNullOfOrNull { f -> runCatching { f(s).toEpochMilli() }.getOrNull() } ?: 0
    }
}
