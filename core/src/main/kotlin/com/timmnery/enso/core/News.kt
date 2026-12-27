package com.timmnery.enso.core

import java.time.OffsetDateTime
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.w3c.dom.Element

/** 고정한 탭의 새 소식 하나. [url]은 그 탭에서 열 주소예요. */
data class NewsItem(val title: String, val sub: String, val url: String, val at: Long)

/** 메일이나 문서 서비스의 답을 읽어요. 어디에 물어보는지와 답의 모양은 젠의 ‘연동’과 같아요. */
object News {
    /** 메일 주소의 /u/1/처럼 어느 계정의 탭인지. */
    fun slot(url: String): String = Regex("/mail/u/([^/?#]+)").find(url)?.groupValues?.get(1) ?: Regex("[?&]authuser=([^&#]+)").find(url)?.groupValues?.get(1) ?: "0"
    fun mailFeed(slot: String) = "https://mail.google.com/mail/u/$slot/feed/atom/%5Esq_ig_i_personal"

    private fun Element.all(name: String): List<Element> = getElementsByTagNameNS("*", name).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private fun Element.text(name: String) = all(name).firstOrNull()?.textContent?.trim().orEmpty()
    private fun time(text: String) = runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrDefault(0)
    private fun json(text: String) = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** Gmail의 안 읽은 메일. 메일 목록이 아니면 null. */
    fun mail(xml: String, slot: String): List<NewsItem>? {
        // 바깥 파일을 불러오라는 문서는 읽지 않아요.
        if ("<!DOCTYPE" in xml || "<!ENTITY" in xml) return null
        val feed = runCatching { DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(xml.byteInputStream()).documentElement }.getOrNull()?.takeIf { it.localName == "feed" } ?: return null
        return feed.all("entry").map { e ->
            val id = Regex("[?&]message_id=([^&#]+)").find(e.all("link").firstOrNull()?.getAttribute("href").orEmpty())?.groupValues?.get(1).orEmpty(); val from = e.all("author").firstOrNull()
            NewsItem(e.text("title"), from?.text("name")?.ifEmpty { from.text("email") }.orEmpty(), "https://mail.google.com/mail/u/$slot/#inbox" + if (id.isEmpty()) "" else "/$id", time(e.text("modified").ifEmpty { e.text("issued") }))
        }.sortedByDescending { it.at }
    }

    private fun unwrap(o: JsonObject?): JsonObject? { val v = o?.obj("value"); return if (v != null && "value" in v && "role" in v) v.obj("value") else v }

    /** 노션 계정의 첫 워크스페이스. 옆 막대에 보이는 차례로 봐요. */
    fun notionSpace(text: String): String? {
        val map = json(text)?.obj("recordMap") ?: return null; val spaces = map.obj("space").orEmpty()
        return map.obj("space_view").orEmpty().values.mapNotNull { unwrap(it as? JsonObject)?.text("space_id") }.firstOrNull { it in spaces } ?: spaces.keys.firstOrNull()
    }
    /** 노션에서 최근에 본 페이지. */
    fun notion(text: String, origin: String): List<NewsItem>? = json(text)?.let { o -> (o["pages"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.text("id").isNotEmpty() }.map { p ->
        val name = p.text("name"); val slug = name.replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-'); val id = p.text("id").replace("-", "")
        NewsItem(name, p.text("iconEmoji"), "$origin/p/" + if (slug.isEmpty()) id else "${java.net.URLEncoder.encode(slug, "UTF-8")}-$id", (p["visitedAt"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0)
    }.sortedByDescending { it.at } }

    /** 피그마에서 최근에 연 파일. 그 답이 아니면 null. */
    fun figma(text: String): List<NewsItem>? = (json(text)?.obj("meta")?.get("recent_files") as? JsonArray)?.mapNotNull { it as? JsonObject }?.filter { it.text("key").isNotEmpty() }?.map { f ->
        NewsItem(f.text("name"), "", "https://www.figma.com/file/${f.text("key")}", time(f.text("touched_at").ifEmpty { f.text("updated_at") }))
    }?.sortedByDescending { it.at }
}
