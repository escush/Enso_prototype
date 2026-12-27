package com.timmnery.enso.core

import kotlin.test.*

class ReelsTest {
    private val at = "https://v.example/a/b/master.m3u8?t=1"

    @Test fun `화질 목록은 좋은 것부터, 거의 같은 것은 하나만`() {
        val m = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"en\",URI=\"en.m3u8\"\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"ko\",DEFAULT=YES,URI=\"ko.m3u8\"\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,CODECS=\"avc1.4d,mp4a.40\",AUDIO=\"a\"\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080\n/top/hi.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080\nhi2.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=3900000,RESOLUTION=1920x1080\nhi3.m3u8\n"
        val t = Reels.master(m, at)!!; assertEquals(listOf(1080 to 4_000_000L, 1080 to 3_000_000L, 360 to 900_000L), t.map { it.height to it.rate })
        assertEquals("https://v.example/top/hi.m3u8", t[0].list); assertNull(t[0].talk); assertEquals("https://v.example/a/b/ko.m3u8", t[2].talk)
        assertNull(Reels.master("#EXTM3U\n#EXTINF:4,\na.ts\n#EXT-X-ENDLIST", at))
    }
    @Test fun `조각, 열쇠, 범위, 길이`() {
        val t = Reels.media("#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:7\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:4.5,\n#EXT-X-BYTERANGE:100@0\na.ts\n#EXTINF:2,\n#EXT-X-BYTERANGE:50\na.ts\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:1,\nb.ts\n#EXT-X-ENDLIST", at)
        assertEquals("ts", t.kind); assertEquals(7.5, t.length); assertEquals(listOf("bytes=0-99", "bytes=100-149", null), t.parts.map { it.range })
        assertEquals(7, t.parts[0].iv!!.last()); assertEquals(8, t.parts[1].iv!!.last()); assertNull(t.parts[2].key)
        val m = Reels.media("#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4,\n1.m4s\n#EXT-X-ENDLIST", at); assertEquals("mp4", m.kind); assertEquals(2, m.parts.size)
        assertEquals(Why.LIVE, assertFailsWith<Refused> { Reels.media("#EXTM3U\n#EXTINF:4,\n1.ts", at) }.why)
        assertEquals(Why.LOCKED, assertFailsWith<Refused> { Reels.media("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\"\n#EXTINF:4,\n1.ts\n#EXT-X-ENDLIST", at) }.why)
        assertEquals(Why.STRANGE, assertFailsWith<Refused> { Reels.media("<html>", at) }.why)
    }
    private fun mpd(body: String, more: String = "") = "<?xml version=\"1.0\"?><MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" type=\"static\" mediaPresentationDuration=\"PT0H0M10.5S\"$more><Period>$body</Period></MPD>"
    @Test fun `DASH 번호와 시간표`() {
        val x = mpd("<AdaptationSet mimeType=\"video/mp4\"><SegmentTemplate timescale=\"1000\" duration=\"4000\" startNumber=\"1\" initialization=\"\$RepresentationID\$/i.mp4\" media=\"\$RepresentationID\$/\$Number%03d\$.m4s\"/>" +
            "<Representation id=\"v1\" bandwidth=\"100\" height=\"360\" codecs=\"avc1\"/><Representation id=\"v2\" bandwidth=\"900\" height=\"720\" codecs=\"avc1\"/></AdaptationSet>" +
            "<AdaptationSet mimeType=\"audio/mp4\"><SegmentTemplate timescale=\"10\" initialization=\"a.mp4\" media=\"a-\$Time\$.m4s\"><SegmentTimeline><S t=\"0\" d=\"40\" r=\"1\"/><S d=\"25\"/></SegmentTimeline></SegmentTemplate><Representation id=\"a\" bandwidth=\"64\" codecs=\"mp4a\"/></AdaptationSet>" +
            "<AdaptationSet mimeType=\"video/webm\"><Representation id=\"w\" bandwidth=\"800\" height=\"720\" codecs=\"vp9\"><BaseURL>w.webm</BaseURL></Representation></AdaptationSet>")
        val t = Reels.dash(x, "https://v.example/d/m.mpd"); assertEquals(listOf(720, 360), t.map { it.height })
        assertEquals(listOf("v2/i.mp4", "v2/001.m4s", "v2/002.m4s", "v2/003.m4s").map { "https://v.example/d/$it" }, t[0].video!!.parts.map { it.url })
        assertEquals(listOf("a.mp4", "a-0.m4s", "a-40.m4s", "a-80.m4s").map { "https://v.example/d/$it" }, t[0].sound!!.parts.map { it.url }); assertEquals(964, t[0].rate)
    }
    @Test fun `DASH 파일 하나와 목록, 잠긴 영상`() {
        val t = Reels.dash(mpd("<BaseURL>x/</BaseURL><AdaptationSet contentType=\"video\"><Representation id=\"1\" mimeType=\"video/mp4\" height=\"480\" bandwidth=\"5\"><BaseURL>v.mp4</BaseURL><SegmentBase indexRange=\"1-2\"/></Representation></AdaptationSet>"), "https://v.example/m.mpd")
        assertEquals("https://v.example/x/v.mp4", t[0].video!!.parts.single().url); assertNull(t[0].sound)
        val l = Reels.dash(mpd("<AdaptationSet mimeType=\"video/mp4\"><Representation id=\"1\" bandwidth=\"5\"><SegmentList duration=\"5\"><Initialization sourceURL=\"i\"/><SegmentURL media=\"1\"/><SegmentURL media=\"2\" mediaRange=\"0-9\"/></SegmentList></Representation></AdaptationSet>"), "https://v.example/m.mpd")
        assertEquals(3, l[0].video!!.parts.size); assertEquals("bytes=0-9", l[0].video!!.parts[2].range)
        assertEquals(Why.LOCKED, assertFailsWith<Refused> { Reels.dash(mpd("<AdaptationSet mimeType=\"video/mp4\"><ContentProtection schemeIdUri=\"x\"/></AdaptationSet>"), at) }.why)
        assertEquals(Why.LIVE, assertFailsWith<Refused> { Reels.dash(mpd("").replace("static", "dynamic"), at) }.why)
    }

