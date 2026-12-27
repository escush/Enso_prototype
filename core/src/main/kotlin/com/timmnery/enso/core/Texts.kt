package com.timmnery.enso.core

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object Texts {
    /** 요즘 글자 방식(UTF-8)이 아니면 예전 한글 방식으로 읽어요. */
    fun decode(b: ByteArray): String {
        fun at(i: Int) = b.getOrNull(i)?.toInt()?.and(0xff)
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (at(0) == 0xFF && at(1) == 0xFE) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        fun strict(c: Charset) = runCatching { c.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString() }.getOrNull()
        strict(Charsets.UTF_8)?.let { return it }
        val old = listOf("windows-949", "x-windows-949", "EUC-KR").firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() }
        return old?.let { String(b, it) } ?: String(b, Charsets.UTF_8)
    }

    /** 글꼴 파일(TTF, OTF)에 적힌 글꼴 이름. */
    fun face(b: ByteArray): String? = runCatching {
        val d = ByteBuffer.wrap(b); val kind = d.getInt(0); if (kind != 0x00010000 && kind != 0x4F54544F && kind != 0x74727565) return null
        val at = (0 until d.getShort(4).toInt()).map { 12 + it * 16 }.first { d.getInt(it) == 0x6E616D65 }.let { d.getInt(it + 8) }
        val store = at + (d.getShort(at + 4).toInt() and 0xffff); var best: Pair<Int, String>? = null
        for (i in 0 until d.getShort(at + 2).toInt()) {
            val r = at + 6 + i * 12; val plat = d.getShort(r).toInt(); val lang = d.getShort(r + 4).toInt() and 0xffff; val id = d.getShort(r + 6).toInt(); if (id != 1 && id != 16) continue
            val n = d.getShort(r + 8).toInt() and 0xffff; val o = store + (d.getShort(r + 10).toInt() and 0xffff)
            val rank = (if (id == 16) 4 else 0) + (if (plat == 3 && lang == 0x409) 2 else if (plat == 1 && lang == 0) 1 else 0)
            val name = String(b, o, n, if (plat == 1) Charsets.ISO_8859_1 else Charsets.UTF_16BE)
            if (best == null || rank > best.first) best = rank to name
        }
        best?.second?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

private val PAIRS = listOf("을" to "를", "은" to "는", "이" to "가", "과" to "와", "으로" to "로")

/** 이름 뒤에 붙는 조사. 받침이 있으면 앞, 없으면 뒤의 것을 써요. 영어와 숫자는 소리로 어림해요. */
fun josa(word: String, particle: String): String {
    val pair = PAIRS.firstOrNull { particle == it.first || particle == it.second } ?: return particle
    val end = word.trimEnd { !it.isLetterOrDigit() }.lowercase().replace(SILENT, "$1"); val c = end.lastOrNull() ?: return particle
    val hangul = c in '가'..'힣'
    val closed = if (hangul) (c - '가') % 28 != 0 else CLOSED.containsMatchIn(end)
    // ㄹ 받침은 ‘으로’가 아니라 ‘로’예요.
    val l = if (hangul) (c - '가') % 28 == 8 else c in "l178"
    return if (closed && !(l && pair.first == "으로")) pair.first else pair.second
}
/** Home, Google처럼 소리 나지 않는 끝의 e. */
private val SILENT = Regex("([mnl])e$")
/** 우리말로 읽으면 받침으로 끝나는 영어와 숫자. */
private val CLOSED = Regex("([lmn013678]|ng|[aeiou][bcpt]|[aeiou]pp|ck|ook)$(?<!hub)")
