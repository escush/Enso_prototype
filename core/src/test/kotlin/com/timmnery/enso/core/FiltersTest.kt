package com.timmnery.enso.core

import java.io.File
import kotlin.test.*

class FiltersTest {
    private val net = mutableListOf<String>()
    private fun read(vararg lines: String): Filters { net.clear(); return Filters.read(listOf(lines.asSequence()), net::add) }

    // 요청 규칙은 그대로, 엔진이 모르는 것과 새 창 규칙은 뺀다.
    @Test fun net() {
        read("! 설명", "[Adblock Plus 2.0]", "||ads.com^", "||a.com^\$script,domain=b.com|~c.com", "||p.com^\$popup", "@@||ok.com^\$image", "0.0.0.0 bad.com", "||x.com^\$redirect=noop.js", "/ad[0-9]+\\.js\$/", "&ad_box_")
        assertEquals(listOf("||ads.com^", "||a.com^\$script,domain=b.com|~c.com", "@@||ok.com^\$image", "||bad.com^", "/ad[0-9]+\\.js\$/", "&ad_box_"), net)
    }

    // 자리를 지우는 규칙: 모두, 사이트마다, 예외.
    @Test fun hide() {
        val f = read("##.ad", "##.banner", "a.com,b.com##.top", "a.com#@#.banner", "~c.com##.side", "d.com##.x:has-text(광고)", "e.com##+js(set, a)", "f.com#?#.y", "g.com##.z:has(> a)", "@@||h.com^\$generichide", "@@||i.com^\$elemhide")
        assertEquals(setOf(".ad"), f.wide); assertEquals(setOf(".banner", ".side"), f.some)
        assertEquals(setOf(".top"), f.hosts["a.com"]); assertEquals(setOf(".top"), f.hosts["b.com"]); assertEquals(setOf(".z:has(> a)"), f.hosts["g.com"])
        assertEquals(setOf(".banner"), f.but["a.com"]); assertEquals(setOf(".side"), f.but["c.com"])
        assertNull(f.hosts["d.com"]); assertNull(f.hosts["e.com"]); assertNull(f.hosts["f.com"])
        assertEquals(setOf("h.com"), f.quiet); assertEquals(setOf("i.com"), f.none); assertEquals(0, f.net)
    }

    @Test fun conditions() {
        assertTrue(Filters.holds(" ext_ublock")); assertFalse(Filters.holds(" !ext_ublock")); assertTrue(Filters.holds(" env_mobile && !env_chromium")); assertTrue(Filters.holds(" (adguard || env_firefox) && ext_ublock"))
        read("!#if adguard", "||a.com^", "!#else", "||b.com^", "!#endif", "||c.com^"); assertEquals(listOf("||b.com^", "||c.com^"), net)
    }

    // 진짜 목록으로 크기와 시간을 본다. 파일이 있을 때만 한다.
    @Test fun real() {
        val dir = File(System.getenv("ENSO_LISTS") ?: return); val all = listOf("easylist.txt", "easyprivacy.txt", "ko/package/dist/filterslist-uBlockOrigin-classic.txt").map { File(dir, it).readText() }
        fun go(out: (String) -> Unit) = Filters.read(all.map { it.lineSequence() }, out)
        repeat(3) { val t = System.nanoTime(); go {}; println("read ${(System.nanoTime() - t) / 1_000_000}ms") }
        val lines = mutableListOf<String>(); val f = go(lines::add); val veil = f.veil().toString()
        println("net ${f.net} (${lines.sumOf { it.length + 1 }}, distinct ${lines.toSet().size}) wide ${f.wide.size} some ${f.some.size} hosts ${f.hosts.size} but ${f.but.size} quiet ${f.quiet.size} none ${f.none.size} veil ${veil.length}")
        println("naver ${f.hosts["naver.com"]?.take(5)} m.naver ${f.hosts["m.naver.com"]?.take(5)}"); println(f.some.take(12))
        File(dir, "net.txt").writeText(lines.joinToString("\n")); File(dir, "veil.json").writeText(veil)
    }
}
