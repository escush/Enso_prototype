package com.timmnery.enso.core

/** 다른 앱이 ‘공유’로 보낸 글에서 링크와 제목을 골라내요. 앱마다 보내는 모양이 달라요. */
class Shared(val url: String?, val title: String) {
    companion object {
        private val LINK = Regex("""(?:https?://|\bwww\.)[^\s<>"“”「」『』]+""", RegexOption.IGNORE_CASE)

        fun read(text: String?, subject: String?): Shared {
            val all = text.orEmpty(); val found = LINK.find(all)?.value?.let(::trim)
            val url = found?.let { if (it.startsWith("www.", true)) "https://$it" else it }
            val name = subject?.let(::flat)?.takeIf { it.length > 1 && "://" !in it }
            val rest = if (found == null) flat(all) else flat(LINK.replace(all, " "))
            return Shared(url, (name ?: rest.takeIf { it.length > 1 && it.any(Char::isLetterOrDigit) }.orEmpty()).take(200))
        }

        /** 문장 끝에 붙은 마침표나 닫는 괄호는 주소가 아니에요. 주소 안에서 연 괄호는 남겨요. */
        private fun trim(s: String): String {
            var u = s
            while (u.isNotEmpty()) { val c = u.last(); if (c in ".,;:!?'…»" || c in ")]}" && u.count { it == c } > u.count { it == OPEN[c] }) u = u.dropLast(1) else break }
            return u
        }
        private val OPEN = mapOf(')' to '(', ']' to '[', '}' to '{')
        private fun flat(s: String) = s.replace(Regex("\\s+"), " ").trim(' ', '-', '–', '—', ':', '|', '·', '"', '“', '”')
    }
}
