package com.timmnery.enso

import com.timmnery.enso.core.Filters
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import mozilla.components.ExperimentalAndroidComponentsApi
import mozilla.components.concept.engine.preferences.Branch
import org.json.JSONArray
import org.json.JSONObject

/** 광고 차단을 어떻게 할지. */
@Serializable data class Ads(
    /** true면 uBlock Origin, false면 앱에 들어 있는 가벼운 차단. null은 고르기 전에 쓰던 사람이에요. */
    val strong: Boolean? = null,
    /** 쓰는 필터 목록. null이면 폰 언어에 맞는 기본값이에요. */
    val lists: Set<String>? = null,
    /** 직접 넣은 필터 목록: 주소와 이름. */
    val own: Map<String, String> = emptyMap(),
)

/** 고를 수 있는 필터 목록. 앞 주소에서 못 받으면 뒤 주소에서 받아요. */
class Source(val id: String, val name: String, val about: String, val urls: List<String>)

val SOURCES = listOf(
    Source("ads", L("광고"), "EasyList", listOf("https://easylist.to/easylist/easylist.txt", "https://raw.githubusercontent.com/uBlockOrigin/uAssetsCDN/main/thirdparties/easylist.txt")),
    Source("track", L("추적"), "EasyPrivacy", listOf("https://easylist.to/easylist/easyprivacy.txt", "https://raw.githubusercontent.com/uBlockOrigin/uAssetsCDN/main/thirdparties/easyprivacy.txt")),
    Source("ko", L("한국 사이트"), "filterslists-KO", listOf("https://cdn.jsdelivr.net/npm/@filteringdev/filterslists-ko@latest/dist/filterslist-uBlockOrigin-classic.txt", "https://unpkg.com/@filteringdev/filterslists-ko@latest/dist/filterslist-uBlockOrigin-classic.txt")),
    Source("cookie", L("쿠키 동의 창"), "EasyList Cookie", listOf("https://secure.fanboy.co.nz/fanboy-cookiemonster_ubo.txt", "https://raw.githubusercontent.com/uBlockOrigin/uAssetsCDN/main/thirdparties/easylist-cookies.txt")),
)

/**
 * 앱에 들어 있는 가벼운 광고 차단.
 * 필터 목록을 받아 두면 광고 요청은 엔진이 바로 막고, 남은 빈자리는 앱 안의 작은 확장이 지워요.
 * 확장을 따로 띄우지 않아서 빠르고 메모리를 적게 써요.
 */
class Sieve(private val core: Core) {
    data class Now(val busy: Boolean = false, val failed: Boolean = false, val at: Long = 0, val rules: Int = 0)
    val now = MutableStateFlow(Now())
    private val dir = File(core.app.filesDir, "filters")
    private val net = File(dir, "net.txt"); private val veil = File(dir, "veil.json"); private val made = File(dir, "made")
    private val one = Mutex(); private var job: Job? = null
    /** 엔진의 차단 기능은 첫 요청이 나갈 때 깨어나요. 그전에 켜면 목록을 읽지 않아요. */
    private var awake = false; private var ready = false; private var turn = false
    private var free = emptyList<String>()

    private val ads get() = core.local.value.ads
    val on get() = core.local.value.light

    fun chosen(ads: Ads = this.ads): Set<String> = ads.lists ?: (setOf("ads", "track") + if (java.util.Locale.getDefault().language == "ko") setOf("ko") else emptySet())
    private fun sources(): List<Source> = SOURCES.filter { it.id in chosen() } + ads.own.map { (url, name) -> own(url, name) }
    private fun own(url: String, name: String = "") = Source("own-" + MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(8).joinToString("") { "%02x".format(it) }, name, url, listOf(url))
    private fun file(s: Source) = File(dir, "${s.id}.txt")

    fun start() {
        core.scope.launch { core.local.map { it.light to it.ads }.distinctUntilChanged().collect { work() } }
        core.scope.launch { delay(12_000); wake() }
    }

