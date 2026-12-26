package com.timmnery.enso

import android.text.Html
import mozilla.components.concept.storage.BookmarkNode
import mozilla.components.concept.storage.BookmarkNodeType
import mozilla.components.concept.storage.LoginEntry

/** 다른 브라우저에서 옮겨 오기와 내보내기. 북마크는 HTML, 비밀번호는 CSV예요. */
class Move(private val core: Core) {
    private val mobile = "mobile______"

    suspend fun bookmarksIn(html: String): Int {
        val store = core.bookmarks.value; val path = ArrayDeque(listOf(mobile)); var name: String? = null; var n = 0
        fun plain(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().trim()
        val token = Regex("<H3[^>]*>(.*?)</H3>|<A\\s[^>]*?HREF=\"([^\"]*)\"[^>]*>(.*?)</A>|<DL[^>]*>|</DL>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        for (m in token.findAll(html)) {
            val t = m.value
            when {
                t.startsWith("<H3", true) -> name = plain(m.groupValues[1])
                t.startsWith("<DL", true) -> { path += name?.let { store.addFolder(path.last(), it.ifBlank { L("폴더") }).getOrNull() } ?: path.last(); name = null }
                t.startsWith("</DL", true) -> if (path.size > 1) path.removeLast()
                else -> { val url = plain(m.groupValues[2]); if (url.startsWith("http") && store.addItem(path.last(), url, plain(m.groupValues[3]).ifBlank { url.short() }, null).isSuccess) n++ }
            }
        }
        return n
    }

    suspend fun bookmarksOut(): String {
        fun safe(s: String?) = Html.escapeHtml(s.orEmpty())
        fun StringBuilder.put(n: BookmarkNode, pad: String) {
            when (n.type) {
                BookmarkNodeType.ITEM -> append("$pad<DT><A HREF=\"${safe(n.url)}\" ADD_DATE=\"${n.dateAdded / 1000}\">${safe(n.title?.ifBlank { null } ?: n.url)}</A>\n")
                BookmarkNodeType.FOLDER -> { append("$pad<DT><H3>${safe(n.title)}</H3>\n$pad<DL><p>\n"); n.children.orEmpty().forEach { put(it, "$pad    ") }; append("$pad</DL><p>\n") }
                BookmarkNodeType.SEPARATOR -> append("$pad<HR>\n")
            }
        }
        return buildString {
            append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
            core.bookmarks.value.getTree("root________", recursive = true).getOrNull()?.children.orEmpty().filter { !it.children.isNullOrEmpty() }.forEach { put(it, "    ") }
            append("</DL><p>\n")
        }
    }

    /** 브레이브, 크롬, 파이어폭스, 삼성 브라우저가 내보낸 CSV를 읽어요. */
    suspend fun passwordsIn(csv: String): Int {
        val rows = parse(csv.removePrefix("\uFEFF")); val head = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return 0
        val u = head.indexOfFirst { it == "url" || it == "login_uri" || it == "website" }; val n = head.indexOfFirst { it == "username" || it == "login_username" }; val p = head.indexOfFirst { it == "password" || it == "login_password" }
        if (u < 0 || p < 0) return -1
        var done = 0
        for (r in rows.drop(1)) {
            val at = runCatching { java.net.URI(r[u].trim()) }.getOrNull() ?: continue; val host = at.host ?: continue; val pass = r.getOrNull(p)?.ifEmpty { null } ?: continue
            val origin = "${at.scheme}://$host" + (if (at.port > 0) ":${at.port}" else "")
            if (runCatching { core.logins.value.addOrUpdate(LoginEntry(origin = origin, formActionOrigin = "", username = r.getOrNull(n).orEmpty(), password = pass)) }.isSuccess) done++
        }
        return done
    }

    suspend fun passwordsOut(): String {
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        return "url,username,password\r\n" + core.logins.value.list().joinToString("") { listOf(it.origin, it.username, it.password).joinToString(",", transform = ::q) + "\r\n" }
    }

    companion object {
        fun parse(text: String): List<List<String>> {
            val out = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder(); var quoted = false; var i = 0
            fun end() { row += cell.toString(); cell.clear() }
            while (i < text.length) {
                val c = text[i]
                if (quoted) { if (c == '"') { if (text.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else quoted = false } else cell.append(c) }
                else when (c) { '"' -> quoted = true; ',' -> end(); '\r' -> Unit; '\n' -> { end(); if (row.any { it.isNotEmpty() }) out += row; row = mutableListOf() }; else -> cell.append(c) }
                i++
            }
            end(); if (row.any { it.isNotEmpty() }) out += row
            return out
        }
    }
}
