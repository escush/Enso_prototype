package com.timmnery.enso.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SharedTest {
    private fun check(text: String?, subject: String?, url: String?, title: String) { val s = Shared.read(text, subject); assertEquals(url, s.url); assertEquals(title, s.title) }

    // 주소만 오면 제목은 비어 있다.
    @Test fun linkOnly() = check("https://youtu.be/abc?si=1", null, "https://youtu.be/abc?si=1", "")
    // 제목이 따로 오면 그것을 쓴다.
    @Test fun subject() = check("https://a.com/1", "  오늘의   글 ", "https://a.com/1", "오늘의 글")
    // 제목 자리에 주소가 오면 쓰지 않는다.
    @Test fun linkAsSubject() = check("https://a.com/1", "https://a.com/1", "https://a.com/1", "")
    // 글 안에 섞인 주소를 골라내고 나머지를 제목으로 쓴다.
    @Test fun mixed() {
        check("[네이버지도]\n스타벅스 강남점\nhttps://naver.me/xyz", null, "https://naver.me/xyz", "[네이버지도] 스타벅스 강남점")
        check("맛집 목록 - https://a.com/list.", null, "https://a.com/list", "맛집 목록")
    }
    // 주소 안의 괄호는 남기고 문장의 괄호는 뺀다.
    @Test fun brackets() {
        check("(https://a.com/b)", null, "https://a.com/b", "")
        check("https://en.wikipedia.org/wiki/Zen_(browser)", null, "https://en.wikipedia.org/wiki/Zen_(browser)", "")
    }
    // www로 시작하면 https를 붙인다.
    @Test fun www() = check("www.naver.com 봐", null, "https://www.naver.com", "")
    // 링크가 없으면 주소가 없다.
    @Test fun noLink() { check("그냥 글이에요", null, null, "그냥 글이에요"); assertNull(Shared.read(null, null).url) }
}
