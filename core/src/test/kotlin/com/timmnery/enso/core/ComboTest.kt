package com.timmnery.enso.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComboTest {
    private fun c(s: String) = Combo.parse(s)!!
    private val usual = mapOf("new" to listOf(c("Ctrl+T")), "reload" to listOf(c("Ctrl+R"), c("F5")), "copy" to listOf(c("Ctrl+Shift+C")))

    @Test fun `적은 대로 읽고 다시 적어요`() {
        for (s in listOf("Ctrl+T", "Ctrl+Alt+Shift+C", "Alt+Left", "F5", "Ctrl+=", "Ctrl+-", "Ctrl+,")) assertEquals(s, c(s).toString())
        assertNull(Combo.parse("")); assertNull(Combo.parse("Ctrl")); assertNull(Combo.parse("Meta+T")); assertEquals("Ctrl + +", c("Ctrl+=").label)
    }
    @Test fun `사이트에 양보하는 키`() {
        for (s in listOf("Ctrl+K", "Ctrl+S", "Ctrl+Shift+K", "Ctrl+=", "Ctrl+0", "Ctrl+I")) assertTrue(c(s).polite, s)
        for (s in listOf("Ctrl+T", "Ctrl+W", "Ctrl+Shift+T", "Ctrl+1", "Alt+1", "Ctrl+Alt+V", "Ctrl+Tab", "F5", "Ctrl+Alt+Shift+C")) assertFalse(c(s).polite, s)
    }
    @Test fun `글자 칠 때 쓰는 키는 못 써요`() {
        for (s in listOf("A", "Shift+A", "Ctrl+C", "Ctrl+V", "Left", "Enter", "Ctrl+Left")) assertFalse(c(s).usable, s)
        for (s in listOf("F2", "Shift+F3", "Alt+Q", "Ctrl+Q")) assertTrue(c(s).usable, s)
    }
    @Test fun `처음 키`() {
        val m = Keymap(usual, emptyMap())
        assertEquals("new", m.find(c("Ctrl+T"))); assertEquals("reload", m.find(c("F5"))); assertNull(m.find(c("Ctrl+Q"))); assertEquals(listOf(c("Ctrl+R"), c("F5")), m.of("reload"))
    }
    @Test fun `키를 바꾸면 옛 키는 풀려요`() {
        val m = Keymap(usual, Keymap(usual, emptyMap()).change("new", c("Ctrl+Q")))
        assertEquals("new", m.find(c("Ctrl+Q"))); assertNull(m.find(c("Ctrl+T")))
        assertEquals(emptyMap(), m.change("new", c("Ctrl+T")))
    }
    @Test fun `다른 일이 쓰던 키를 가져와요`() {
        val one = Keymap(usual, Keymap(usual, emptyMap()).change("new", c("F5")))
        assertEquals("new", one.find(c("F5"))); assertEquals("reload", one.find(c("Ctrl+R"))); assertEquals(listOf(c("Ctrl+R")), one.of("reload"))
        val two = Keymap(usual, one.change("copy", c("F5")))
        assertEquals("copy", two.find(c("F5"))); assertEquals(emptyList(), two.of("new")); assertNull(two.find(c("Ctrl+T")))
    }
    @Test fun `키를 없애고 새로 붙여요`() {
        val gone = Keymap(usual, Keymap(usual, emptyMap()).change("reload", null))
        assertNull(gone.find(c("F5"))); assertEquals(emptyList(), gone.of("reload"))
        val more = Keymap(usual, gone.change("tool:translate", c("Alt+T"))); assertEquals("tool:translate", more.find(c("Alt+T")))
        assertEquals(mapOf("reload" to ""), more.change("tool:translate", null)); assertEquals(mapOf("reload" to "", "copy" to "Alt+T"), more.change("copy", c("Alt+T")))
    }
}
