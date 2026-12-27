package com.timmnery.enso.core

import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TextsTest {
    @Test fun `글자 방식을 알아봐요`() {
        val s = "안녕하세요. 똠방각하 abc"
        assertEquals(s, Texts.decode(s.toByteArray())); assertEquals(s, Texts.decode(byteArrayOf(-17, -69, -65) + s.toByteArray()))
        assertEquals(s, Texts.decode(s.toByteArray(Charset.forName("x-windows-949")))); assertEquals(s, Texts.decode(byteArrayOf(-1, -2) + s.toByteArray(Charsets.UTF_16LE)))
        assertEquals("", Texts.decode(ByteArray(0)))
    }
    @Test fun face() {
        assertNull(Texts.face("글꼴이 아니에요".toByteArray()))
        File("/usr/share/fonts").walkTopDown().firstOrNull { it.name == "DejaVuSans.ttf" }?.let { assertEquals("DejaVu Sans", Texts.face(it.readBytes())) }
    }
    @Test fun `조사를 이름에 맞춰요`() {
        fun all(p: String, vararg w: String) = w.map { it + josa(it, p) }
        assertEquals(listOf("집을", "주소를", "ClearURLs를", "uBlock Origin을", "Dark Reader를", "Unhook을", "GitHub를", "Reddit을", "3을", "2를"), all("을", "집", "주소", "ClearURLs", "uBlock Origin", "Dark Reader", "Unhook", "GitHub", "Reddit", "3", "2"))
        assertEquals(listOf("모바일로", "집으로", "Home으로", "Work로", "Google로", "읽을거리로"), all("로", "모바일", "집", "Home", "Work", "Google", "읽을거리"))
        assertEquals(listOf("영어는", "독일은", "日本는", "…은"), all("은", "영어", "독일", "日本", "…"))
    }
}
