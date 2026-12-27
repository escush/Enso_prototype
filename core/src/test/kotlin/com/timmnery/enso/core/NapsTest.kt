package com.timmnery.enso.core

import kotlin.test.Test
import kotlin.test.assertEquals

class NapsTest {
    private val now = 1_000_000L
    private fun tab(id: String, ago: Long, busy: Boolean = false) = Awake(id, now - ago, busy)

    @Test fun 최근에_본_것부터_남겨요() = assertEquals(listOf("c", "d"), naps(listOf(tab("d", 40), tab("a", 0, true), tab("c", 30), tab("b", 10)), 2, 1_000, now))
    @Test fun 바쁜_탭은_오래됐어도_남아요() = assertEquals(listOf("b"), naps(listOf(tab("a", 9_000, true), tab("b", 10)), 1, 1_000, now))
    @Test fun 바쁜_탭이_자리보다_많아도_괜찮아요() = assertEquals(listOf("c"), naps(listOf(tab("a", 1, true), tab("b", 2, true), tab("c", 3)), 1, 1_000, now))
    @Test fun 자리가_남아도_오래_안_봤으면_내려놔요() = assertEquals(listOf("b"), naps(listOf(tab("a", 5), tab("b", 2_000)), 10, 1_000, now))
    @Test fun 다_최근에_봤으면_그대로_둬요() = assertEquals(emptyList(), naps(listOf(tab("a", 5), tab("b", 20)), 10, 1_000, now))
}
