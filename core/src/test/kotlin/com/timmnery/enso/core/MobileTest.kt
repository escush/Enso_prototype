package com.timmnery.enso.core

import kotlin.test.*
import kotlinx.serialization.json.*

/** 모바일 스페이스는 폰의 것이에요. PC 젠의 스페이스와 구분되고, 동기화해도 그대로예요. */
class MobileTest {
    private val m = Library.MOBILE
    private val pc = Library().addSpace("일", id = "work").addTab("https://a.com", "a", Place("work"), true, id = "a").addTab("https://c.com", "c", Place("work"), true, id = "c").toEssential("c")

    @Test fun marks() {
        assertTrue(Library.isMobile(m)); assertEquals(38, m.length)
        repeat(50) { assertFalse(Library.isMobile(Library.newSpaceId())); val id = Library.newSpaceId(true); assertTrue(Library.isMobile(id)); assertTrue(Regex("\\{[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}}").matches(id), id) }
        assertFalse(Library.isMobile("work")); assertFalse(Library.isMobile(""))
    }

    @Test fun afterTheSpacesOfZen() {
        val x = Library.newSpaceId(true); val l = SyncState.fresh("모바일").library.addSpace("일", id = "work").addSpace("여행", id = x).addSpace("집", id = "home")
        assertEquals(listOf("work", "home", m, x), l.spaces.map { it.id }); assertEquals(listOf("work", "home", m, x), l.layout.list("spaces"))
    }

    @Test fun essentialsStayWithZen() {
        val l = pc.addSpace("모바일", id = m); assertEquals(1, l.essentials("work").size); assertTrue(l.essentials(m).isEmpty()); assertTrue(l.essentials(m, false).isEmpty())
        // PC에 다른 스페이스가 없으면 볼 자리가 없으니 모바일에서 보여요.
        assertEquals(1, l.removeSpace("work").essentials(m).size)
    }

    @Test fun joinKeepsThePhone() {
        val f = Library.newFolderId()
        val phone = SyncState.fresh("모바일").library.let { l ->
            l.addTab("https://p.com", "p", Place(m), true, id = "p").addTab("https://q.com", "q", Place(m), true, id = "q").addTab("https://o.com", "o", Place(m), false, id = "o")
                .addTab("https://s.com", "s", Place(m), true, id = "s").addTab("https://t.com", "t", Place(m), true, id = "t").split(listOf("s", "t"), "vsep", id = "split").addFolder("폴더", Place(m), listOf("q"), id = f)
        }
        val s = SyncState(phone, account = "u").receive(pc.recs); val l = s.library
        assertEquals(listOf("work", m), l.spaces.map { it.id })
        assertEquals(phone.pinned(m).map { it.id }, l.pinned(m).map { it.id }); assertEquals(listOf("o"), l.open(m).map { it.id }); assertEquals(listOf("q"), l.inFolder(f).map { it.id })
        assertEquals(listOf("s", "t"), l["split"]!!.list("tabs"))
        assertEquals(listOf("a"), l.pinned("work").map { it.id })
        // PC에는 모바일 스페이스가 더해질 뿐이에요.
        val up = s.changes(); assertTrue(up.deletes.isEmpty()); assertEquals(setOf(m, "p", "q", "s", "t", "split", f, LAYOUT_ID), up.puts.map { it.id }.toSet())
        assertEquals(listOf("work", m), up.puts.first { it.id == LAYOUT_ID }.list("spaces"))
    }

    @Test fun oldPhoneListGoesToMobile() {
        val phone = Library().addSpace("스페이스", id = "mine").addSpace("모바일", id = m).addTab("https://p.com", "p", Place("mine"), true, id = "p").addTab("https://e.com", "e", Place("mine"), true, id = "e").toEssential("e").addTab("https://o.com", "o", Place("mine"), false, id = "o")
        val l = SyncState(phone, account = "u").receive(pc.recs).library
        assertEquals(listOf("work", m), l.spaces.map { it.id }); assertEquals(listOf("e", "p"), l.pinned(m).map { it.id }); assertEquals(listOf("o"), l.open(m).map { it.id }); assertEquals(1, l.essentials("work").size)
    }

    @Test fun reinstallFindsItAgain() {
        val server = pc.addSpace("내 폰", id = m).addTab("https://x.com", "x", Place(m), true, id = "x")
        val phone = SyncState.fresh("모바일").library.addTab("https://p.com", "p", Place(m), true, id = "p")
        val l = SyncState(phone, account = "u").receive(server.recs).library
        assertEquals(listOf("work", m), l.spaces.map { it.id }); assertEquals("내 폰", l[m]!!.str("name")); assertEquals(listOf("x", "p"), l.pinned(m).map { it.id })
    }

    @Test fun twoPhonesShareOne() {
        // 이미 연결해 둔 폰 두 대가 새 버전으로 바뀌면서 저마다 만들어도 하나로 합쳐져요.
        val a = SyncState(pc, base = pc.recs, account = "u", joining = false); val one = a.copy(library = pc.addSpace("모바일", id = m).addTab("https://x.com", "x", Place(m), true, id = "x"))
        val two = a.copy(library = pc.addSpace("모바일", id = m).addTab("https://y.com", "y", Place(m), true, id = "y"))
        val got = two.receive(one.changes().puts.associateBy { it.id }).library
        assertEquals(listOf("work", m), got.spaces.map { it.id }); assertEquals(setOf("x", "y"), got.pinned(m).map { it.id }.toSet())
    }

    @Test fun deletedOnThePc() {
        val s = SyncState(pc.addSpace("집", id = "home").addSpace("모바일", id = m).addTab("https://o.com", "o", Place(m), false, id = "o"), account = "u", joining = false).let { it.copy(base = it.projection()) }
        val l = s.receive(mapOf(m to null)).library
        assertEquals(listOf("work", "home"), l.spaces.map { it.id }); assertEquals(listOf("o"), l.open("work").map { it.id })
    }
}
