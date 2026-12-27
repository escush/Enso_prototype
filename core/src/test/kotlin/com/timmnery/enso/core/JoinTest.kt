package com.timmnery.enso.core

import kotlin.test.*
import kotlinx.serialization.json.*

/** 처음에는 PC 젠이 기준이고, 연결된 다음에는 양쪽이 같아요. */
class JoinTest {
    private fun Library.shown(space: String) = Triple(essentials(space).map { it.id }, pinned(space).map { it.id }, open(space).map { it.id })
    private val pc = Library().addSpace("일", id = "work").addSpace("집", id = "home").let { l ->
        l.addTab("https://a.com", "a", Place("work"), true, id = "a").addTab("https://b.com", "b", Place("work"), true, id = "b").addTab("https://c.com", "c", Place("home"), true, id = "c").toEssential("c")
    }
    private val phone = Library().addSpace("스페이스", id = "mine").let { l ->
        l.addTab("https://p.com", "p", Place("mine"), true, id = "p").addTab("https://e.com", "e", Place("mine"), true, id = "e").toEssential("e").addTab("https://o.com", "o", Place("mine"), false, id = "o").addFolder("f", Place("mine"), listOf("p"))
    }

    @Test fun zenComesFirst() {
        val start = SyncState(phone, account = "u")
        assertTrue(start.joining); assertTrue(start.changes().isEmpty())
        val s = start.receive(pc.recs)
        assertFalse(s.joining)
        assertEquals(listOf("work", "home"), s.library.spaces.map { it.id })                 // 폰에만 있던 스페이스는 남지 않아요
        assertEquals(listOf("a", "b"), s.library.shown("work").second); assertEquals(listOf("c"), s.library.shown("work").first)
        assertEquals(setOf("p", "e", "o"), s.library.shown("work").third.toSet())             // 모바일 스페이스를 지운 폰이면 일반 탭으로 남아요
        assertTrue(s.library.folders.isEmpty())
        // PC에 올릴 것이 없어요. PC 젠은 그대로예요.
        assertTrue(s.changes().isEmpty(), s.changes().puts.toString()); assertEquals(pc.recs.keys, s.base.keys)
        assertFalse(SyncState.fromJson(s.toJson()).joining)
    }

    @Test fun thenBothWays() {
        var s = SyncState(phone, account = "u").receive(pc.recs)
        // 폰에서 바꾸면 PC로 가요.
        s = s.copy(library = s.library.addTab("https://n.com", "n", Place("home"), true, id = "n").edit("work", "name" to "업무".json()))
        val up = s.changes(); assertTrue(up.puts.any { it.id == "n" }); assertTrue(up.puts.any { it.id == "work" })
        s = s.uploaded(up.puts, up.deletes); assertTrue(s.changes().isEmpty())
        // PC에서 바꾸면 폰으로 와요.
        s = s.receive(mapOf("b" to null, "home" to s.library["home"]!!.with("name" to "우리 집".json())))
        assertNull(s.library["b"]); assertEquals("우리 집", s.library["home"]!!.str("name")); assertEquals("업무", s.library["work"]!!.str("name"))
        // 고정 탭으로 바꾸면 PC에도 올라가요.
        s = s.copy(library = s.library.move("p", Place("work"), true)); assertTrue(s.changes().puts.any { it.id == "p" })
    }

    @Test fun waitsForZen() {
        val s = SyncState(phone, account = "u").receive(mapOf("x" to Rec("x", Kind.CONTAINER, JsonObject(emptyMap()))))
        assertTrue(s.joining); assertEquals(phone, s.library); assertTrue(s.changes().isEmpty())
    }

    @Test fun oldInstallStaysJoined() {
        val o = JsonObject(SyncState(phone, account = "u").toJson() - "joining"); assertFalse(SyncState.fromJson(o).joining)
        val fresh = JsonObject(SyncState(phone).toJson() - "joining"); assertTrue(SyncState.fromJson(fresh).joining)
        val left = SyncState(phone, account = "u", joining = false).leave(); assertTrue(left.joining); assertNull(left.account); assertEquals(phone, left.library)
        assertFalse(SyncState(phone, account = "u", joining = false).forgetServer().joining)   // 서버가 비워진 것은 새 연결이 아니에요
    }
}
