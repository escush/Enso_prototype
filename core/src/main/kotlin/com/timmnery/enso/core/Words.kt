package com.timmnery.enso.core

/** 고른 글이 어느 나라 말인지 정해요. 짧은 글은 자동으로 알아맞히기 어려워서 글자 모양과 페이지의 언어도 함께 봐요. */
object Words {
    /** @param found 엔진이 알아맞힌 언어. [sure]가 false면 자신이 없는 거예요. [page]는 페이지의 언어. */
    fun language(text: String, found: String?, sure: Boolean, page: String?): String? {
        var hangul = 0; var kana = 0; var han = 0; var letters = 0
        text.codePoints().forEach { c ->
            when (Character.UnicodeScript.of(c)) {
                Character.UnicodeScript.HANGUL -> hangul++
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana++
                Character.UnicodeScript.HAN -> han++
                else -> if (Character.isLetter(c)) letters++
            }
        }
        val guess = found?.takeIf { it.isNotBlank() && it != "un" }; fun base(l: String?) = l?.substringBefore('-')
        // 한글이나 가나 한 글자는 알파벳 서너 글자만큼의 뜻을 담아요.
        return when {
            hangul > 0 && hangul >= kana && hangul * 4 >= letters -> "ko"
            kana > 0 && kana * 4 >= letters -> "ja"
            han > 0 && han * 4 >= letters -> listOf(guess, page).firstOrNull { base(it) == "zh" || base(it) == "ja" } ?: "zh-Hans"
            letters == 0 -> null
            sure && guess != null -> guess
            else -> page?.takeIf { base(it) !in setOf("ko", "ja", "zh") } ?: guess ?: "en"
        }
    }

    /** 번역할 수 있는 언어 가운데 이 언어에 맞는 것. */
    fun match(lang: String?, all: List<String>): String? {
        val l = lang ?: return null; val b = l.substringBefore('-')
        return all.firstOrNull { it.equals(l, true) } ?: all.firstOrNull { it == b } ?: (if (l.contains("TW", true) || l.contains("HK", true)) all.firstOrNull { it.equals("$b-Hant", true) } else null) ?: all.firstOrNull { it.substringBefore('-') == b }
    }
}