    /** 앱 안의 작은 확장이 첫 요청을 보낸 뒤에 불러요. */
    fun wake() { if (awake) return; awake = true; if (ready) load() }

    /** 목록을 지금 다시 받아요. */
    fun refresh() = work(true)

    private fun work(all: Boolean = false) {
        job?.cancel()
        job = core.scope.launch { one.withLock {
            if (!on) { if (ready) { ready = false; engine(false); push() }; now.value = Now(); return@withLock }
            val use = sources(); val want = use.joinToString(",") { it.id }
            val last = withContext(Dispatchers.IO) { if (net.exists() && veil.exists() && made.exists()) made.readLines().firstOrNull() else null }; var good = last == want
            // 지난번에 만들어 둔 것을 먼저 켜고, 바뀌었거나 오래된 것은 그 뒤에 고쳐요.
            if (last != null && !ready) go(); if (good) tell()
            val old = withContext(Dispatchers.IO) { use.filter { s -> file(s).let { all || !it.exists() || System.currentTimeMillis() - it.lastModified() > 4 * 86_400_000L } } }
            var fresh = false; var failed = false
            if (old.isNotEmpty()) {
                now.value = now.value.copy(busy = true, failed = false)
                if (good && !all) delay(8_000)
                val got = coroutineScope { old.map { s -> async(Dispatchers.IO) { fetch(s) } }.awaitAll() }
                fresh = got.any { it }; failed = withContext(Dispatchers.IO) { use.any { !file(it).exists() } } || all && got.any { !it }
            }
            if (fresh || !good) { good = withContext(quiet) { build(use, want) }; if (good) { tell(); go() } else if (ready) { ready = false; engine(false); push() } }
            now.value = now.value.copy(busy = false, failed = failed)
        } }
    }

