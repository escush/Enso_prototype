package com.timmnery.enso

import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.timmnery.enso.core.Part
import com.timmnery.enso.core.Reels
import com.timmnery.enso.core.Refused
import com.timmnery.enso.core.Take
import com.timmnery.enso.core.Track
import com.timmnery.enso.core.Why
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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

    /** TV가 달라는 것을 폰이 대신 받아서 흘려줘요. */
    fun pass(url: String, range: String?, page: String?, private: Boolean, use: (com.timmnery.enso.core.Relay.Got) -> Unit) {
        val r = request(url, page, private); if (range != null) (r.headers as MutableHeaders).set("Range", range)
        core.client.fetch(r).use { a -> val heads = listOf("content-type", "content-length", "content-range", "accept-ranges").mapNotNull { k -> a.headers[k]?.let { k to it } }.toMap()
            // 엔진이 압축을 풀어 주는 글(재생 목록)은 길이가 달라질 수 있어서 길이를 알려 주지 않아요.
            a.body.useStream { use(com.timmnery.enso.core.Relay.Got(a.status, if (a.headers["content-encoding"] != null) heads - "content-length" else heads, it)) }
        }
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

    // ---- 스트리밍 동영상(HLS, DASH) ----

    /** 고를 수 있는 화질들. 재생 목록 하나뿐이면 그것만 돌려줘요. */
    suspend fun takes(f: Film, page: String?, private: Boolean): List<Take> {
        val text = bytes(f.url, page, private).first.decodeToString()
        return if (f.dash) Reels.dash(text, f.url) else Reels.master(text, f.url) ?: listOf(Take(0, 0, f.url))
    }
    /** 다른 목록 안에 들어 있는 화질별 목록과 조각 파일은 빼요. 같은 영상이 여러 줄로 보이지 않게요. */
    suspend fun tidy(all: List<Film>, page: String?, private: Boolean): List<Film> {
        suspend fun text(f: Film) = bytes(f.url, page, private).first.decodeToString()
        val inner = all.filter { it.stream }.take(8).flatMap { f -> runCatching { Reels.master(text(f), f.url) }.getOrNull().orEmpty().flatMap { listOfNotNull(it.list, it.talk) } }.toSet() +
            all.filter { it.dash }.take(4).flatMap { f -> runCatching { Reels.files(text(f), f.url) }.getOrNull().orEmpty() }
        return all.filter { it.url !in inner }
    }
    private suspend fun track(url: String, page: String?, private: Boolean, live: Boolean = false, deep: Int = 0): Track {
        val text = bytes(url, page, private).first.decodeToString()
        val inner = Reels.master(text, url)?.firstOrNull()?.list?.takeIf { deep < 3 } ?: return Reels.media(text, url, live)
        return track(inner, page, private, live, deep + 1)
    }
    suspend fun track(t: Take, page: String?, private: Boolean, live: Boolean = false): Pair<Track, Track?> = t.video?.let { it to t.sound } ?: (track(t.list!!, page, private, live) to t.talk?.let { track(it, page, private, live) })

    fun why(e: Refused) = when (e.why) { Why.LIVE -> L("생방송은 저장할 수 없어요"); Why.LOCKED -> L("보호된 영상이라 저장할 수 없어요"); Why.EMPTY -> L("받을 내용이 없어요"); Why.STRANGE -> L("이 영상은 저장할 수 없는 형식이에요") }

    /** 조각난 동영상을 이어 붙여 한 파일로 저장해요. 소리가 따로 있으면 합치고, 되도록 mp4로 담아요. 암호가 걸린(DRM) 영상과 생방송은 받지 않아요. */
    fun stream(take: Take, from: String, title: String, page: String?, private: Boolean) {
        val name = clean(title)
        lateinit var job: Job
        fun show(part: Float) = works.update { all -> all.filter { it.job !== job } + Work(name, part, job) }
        val room = File(core.app.cacheDir, "film/${System.nanoTime()}")
        job = core.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            show(0f)
            try {
                val (video, sound) = track(take, page, private); val all = video.parts.size + (sound?.parts?.size ?: 0); var done = 0
                withContext(Dispatchers.IO) { room.mkdirs() }
                suspend fun pull(t: Track, name: String): File = File(room, name).also { f -> f.outputStream().buffered(1 shl 16).use { o -> pull(t, page, private, { p -> show((done + p) / all * .97f) }) { o.write(it); if (t.parts.size > 1) done++ } }; if (t.parts.size == 1) done++ }
                val v = pull(video, "v"); val a = sound?.let { pull(it, "a") }
                // 소리가 따로거나 옛 형식(ts)이면 mp4로 옮겨 담아요. 화질은 그대로예요.
                val out = if (a != null || video.kind == "ts") withContext(Dispatchers.IO) { runCatching { val web = video.kind == "webm"; File(room, "o").also { Mux.join(listOfNotNull(v, a), it, web) { ensureActive() } } to if (web) "webm" else "mp4" }.onFailure { if (it is CancellationException) throw it; Log.w(it); File(room, "o").delete() }.getOrNull() } else v to video.kind
                if (out == null && a != null) throw Refused(Why.STRANGE)
                val (file, end) = out ?: (v to "ts"); if (file !== v) { v.delete(); a?.delete() }
                val saved = save("$name.$end", when (end) { "ts" -> "video/mp2t"; "webm" -> "video/webm"; "aac" -> "audio/aac"; else -> "video/mp4" }, from, private) { o -> file.inputStream().use { it.copyTo(o, 1 shl 16) } }
                core.browser.note(L("{0} 저장했어요", saved.fileName))
            } catch (e: CancellationException) { throw e } catch (e: Refused) { core.browser.note(why(e)) } catch (e: Throwable) { Log.w(e); core.browser.note(if (core.app.cacheDir.usableSpace < 200_000_000) L("폰에 남은 자리가 모자라요") else L("동영상을 받지 못했어요")) }
            finally { room.deleteRecursively(); works.update { all -> all.filter { it.job !== job } }; if (works.value.isEmpty()) core.app.stopService(keep) }
        }
        runCatching { androidx.core.content.ContextCompat.startForegroundService(core.app, keep) }.onFailure { Log.w(it) }
        job.start()
    }
    private val keep by lazy { android.content.Intent(core.app, KeepService::class.java) }

    /** 조각을 순서대로 넘겨줘요. 네 개씩 미리 받아서 빨라요. 파일 하나로 된 영상은 흘려받아요. */
    suspend fun pull(t: Track, page: String?, private: Boolean, some: (Float) -> Unit = {}, put: (ByteArray) -> Unit) = withContext(Dispatchers.IO) {
        val keys = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
        val only = t.parts.singleOrNull()
        if (only != null && only.key == null) return@withContext core.client.fetch(request(only.url, page, private)).use { r ->
            check(r.status in 200..299) { "HTTP ${r.status}" }; val whole = r.headers["Content-Length"]?.toLongOrNull() ?: 0; var n = 0L
            r.body.useStream { i -> val b = ByteArray(1 shl 18); while (true) { val k = i.read(b); if (k < 0) break; ensureActive(); put(b.copyOf(k)); n += k; if (whole > 0) some(n.toFloat() / whole) } }
        }
        val ahead = ArrayDeque<kotlinx.coroutines.Deferred<ByteArray>>(); val left = t.parts.iterator()
        while (true) {
            while (ahead.size < 4 && left.hasNext()) { val p = left.next(); ahead += async { piece(p, keys, page, private) } }
            put((ahead.removeFirstOrNull() ?: break).await()); some(0f)
        }
    }
    private suspend fun piece(p: Part, keys: MutableMap<String, ByteArray>, page: String?, private: Boolean): ByteArray {
        var last: Throwable? = null
        repeat(3) { n ->
            if (n > 0) kotlinx.coroutines.delay(600L * n)
            runCatching {
                val r = request(p.url, page, private); if (p.range != null) (r.headers as MutableHeaders).set("Range", p.range!!)
                val data = core.client.fetch(r).use { a -> check(a.status in 200..299) { "HTTP ${a.status}" }; a.body.useStream { it.readBytes() } }
                val k = p.key ?: return data
                val key = keys[k] ?: bytes(k, page, private).first.also { keys[k] = it }
                return Cipher.getInstance("AES/CBC/PKCS5Padding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(p.iv)); doFinal(data) }
            }.onFailure { if (it is CancellationException) throw it; last = it }
        }
        throw last!!
    }
}
