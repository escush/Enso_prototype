package com.timmnery.enso

import android.text.Html
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.storage.BookmarkInfo
import mozilla.components.concept.storage.BookmarkNode
import mozilla.components.concept.storage.BookmarkNodeType

/**
 * 링크 스크랩. 북마크의 ‘Link Library’ 폴더에 넣어요.
 * 젠도 북마크를 동기화하니까, PC 젠의 북마크 메뉴에 있는 같은 이름의 폴더와 서로 맞춰져요. 폴더는 이름으로 찾아서, 젠에서 먼저 만들어 둔 폴더도 그대로 써요.
 */
class Scraps(private val core: Core) {
    /** 스크랩 하나. [group]은 젠에서 그 안에 만든 폴더의 이름이에요. */
    class Link(val node: BookmarkNode, val group: String?) { val url get() = node.url.orEmpty(); val title get() = node.title?.ifBlank { null } ?: url.short() }

    private val store get() = core.bookmarks.value
    private val lock = Mutex()
    /** 목록이 바뀔 때마다 하나씩 올라가요. */
    val round = MutableStateFlow(0)
    fun changed() = round.update { it + 1 }
    /** 북마크를 고친 다음에. 화면을 새로 그리고 PC에도 바로 알려요. */
    fun touched() { changed(); core.account.marks() }

    private fun ours(n: BookmarkNode) = n.title?.trim().equals(NAME, true)
    /** 이 주소로 넣어 둔 것을 스크랩과 보통 북마크로 나눠요. 북마크를 지울 때 스크랩까지 지우지 않게요. */
    suspend fun split(url: String): Pair<List<BookmarkNode>, List<BookmarkNode>> = withContext(Dispatchers.IO) {
        store.getBookmarksWithUrl(url).getOrNull().orEmpty().partition { n ->
            var up = n.parentGuid; var inside = false
            while (!inside && up != null) { val f = store.getBookmark(up).getOrNull() ?: break; inside = ours(f); up = f.parentGuid }
            inside
        }
    }

    private suspend fun folders(): List<BookmarkNode> {
        fun find(n: BookmarkNode): List<BookmarkNode> = if (n.type != BookmarkNodeType.FOLDER) emptyList() else if (ours(n)) listOf(n) else n.children.orEmpty().flatMap(::find)
        return ROOTS.flatMap { r -> store.getTree(r, recursive = true).getOrNull()?.let(::find).orEmpty() }
    }

    /** 스크랩한 것 전부. 새로 넣은 것이 앞에 와요. */
    suspend fun all(): List<Link> = withContext(Dispatchers.IO) {
        fun links(n: BookmarkNode, group: String?): List<Link> = n.children.orEmpty().flatMap { c -> when (c.type) { BookmarkNodeType.ITEM -> listOf(Link(c, group)); BookmarkNodeType.FOLDER -> links(c, c.title); else -> emptyList() } }
        folders().flatMap { links(it, null) }.filter { it.url.isNotEmpty() }.sortedByDescending { it.node.dateAdded }
    }

    /** 넣었으면 true, 이미 있으면 false. 제목을 모르면 우선 넣고 나서 페이지에서 읽어 와 바꿔요. */
    suspend fun keep(url: String, title: String, named: (String) -> Unit = {}): Boolean {
        val id = put(url, title) ?: return false
        changed()
        core.scope.launch {
            if (title.isBlank()) call(id, url)?.let(named)
            touched()
        }
        return true
    }

    private suspend fun call(id: String, url: String): String? { val t = name(url) ?: return null; val n = store.getBookmark(id).getOrNull() ?: return null; store.updateNode(id, BookmarkInfo(n.parentGuid, n.position, t, url)); return t }
    private val asked = mutableSetOf<String>()
    /** 넣을 때 제목을 읽지 못한 링크를 다시 읽어 봐요. 한 번 켠 동안 한 번씩만 해요. */
    suspend fun names(all: List<Link>) { if (all.filter { it.node.title == it.url.short() && asked.add(it.node.guid) }.take(8).count { call(it.node.guid, it.url) != null } > 0) touched() }

    private suspend fun put(url: String, title: String): String? {
        return lock.withLock {
            withContext(Dispatchers.IO) {
                if (split(url).first.isNotEmpty()) return@withContext null
                val folder = folders().firstOrNull()?.guid ?: store.addFolder("menu________", NAME, 0u).getOrThrow()
                store.addItem(folder, url, title.ifBlank { url.short() }, 0u).getOrThrow()
            }
        }
    }

    suspend fun rename(l: Link, title: String) { store.updateNode(l.node.guid, BookmarkInfo(l.node.parentGuid, l.node.position, title, l.url)); touched() }
    suspend fun drop(l: Link) { store.deleteNode(l.node.guid); touched() }

    /** 페이지의 제목. 다른 앱은 주소만 보낼 때가 많아서 직접 읽어 와요. */
    suspend fun name(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            core.client.fetch(Request(url, connectTimeout = 6L to TimeUnit.SECONDS, readTimeout = 6L to TimeUnit.SECONDS, cookiePolicy = Request.CookiePolicy.OMIT)).use { r ->
                if (r.status !in 200..299) return@use null
                val type = r.headers["Content-Type"].orEmpty(); if (type.isNotEmpty() && "html" !in type) return@use null
                val bytes = r.body.useStream { s -> val out = java.io.ByteArrayOutputStream(); val part = ByteArray(16_384); while (out.size() < 600_000) { val n = s.read(part); if (n < 0) break; out.write(part, 0, n) }; out.toByteArray() }
                val set = Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).let { it.find(type) ?: it.find(String(bytes, 0, minOf(bytes.size, 4_096), Charsets.ISO_8859_1)) }?.groupValues?.get(1)
                title(String(bytes, runCatching { Charset.forName(set ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)))
            }
        }.getOrNull()
    }

    companion object {
        const val NAME = "Link Library"
        private val ROOTS = listOf("menu________", "toolbar_____", "unfiled_____", "mobile______")

        private fun title(html: String): String? {
            val og = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(html).firstOrNull { Regex("(property|name)=[\"']og:title[\"']", RegexOption.IGNORE_CASE).containsMatchIn(it.value) }
                ?.let { Regex("content=(\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE).find(it.value) }?.let { it.groupValues[2] + it.groupValues[3] }
            val t = og?.ifBlank { null } ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)
            return t?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim().take(300).ifEmpty { null } }
        }
    }
}
