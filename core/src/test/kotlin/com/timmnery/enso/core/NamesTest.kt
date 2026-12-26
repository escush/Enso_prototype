package com.timmnery.enso.core

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class NamesTest {
    private fun file(vararg b: Any): File = File.createTempFile("enso", ".bin").apply { deleteOnExit(); outputStream().use { o -> b.forEach { x -> o.write(if (x is String) x.toByteArray(Charsets.ISO_8859_1) else x as ByteArray) } } }
    private fun zip(vararg names: String, kind: String? = null): File = File.createTempFile("enso", ".bin").apply { deleteOnExit(); ZipOutputStream(outputStream()).use { z -> if (kind != null) { z.putNextEntry(ZipEntry("mimetype")); z.write(kind.toByteArray()) }; names.forEach { z.putNextEntry(ZipEntry(it)); z.write(1) } } }

    @Test fun insides() {
        assertEquals("apk", Names.sniff(zip("classes.dex", "AndroidManifest.xml")))
        assertEquals("zip", Names.sniff(zip("enso/app/src/main/AndroidManifest.xml", "enso/enso.jks")), "소스 묶음은 앱이 아니에요")
        assertEquals("docx", Names.sniff(zip("[Content_Types].xml", "word/document.xml")))
        assertEquals("hwpx", Names.sniff(zip("Contents/section0.xml", kind = "application/hwp+zip")))
        assertEquals("epub", Names.sniff(zip("META-INF/container.xml", kind = "application/epub+zip")))
        assertEquals("pdf", Names.sniff(file("%PDF-1.7\n"))); assertEquals("mp4", Names.sniff(file(ByteArray(4), "ftypisom"))); assertEquals("webp", Names.sniff(file("RIFF", ByteArray(4), "WEBPVP8 ")))
        assertNull(Names.sniff(file("그냥 글이에요".toByteArray()))); assertNull(Names.sniff(file("a")))
        // 옛 한글 파일: 512바이트 칸, 목록은 1번 칸
        val old = ByteArray(2048); "\u00D0\u00CF\u0011\u00E0".toByteArray(Charsets.ISO_8859_1).copyInto(old); old[30] = 9; old[48] = 1; "Root Entry".toByteArray(Charsets.UTF_16LE).copyInto(old, 1024); "BodyText".toByteArray(Charsets.UTF_16LE).copyInto(old, 1152)
        assertEquals("hwp", Names.sniff(file(old)))
        File("/home/user/enso-apk/enso-0.7.apk").takeIf { it.exists() }?.let { assertEquals("apk", Names.sniff(it)) }
        File("/home/user/enso-apk/enso-0.7-source.zip").takeIf { it.exists() }?.let { assertEquals("zip", Names.sniff(it)) }
    }

    @Test fun naming() {
        assertTrue(Names.vague("4f0c.bin")); assertTrue(Names.vague("downloadfile")); assertTrue(Names.vague("download.php")); assertFalse(Names.vague("enso-0.7.apk"))
        assertEquals("4f0c.apk", Names.with("4f0c.bin", "apk")); assertEquals("보고서.pdf", Names.with("보고서", "pdf"))
        assertEquals("엔소.apk", Names.keep("4f0c.bin", "엔소.apk"), "끝말을 고쳐 적으면 그대로")
        assertEquals("엔소.apk", Names.keep("a.apk", "엔소")); assertEquals("보고서 v1.2.pdf", Names.keep("a.pdf", "보고서 v1.2")); assertEquals("a.APK", Names.keep("b.APK", "a.APK"))
    }
}
