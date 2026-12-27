package com.timmnery.enso.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NewsTest {
    @Test fun unreadMailNewestFirst() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?><feed version="0.3" xmlns="http://purl.org/atom/ns#"><title>Gmail - Inbox for me@example.com</title><fullcount>2</fullcount>
            <entry><title>먼저 &amp; 온 것</title><summary>…</summary><link rel="alternate" href="https://mail.google.com/mail/u/0?account_id=me@example.com&amp;message_id=18b&amp;view=conv" type="text/html"/><modified>2026-12-01T08:00:00Z</modified><author><name>가</name><email>a@example.com</email></author></entry>
            <entry><title></title><link href="https://mail.google.com/mail/?message_id=18c"/><issued>2026-12-02T08:00:00Z</issued><author><name></name><email>b@example.com</email></author></entry></feed>"""
        val all = News.mail(xml, "1")!!
        assertEquals(listOf("", "먼저 & 온 것"), all.map { it.title }); assertEquals(listOf("b@example.com", "가"), all.map { it.sub })
        assertEquals("https://mail.google.com/mail/u/1/#inbox/18b", all[1].url)
        assertNull(News.mail("<html><body>Sign in</body></html>", "0")); assertNull(News.mail("not xml", "0")); assertNull(News.mail("<!DOCTYPE feed [<!ENTITY x SYSTEM \"file:///etc/hosts\">]><feed>&x;</feed>", "0"))
    }
    @Test fun mailAccountOfTab() {
        assertEquals("1", News.slot("https://mail.google.com/mail/u/1/#inbox")); assertEquals("0", News.slot("https://mail.google.com/")); assertEquals("me@example.com", News.slot("https://mail.google.com/mail/?authuser=me@example.com"))
    }
    @Test fun notionRecentPages() {
        val user = """{"recordMap":{"space":{"s2":{"value":{"value":{"id":"s2","name":"나"},"role":"editor"}},"s1":{"value":{"value":{"id":"s1","name":"가"},"role":"editor"}}},"space_view":{"v0":{"value":{"value":{"id":"v0","space_id":"s1"},"role":"editor"}}}}}"""
        assertEquals("s1", News.notionSpace(user)); assertNull(News.notionSpace("""{"recordMap":{}}"""))
        val all = News.notion("""{"pages":[{"id":"aa-bb","name":"할 일: 12월","iconEmoji":"📌","visitedAt":1000},{"id":"cc","name":"","iconEmoji":null,"visitedAt":2000}]}""", "https://www.notion.so")!!
        assertEquals("https://www.notion.so/p/cc", all[0].url); assertEquals("https://www.notion.so/p/" + java.net.URLEncoder.encode("할-일-12월", "UTF-8") + "-aabb", all[1].url); assertEquals("📌", all[1].sub)
    }
    @Test fun figmaRecentFiles() {
        val all = News.figma("""{"meta":{"recent_files":[{"key":"k1","name":"가","touched_at":"2026-12-01T00:00:00.000Z"},{"key":"k2","name":"나","updated_at":"2026-12-02T00:00:00.000Z"},{"name":"열쇠 없음"}]}}""")!!
        assertEquals(listOf("나", "가"), all.map { it.title }); assertEquals("https://www.figma.com/file/k2", all[0].url); assertNull(News.figma("{}")); assertNull(News.figma("<html>"))
    }
}
