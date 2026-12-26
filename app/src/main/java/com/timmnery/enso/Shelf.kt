package com.timmnery.enso

import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream
import java.net.URI
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.DownloadAction
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request

/** 도구가 만든 파일을 폰의 다운로드 폴더에 넣고, 라이브러리의 다운로드 목록에도 보여줘요. */
class Shelf(private val core: Core) {
    class Work(val name: String, val part: Float, val job: Job)
    /** 받는 중인 스트리밍 동영상. */
    val works = MutableStateFlow<List<Work>>(emptyList())

    fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
    fun clean(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), " ").trim().take(80).ifBlank { L("파일") }

    /** [write]가 내용을 다 쓰면 파일이 보이게 돼요. 도중에 실패하면 흔적을 남기지 않아요. */
    suspend fun save(name: String, type: String, from: String, private: Boolean, write: suspend (OutputStream) -> Unit): DownloadState = withContext(Dispatchers.IO) {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        var final = name; var size = 0L; var at = dir.path
        val put = core.downloadFiles.put(name, type, write)
        if (put != null) { at = put.first; final = put.second; size = put.third }
        else if (Build.VERSION.SDK_INT >= 29) {
            val r = core.app.contentResolver
            val row = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, type); put(MediaStore.MediaColumns.IS_PENDING, 1) }) ?: error(L("저장할 곳이 없어요"))
            try { r.openOutputStream(row, "w")!!.buffered(1 shl 16).use { write(it) } } catch (e: Throwable) { r.delete(row, null, null); throw e }
            r.update(row, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            r.query(row, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) { final = it.getString(0); size = it.getLong(1) } }
        } else {
            dir.mkdirs(); var file = File(dir, name); var n = 1
            while (file.exists()) file = File(dir, name.substringBeforeLast('.') + "(${n++})." + name.substringAfterLast('.'))
            try { file.outputStream().buffered(1 shl 16).use { write(it) } } catch (e: Throwable) { file.delete(); throw e }
            final = file.name; size = file.length()
        }
        DownloadState(url = from, fileName = final, contentType = type, contentLength = size, currentBytesCopied = size, status = DownloadState.Status.COMPLETED, directoryPath = at, private = private)
            .also { core.store.dispatch(DownloadAction.AddDownloadAction(it)) }
    }

    /** 페이지에서 보던 것과 같은 조건(쿠키, 어디서 왔는지)으로 받아요. */
    fun request(url: String, page: String?, private: Boolean) = Request(url, headers = MutableHeaders().apply { if (page != null) set("Referer", page) }, private = private)

    suspend fun bytes(url: String, page: String?, private: Boolean): Pair<ByteArray, String?> = withContext(Dispatchers.IO) {
        core.client.fetch(request(url, page, private)).use { r -> check(r.status in 200..299) { "HTTP ${r.status}" }; r.body.useStream { it.readBytes() } to r.headers["Content-Type"]?.substringBefore(';')?.trim() }
    }

    suspend fun picture(url: String, page: String?, private: Boolean) {
        val (data, type) = bytes(url, page, private); val kind = type?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
        val end = ending(kind)
        val name = clean(java.net.URLDecoder.decode(url.substringBefore('?').substringAfterLast('/').ifBlank { stamp() }, "UTF-8").substringBeforeLast('.'))
        save("$name.$end", kind, url, private) { it.write(data) }
    }

    /** 이미지를 파일 하나로 묶어요. 받지 못한 것은 건너뛰고 넣은 장수를 돌려줘요. */
    suspend fun zip(urls: List<String>, title: String, page: String?, private: Boolean): Int {
        var n = 0
        save(clean(title.ifBlank { L("이미지") }).take(50) + " ${stamp()}.zip", "application/zip", page.orEmpty(), private) { out ->
            val z = java.util.zip.ZipOutputStream(out)
            urls.forEach { u -> runCatching { bytes(u, page, private) }.onSuccess { (data, type) -> z.putNextEntry(java.util.zip.ZipEntry("%03d.%s".format(++n, ending(type)))); z.write(data); z.closeEntry() }.onFailure { Log.w(it) } }
            check(n > 0) { "no images" }; z.finish()
        }
        return n
    }
    private fun ending(type: String?) = when (type) { "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; "image/avif" -> "avif"; "image/svg+xml" -> "svg"; else -> "jpg" }

    // ---- 스트리밍 동영상(HLS) ----

    private class Part(val url: String, val key: String?, val iv: ByteArray?, val range: String?)
    private fun attrs(line: String) = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim('"') }

    /** 조각난 동영상을 이어 붙여 한 파일로 저장해요. 암호가 걸린(DRM) 영상과 생방송은 받지 않아요. */
    fun stream(url: String, title: String, page: String?, private: Boolean) {
        val name = clean(title)
        lateinit var job: Job
        fun show(part: Float) = works.update { all -> all.filter { it.job !== job } + Work(name, part, job) }
        job = core.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            show(0f)
            try {
                val (list, at) = playlist(url, page, private)
                val lines = list.lines().map { it.trim() }
                if (lines.none { it.startsWith("#EXT-X-ENDLIST") }) throw Refuse(L("생방송은 저장할 수 없어요"))
                var key: String? = null; var iv: ByteArray? = null; var map: String? = null; var range: String? = null; var end = 0L
                var seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE") }?.substringAfter(':')?.toLongOrNull() ?: 0
                val parts = mutableListOf<Part>()
                fun full(x: String) = URI(at).resolve(x).toString()
                fun span(x: String): String { val n = x.substringBefore('@').toLong(); val from = x.substringAfter('@', "").toLongOrNull() ?: end; end = from + n; return "bytes=$from-${end - 1}" }
                for (l in lines) when {
                    l.startsWith("#EXT-X-KEY") -> { val a = attrs(l); when (a["METHOD"]) { "NONE" -> { key = null; iv = null }; "AES-128" -> { key = full(a["URI"]!!); iv = a["IV"]?.removePrefix("0x")?.removePrefix("0X")?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray() }; else -> throw Refuse(L("보호된 영상이라 저장할 수 없어요")) } }
                    l.startsWith("#EXT-X-MAP") -> { val a = attrs(l); map = full(a["URI"]!!); parts += Part(map!!, null, null, a["BYTERANGE"]?.let(::span)) }
                    l.startsWith("#EXT-X-BYTERANGE") -> range = span(l.substringAfter(':'))
                    l.isNotEmpty() && !l.startsWith("#") -> {
                        parts += Part(full(l), key, key?.let { iv ?: java.nio.ByteBuffer.allocate(16).putLong(0).putLong(seq).array() }, range); range = null; seq++
                    }
                }
                if (parts.isEmpty()) throw Refuse(L("받을 내용이 없어요"))
                val keys = mutableMapOf<String, ByteArray>()
                val saved = save(if (map != null) "$name.mp4" else "$name.ts", if (map != null) "video/mp4" else "video/mp2t", url, private) { out ->
                    parts.forEachIndexed { i, p ->
                        job.ensureActive()
                        var data = piece(p, page, private)
                        if (p.key != null) data = Cipher.getInstance("AES/CBC/PKCS5Padding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.getOrPut(p.key) { bytes(p.key, page, private).first }, "AES"), IvParameterSpec(p.iv)); doFinal(data) }
                        out.write(data); show((i + 1f) / parts.size)
                    }
                }
                core.browser.note(L("{0} 저장했어요", saved.fileName))
            } catch (e: CancellationException) { throw e } catch (e: Refuse) { core.browser.note(e.message!!) } catch (e: Throwable) { Log.w(e); core.browser.note(L("동영상을 받지 못했어요")) } finally { works.update { all -> all.filter { it.job !== job } }; if (works.value.isEmpty()) core.app.stopService(keep) }
        }
        runCatching { androidx.core.content.ContextCompat.startForegroundService(core.app, keep) }.onFailure { Log.w(it) }
        job.start()
    }

    private val keep by lazy { android.content.Intent(core.app, KeepService::class.java) }
    private class Refuse(text: String) : Exception(text)

    private suspend fun piece(p: Part, page: String?, private: Boolean): ByteArray = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        repeat(3) {
            runCatching {
                val r = request(p.url, page, private); if (p.range != null) (r.headers as MutableHeaders).set("Range", p.range)
                core.client.fetch(r).use { a -> check(a.status in 200..299) { "HTTP ${a.status}" }; a.body.useStream { it.readBytes() } }
            }.onSuccess { return@withContext it }.onFailure { last = it }
        }
        throw last!!
    }

    /** 화질이 여러 개면 가장 좋은 것을 골라요. */
    private suspend fun playlist(url: String, page: String?, private: Boolean, deep: Int = 0): Pair<String, String> {
        val text = bytes(url, page, private).first.decodeToString(); check(text.startsWith("#EXTM3U")) { "not a playlist" }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val best = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }.maxByOrNull { attrs(lines[it])["BANDWIDTH"]?.toLongOrNull() ?: 0 } ?: return text to url
        check(deep < 3)
        val audio = attrs(lines[best])["AUDIO"]
        if (audio != null && lines.any { it.startsWith("#EXT-X-MEDIA") && attrs(it).let { a -> a["TYPE"] == "AUDIO" && a["GROUP-ID"] == audio && a["URI"] != null } }) throw Refuse(L("소리와 화면이 따로인 영상이라 저장할 수 없어요"))
        return playlist(URI(url).resolve(lines.drop(best + 1).first { !it.startsWith("#") }).toString(), page, private, deep + 1)
    }
}
