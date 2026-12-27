package com.timmnery.enso.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContainerTest {
    private val lib = Library().addSpace("일", id = "s1").addContainer("업무", "briefcase", "orange", "c1").addSpace("집", container = "c1", id = "s2")
        .addTab("https://a.com/", "a", Place("s1"), pinned = false, id = "a")
        .addTab("https://b.com/", "b", Place("s2"), pinned = true, container = "c1", id = "b")
        .addEssential("https://e.com/", "e", container = "c1", id = "e").addEssential("https://f.com/", "f", id = "f")

    @Test fun `컨테이너를 지우면 그 안의 탭도 지워지고 스페이스는 남아요`() {
        val out = lib.removeContainer("c1")
        assertNull(out["c1"]); assertNull(out["b"]); assertNull(out["e"]); assertTrue(out["a"] != null)
        assertNull(out["s2"]?.str("containerGuid")); assertEquals(listOf("s1", "s2"), out.spaces.map { it.id })
        assertEquals(setOf("c1", "b", "e"), out.tombs)
    }

    @Test fun `에센셜을 나누지 않으면 어느 스페이스에서나 다 보여요`() {
        assertEquals(listOf("f"), lib.essentials("s1").map { it.id }); assertEquals(listOf("e"), lib.essentials("s2").map { it.id })
        assertEquals(setOf("e", "f"), lib.essentials("s1", apart = false).map { it.id }.toSet())
    }
}
