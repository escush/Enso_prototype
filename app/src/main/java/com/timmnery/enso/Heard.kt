package com.timmnery.enso

import com.timmnery.enso.core.News
import com.timmnery.enso.core.NewsItem
import com.timmnery.enso.core.Pref
import com.timmnery.enso.core.Rec
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import org.json.JSONObject

/** 고정한 탭의 새 소식을 가져온 결과. */
sealed interface Told { data object Busy : Told; data object Out : Told; data object Failed : Told; data class All(val items: List<NewsItem>) : Told }

/** 젠의 ‘연동’: 고정한 메일, 노션, 피그마 탭의 새 소식을 그 탭의 로그인으로 읽어요. 읽은 것은 폰 안에서만 보여 주고 저장하지 않아요. */
class Heard(private val core: Core) {
    private class Service(val pref: Pref<Boolean>, val hosts: Set<String>, val read: suspend (Heard, Rec, String) -> List<NewsItem>)
    /** 로그인하지 않았을 때. */
    private class Out : Exception()
    private val old = mutableMapOf<String, Pair<Long, List<NewsItem>>>()

    private val all = listOf(
        Service(Zen.gmail, setOf("mail.google.com")) { h, rec, url -> val slot = News.slot(url); News.mail(h.get(rec, News.mailFeed(slot)), slot) ?: throw Exception("mail") },
        Service(Zen.notion, setOf("www.notion.so", "notion.so", "app.notion.com")) { h, rec, url ->
            val origin = "https://" + url.substringAfter("://").substringBefore("/"); val space = News.notionSpace(h.get(rec, "$origin/api/v3/loadUserContent", "{}")) ?: throw Out()
            News.notion(h.get(rec, "$origin/api/v3/getRecentPageVisits", JSONObject().put("spaceId", space).toString()), origin) ?: throw Exception("notion")
        },
        Service(Zen.figma, setOf("www.figma.com", "figma.com")) { h, rec, _ -> News.figma(h.get(rec, "https://www.figma.com/api/recent_files")) ?: throw Exception("figma") },
    )

    private fun service(rec: Rec): Pair<Service, String>? {
        if (rec.normal || !core.local.value[Zen.links]) return null
        val url = (rec.str("url") ?: return null).takeIf { it.startsWith("https://") } ?: return null; val host = url.substringAfter("://").substringBefore("/")
        return all.firstOrNull { host in it.hosts && core.local.value[it.pref] }?.let { it to url }
    }
    fun can(rec: Rec) = service(rec) != null
    /** 방금 본 소식. 새로 받는 동안 먼저 보여 줘요. */
    fun seen(rec: Rec): Told = old[rec.id]?.let { Told.All(it.second) } ?: Told.Busy

    suspend fun news(rec: Rec): Told {
        val (s, url) = service(rec) ?: return Told.Failed
        old[rec.id]?.takeIf { System.currentTimeMillis() - it.first < 60_000 }?.let { return Told.All(it.second) }
        return try { val items = s.read(this, rec, url); old[rec.id] = System.currentTimeMillis() to items; Told.All(items) }
        catch (e: Out) { old -= rec.id; Told.Out } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { old[rec.id]?.let { Told.All(it.second) } ?: Told.Failed }
    }

    /** 열려 있는 탭이면 그 페이지에서 받아요. 그래야 컨테이너의 로그인이 그대로 쓰여요. 닫혀 있으면 컨테이너가 없는 탭만 엔진으로 받아요. */
    private suspend fun get(rec: Rec, url: String, body: String? = null): String {
        val page = core.browser.live(rec.id)?.content?.url?.takeIf { it.substringBefore("/", "").isNotEmpty() && origin(it) == origin(url) }
        val (status, last, text) = page?.let { core.page.fetch(it, url, body) } ?: if (rec.str("containerGuid") != null) throw Exception("asleep") else withContext(Dispatchers.IO) {
            core.client.fetch(Request(url, if (body == null) Request.Method.GET else Request.Method.POST, if (body == null) null else MutableHeaders("Content-Type" to "application/json"), 10L to TimeUnit.SECONDS, 15L to TimeUnit.SECONDS, body?.let(Request.Body::fromString), cookiePolicy = Request.CookiePolicy.INCLUDE)).use { Triple(it.status, it.url, it.body.string()) }
        }
        if (status == 401 || status == 403 || last.startsWith("https://accounts.google.com/") || last.startsWith("https://www.figma.com/login")) throw Out()
        if (status != 200) throw Exception("HTTP $status")
        return text
    }
    private fun origin(url: String) = url.split("/").take(3).joinToString("/")
}
