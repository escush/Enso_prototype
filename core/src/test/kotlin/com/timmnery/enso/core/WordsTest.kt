package com.timmnery.enso.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WordsTest {
    private val all = listOf("en", "ko", "ja", "zh-Hans", "zh-Hant", "pt", "de")

    @Test fun script() {
        assertEquals("ko", Words.language("오늘 iPhone 새 모델이 나왔다", "en", true, "en"))
        assertEquals("en", Words.language("The Korean word 한글 means the alphabet", "en", true, "ko"))
        assertEquals("ja", Words.language("今日はいい天気ですね", "zh", true, null))
        assertEquals("ja", Words.language("東京都", "un", false, "ja"))
        assertEquals("zh-Hans", Words.language("你好", null, false, "ko"))
        assertEquals("zh-Hant", Words.language("臺灣大學", "zh-Hant", false, null))
    }

    @Test fun latin() {
        assertEquals("de", Words.language("Guten Morgen", "de", true, "en"))
        assertEquals("en", Words.language("Settings", "da", false, "en-US").let { Words.match(it, all) })
        assertEquals("da", Words.language("Settings", "da", false, "ko"))
        assertEquals("en", Words.language("OK", "un", false, "ko"))
        assertNull(Words.language("123 …!", "un", false, "en"))
    }

    @Test fun match() {
        assertEquals("zh-Hans", Words.match("zh", all)); assertEquals("zh-Hant", Words.match("zh-TW", all)); assertEquals("zh-Hant", Words.match("zh-Hant", all))
        assertEquals("pt", Words.match("pt-BR", all)); assertNull(Words.match("da", all)); assertNull(Words.match(null, all))
    }
}
