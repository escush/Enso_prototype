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
}