    @Test fun `DASH가 가리키는 파일은 따로 저장할 영상이 아니다`() {
        val x = mpd("<BaseURL>x/</BaseURL><AdaptationSet mimeType=\"video/mp4\"><Representation id=\"1\"><BaseURL>v.mp4</BaseURL></Representation></AdaptationSet>" +
            "<AdaptationSet mimeType=\"text/vtt\"><Representation id=\"t\"><BaseURL>/t.mp4</BaseURL></Representation></AdaptationSet>")
        assertEquals(setOf("https://v.example/d/x/v.mp4", "https://v.example/t.mp4"), Reels.files(x, "https://v.example/d/m.mpd"))
        assertEquals(emptySet(), Reels.files("<html/>", "https://v.example/d/m.mpd"))
    }

    @Test fun `ts의 소리 덩어리를 토막으로 나눈다`() {
        fun one(n: Int): ByteArray { val all = n + 7; return byteArrayOf(-1, 0xF1.toByte(), 0x50, (0x80 or (all shr 11)).toByte(), (all shr 3).toByte(), ((all and 7 shl 5) or 0x1F).toByte(), -4) + ByteArray(n) { 7 } }
        val all = one(300) + one(21) + one(2300); val got = sounds(all.size) { all[it].toInt() }
        assertEquals(listOf(7 to 300, 314 to 21, 342 to 2300), got.map { it.at to it.size }); assertEquals(setOf(44100), got.map { it.hz }.toSet())
        // 앞머리가 없는 소리와 잘린 덩어리.
        assertEquals(0, sounds(50) { 0x21 }.size); assertEquals(1, sounds(310) { all[it].toInt() }.size)
    }
}
