package com.timmnery.enso.core

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/** 받은 파일의 이름과 종류. 끝말이 맞아야 폰이 알맞은 앱으로 열어요. */
object Names {
    /** 끝말만 보고도 무슨 파일인지 아는 것들. 서버가 종류를 다르게 알려 줘도 이름을 믿어요. */
    private val SOLID = setOf(
        "apk", "apks", "xapk", "apkm", "zip", "7z", "rar", "tar", "gz", "tgz", "xz", "bz2", "alz", "egg", "iso", "dmg", "exe", "msi", "jar", "xpi", "crx",
        "pdf", "hwp", "hwpx", "doc", "docx", "xls", "xlsx", "xlsm", "ppt", "pptx", "odt", "ods", "odp", "epub", "txt", "csv", "tsv", "md", "rtf", "json", "xml", "ics", "vcf", "srt", "smi", "vtt", "torrent",
        "ttf", "otf", "woff", "woff2", "psd", "ai", "fig", "stl", "3mf", "step", "dxf", "dwg", "gba", "nds",
        "mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "mid", "jpg", "jpeg", "png", "gif", "webp", "avif", "heic", "svg", "bmp", "ico", "html", "htm", "mhtml",
    )
    /** 무슨 파일인지 알려 주지 않는 끝말. */
    private val VAGUE = setOf("bin", "php", "jsp", "asp", "aspx", "do", "cgi", "action", "file", "tmp", "dat", "download", "unknown")

    fun ending(name: String) = name.substringAfterLast('.', "").lowercase()
    fun solid(name: String) = ending(name) in SOLID
    /** 이름만으로는 무슨 파일인지 알 수 없는지. */
    fun vague(name: String) = ending(name).let { it.isEmpty() || it.length > 10 || it in VAGUE || !it.all(Char::isLetterOrDigit) }

    /** [typed]는 새로 적은 이름. 끝말을 빠뜨렸으면 원래 끝말을 붙이고, 아는 끝말로 고쳐 적었으면 그대로 둬요. */
    fun keep(old: String, typed: String): String {
        val end = ending(old)
        return if (end.isEmpty() || ending(typed) == end || solid(typed)) typed else "$typed.${old.substringAfterLast('.')}"
    }

    /** 모르는 끝말을 떼고 [end]를 붙여요. */
    fun with(name: String, end: String) = (if (ending(name) in VAGUE) name.substringBeforeLast('.') else name).trimEnd('.').ifEmpty { "file" } + ".$end"

    /** 파일의 앞부분을 보고 알맞은 끝말을 찾아요. 모르면 null이에요. */
    fun sniff(f: File): String? {
        val b = ByteArray(4096); val n = f.inputStream().use { it.readNBytes(b, 0, b.size) }; if (n < 4) return null
        val s = String(b, 0, n, Charsets.ISO_8859_1)
        fun at(i: Int, x: String) = s.startsWith(x, i)
        return when {
            at(0, "PK\u0003\u0004") || at(0, "PK\u0005\u0006") -> packed(f)
            at(0, "%PDF-") -> "pdf"
            at(0, "\u0089PNG") -> "png"; at(0, "\u00FF\u00D8\u00FF") -> "jpg"; at(0, "GIF8") -> "gif"
            at(0, "RIFF") -> when { at(8, "WEBP") -> "webp"; at(8, "WAVE") -> "wav"; at(8, "AVI ") -> "avi"; else -> null }
            at(4, "ftyp") -> when { at(8, "qt") -> "mov"; at(8, "M4A") -> "m4a"; at(8, "avif") -> "avif"; at(8, "hei") || at(8, "mif1") -> "heic"; else -> "mp4" }
            at(0, "\u001A\u0045\u00DF\u00A3") -> if ("webm" in s.take(64)) "webm" else "mkv"
            at(0, "ID3") -> "mp3"; at(0, "OggS") -> "ogg"; at(0, "fLaC") -> "flac"
            at(0, "7z\u00BC\u00AF\u0027\u001C") -> "7z"; at(0, "Rar!") -> "rar"; at(0, "ALZ\u0001") -> "alz"; at(0, "EGGA") -> "egg"; at(0, "\u001F\u008B") -> "gz"; at(0, "MZ") -> "exe"
            at(0, "\u00D0\u00CF\u0011\u00E0") -> office(f)
            s.trimStart('\u00EF', '\u00BB', '\u00BF', ' ', '\r', '\n', '\t').take(14).lowercase().let { it.startsWith("<!doctype html") || it.startsWith("<html") } -> "html"
            else -> null
        }
    }

    /** zip으로 묶인 것들. 앱(apk)과 오피스 문서도 속은 zip이에요. */
    private fun packed(f: File): String = runCatching { ZipFile(f).use { z ->
        fun has(name: String) = z.getEntry(name) != null
        val kind = z.getEntry("mimetype")?.let { e -> z.getInputStream(e).use { String(it.readNBytes(80)) } }.orEmpty()
        when {
            has("AndroidManifest.xml") -> "apk"
            has("word/document.xml") -> "docx"; has("xl/workbook.xml") || has("xl/workbook.bin") -> "xlsx"; has("ppt/presentation.xml") -> "pptx"
            "hwp" in kind || has("Contents/content.hpf") -> "hwpx"; "epub" in kind -> "epub"
            else -> "zip"
        }
    } }.getOrDefault("zip")

    /** 옛 한글과 오피스 문서. 안에 든 칸의 이름으로 가려요. */
    private fun office(f: File): String? = runCatching { RandomAccessFile(f, "r").use { r ->
        fun int(p: Long): Long { r.seek(p); return Integer.reverseBytes(r.readInt()).toLong() }
        r.seek(30); val size = 1L shl java.lang.Short.reverseBytes(r.readShort()).toInt()
        r.seek((int(48) + 1) * size); val b = ByteArray(4096); val n = r.read(b)
        val s = String(b, 0, n.coerceAtLeast(0), Charsets.UTF_16LE)
        when { "BodyText" in s || "HwpSummary" in s -> "hwp"; "WordDocument" in s -> "doc"; "Workbook" in s -> "xls"; "PowerPoint" in s -> "ppt"; else -> null }
    } }.getOrNull()
}