    /** 규칙 정리는 급하지 않아서, 화면을 그리는 일에 양보하는 자리에서 해요. */
    private val quiet = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(5); r.run() }, "sieve") }.asCoroutineDispatcher()

    private fun build(use: List<Source>, want: String): Boolean {
        mark("build"); val have = use.map(::file).filter { it.exists() }; if (have.isEmpty()) return false
        val open = have.map { it.bufferedReader() }
        val f = try { put(net) { out -> Filters.read(open.map { it.lineSequence() }) { out.write(it); out.write("\n") } } } finally { open.forEach { it.close() } }
        put(veil) { it.write(f.veil().toString()) }
        put(made) { it.write(want + "\n" + (f.net + f.wide.size + f.some.size + f.hosts.values.sumOf { x -> x.size })) }
        dir.listFiles()?.forEach { x -> if (x.name.startsWith("own-") && use.none { file(it) == x }) x.delete() }
        mark("built"); return true
    }
    /** 다 쓴 다음에 한 번에 바꿔 놔요. 쓰다가 꺼져도 앞의 것이 남아요. */
    private fun <T> put(to: File, write: (java.io.Writer) -> T): T { dir.mkdirs(); val t = File(dir, to.name + ".new"); val r = t.bufferedWriter().use(write); move(t, to); return r }
    private fun move(from: File, to: File) { if (!from.renameTo(to)) { from.copyTo(to, true); from.delete() } }

    private suspend fun tell() { val (at, rules) = withContext(Dispatchers.IO) { (sources().map(::file).filter { it.exists() }.minOfOrNull { it.lastModified() } ?: 0L) to (made.readLines().getOrNull(1)?.toIntOrNull() ?: 0) }; now.value = now.value.copy(at = at, rules = rules) }

    // ---- 받기 ----

    private fun fetch(s: Source): Boolean {
        for (url in s.urls) try { if (get(url, file(s))) return true } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(e) }
        return false
    }

    /** 필터 목록 대신 안내 페이지나 오류 글이 온 것은 쓰지 않아요. */
    private fun filters(f: File): Boolean = f.bufferedReader().useLines { all ->
        var n = 0; val head = all.take(3_000).toList(); if (head.firstOrNull { it.isNotBlank() }?.trimStart()?.startsWith("<") != false) return@useLines false
        val r = Filters.read(listOf(head.asSequence())) { n++ }; n + r.wide.size + r.some.size + r.hosts.size > 0
    }

    private fun get(first: String, to: File): Boolean {
        var url = first
        repeat(6) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                if (c is javax.net.ssl.HttpsURLConnection) com.timmnery.enso.core.UrlHttp.sockets?.let { c.sslSocketFactory = it }
                c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false; c.setRequestProperty("Accept-Encoding", "gzip")
                val code = c.responseCode
                if (code in 300..399) { url = URL(URL(url), c.getHeaderField("Location") ?: error("no location")).toString(); require(url.startsWith("https://")); return@repeat }
                if (code != 200) error("filters $code")
                dir.mkdirs(); val t = File(dir, to.name + ".get"); val raw = c.inputStream
                (if (c.contentEncoding == "gzip") GZIPInputStream(raw) else raw).use { i -> t.outputStream().use { o -> val b = ByteArray(65_536); var all = 0; while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); all += n; if (all > 20_000_000) error("too big") } } }
                if (!filters(t)) { t.delete(); return false }
                move(t, to); return true
            } finally { c.disconnect() }
        }
        error("too many redirects")
    }

    /** 주소로 필터 목록을 넣어요. 필터 목록이 아니면 false. */
    suspend fun add(url: String): Boolean {
        val name = withContext(Dispatchers.IO) { try { val f = file(own(url)); if (get(url, f)) f.useLines { all -> all.take(40).firstNotNullOfOrNull { TITLE.find(it) } }?.groupValues?.get(1)?.trim()?.take(60) ?: host(url) else null } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(e); null } } ?: return false
        core.browser.set { it.copy(ads = it.ads.copy(own = it.ads.own + (url to name))) }
        return true
    }

    // ---- 켜기 ----

    private fun mark(what: String) { if (BuildConfig.TEST) android.util.Log.i("ensoS", what) }
    private fun go() { mark("go"); ready = true; engine(true); if (awake) load(); push() }

    /** 값을 저장해 두지 않아서, 앱을 켤 때마다 이 앱이 정한 대로 시작해요. */
    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun engine(on: Boolean) = core.engine.setBrowserPref(PREF + "enabled", on, Branch.DEFAULT, {}, { Log.w(it) })
    /** 같은 주소를 다시 넣으면 엔진이 읽지 않아서, 끝에 빈칸을 붙였다 뗐다 해요. */
    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun load() { turn = !turn; core.engine.setBrowserPref(PREF + "test_list_urls", android.net.Uri.fromFile(net).toString() + if (turn) "" else "|", Branch.DEFAULT, {}, { Log.w(it) }) }

    /** 빈자리를 지울 규칙을 앱 안의 작은 확장에 건네요. */
    fun push() { core.scope.launch {
        val data = if (ready) withContext(Dispatchers.IO) { runCatching { veil.readText() }.getOrNull() } else null
        mark("push"); core.boosts.post(JSONObject().put("type", "veil").put("on", data != null).put("data", data.orEmpty()).put("free", JSONArray(free))); mark("pushed")
        if (data != null) spare {}
    } }

    /** 차단을 끈 사이트를 확장에도 알려요. */
    fun spare(done: () -> Unit) = core.guard.tracking.fetchExceptions { all ->
        val next = all.map { host(it.url) }.filter { it.isNotEmpty() }
        if (next != free) { free = next; core.boosts.post(JSONObject().put("type", "free").put("free", JSONArray(free))) }
        done()
    }

    private companion object { const val PREF = "privacy.trackingprotection.content.protection."; val TITLE = Regex("""^!\s*Title:\s*(.+)$""") }
}
