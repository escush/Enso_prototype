package com.timmnery.enso

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

class Picture(val url: String, val w: Int, val h: Int)
class Film(val url: String, val type: String, val size: Long, val length: Double, val audio: Boolean) {
    val stream get() = "mpegurl" in type.lowercase() || url.substringBefore('?').lowercase().endsWith(".m3u8")
    val dash get() = "dash" in type.lowercase() || url.substringBefore('?').lowercase().endsWith(".mpd")
}
/** [src]는 영상 파일의 주소예요. 조각내어 트는 영상이면 비어 있어요. [texts]는 자막의 이름과 켜져 있는지. */
class Playing(val playing: Boolean, val rate: Float, val loop: Boolean, val at: Double, val length: Double, val live: Boolean = false, val wait: Boolean = false, val src: String = "", val texts: List<Pair<String, Boolean>> = emptyList())
class Script(val lang: String, val from: Int, val text: List<String>)
/** 페이지 안에서 영상이 있는 자리. [tab]은 확장이 부르는 탭 번호, [wide]는 화면의 폭이 페이지에서 몇 칸인지. [at]은 페이지 위에 작은 창으로 띄워 뒀던 구석이에요. */
data class Seen(val tab: Int, val x: Float, val y: Float, val w: Float, val h: Float, val wide: Float, val playing: Boolean, val at: Pair<Float, Float>? = null)

/** 지금 보는 페이지에 일을 시키고 답을 받아요. 페이지 쪽 코드는 assets/extensions/enso에 있어요. */
class Page(private val core: Core) {
    private val next = AtomicInteger(1)
    private val waits = ConcurrentHashMap<Int, (Any?) -> Unit>()
    private val pieces = ConcurrentHashMap<Int, Array<String?>>()

    /** 페이지에서 온 답. */
    fun got(o: JSONObject) {
        val id = o.optInt("id")
        if (o.optString("type") == "part") {
            val all = pieces.getOrPut(id) { arrayOfNulls(o.getInt("all")) }; all[o.getInt("at")] = o.getString("data")
            if (all.all { it != null }) { pieces.remove(id); waits[id]?.invoke(all.joinToString("")) }
        } else waits[id]?.invoke(o.opt("data"))
    }

    private fun send(id: Int, cmd: String, args: Map<String, Any?>) = core.boosts.post(JSONObject(args).put("type", "do").put("id", id).put("cmd", cmd))
    fun tell(cmd: String, vararg args: Pair<String, Any?>) { send(0, cmd, args.toMap()) }

    /** 가장 먼저 온 답 하나. */
    private suspend fun ask(cmd: String, ms: Long, vararg args: Pair<String, Any?>): Any? {
        val id = next.getAndIncrement(); val answer = CompletableDeferred<Any?>()
        waits[id] = { answer.complete(it) }
        return try { if (send(id, cmd, args.toMap())) withTimeoutOrNull(ms) { answer.await() } else null } finally { waits.remove(id); pieces.remove(id) }
    }

    /** 앱을 막 켰을 때는 엔진이 페이지 도구를 늦게 깨워요(길어야 20초쯤). 그때까지 기다렸다가 물어봐요. */
    suspend fun awake(): Boolean = core.boosts.link(25_000 * SLOW)

    /** 페이지 안의 여러 프레임이 따로 보내는 답을 모아요. [first]에 맞는 첫 답이 오면 나머지를 [ms]만큼만 더 기다려요. 페이지가 무거우면 첫 답이 늦을 수 있어요. */
    private suspend fun gather(cmd: String, ms: Long, first: (Any) -> Boolean = { true }): List<Any> {
        val id = next.getAndIncrement(); val all = java.util.Collections.synchronizedList(mutableListOf<Any>())
        waits[id] = { if (it != null) all += it }
        return try { if (awake() && send(id, cmd, emptyMap())) withTimeoutOrNull(4_000) { while (synchronized(all) { all.none(first) }) delay(40) }; delay(ms); all.toList() } finally { waits.remove(id) }
    }

    /** 페이지가 스스로 연 창(유튜브의 댓글창 같은 것)이 있으면 닫고 true를 돌려줘요. 답이 늦으면 페이지도 닫지 않아요. */
    suspend fun shut(url: String): Boolean = ask("shut", 500, "url" to url, "until" to System.currentTimeMillis() + 450) == true

    /** 재생하는 영상의 자리. [first]면 소리 내며 재생하는 영상을 새로 찾고, 아니면 찾아 둔 영상을 봐요. */
    suspend fun film(url: String? = null, tab: Int? = null, first: Boolean = false): Seen? = (ask("mini", (if (first) 2500 else 900) * SLOW, "url" to url, "tab" to tab, "first" to first) as? JSONObject)?.let { o ->
        fun n(k: String) = o.optDouble(k, 0.0).toFloat()
        Seen(o.optInt("tab"), n("x"), n("y"), n("w"), n("h"), n("wide"), o.optBoolean("playing"), o.optJSONArray("at")?.let { a -> a.optDouble(0, 1.0).toFloat() to a.optDouble(1, 1.0).toFloat() }).takeIf { it.w > 0 && it.h > 0 && it.wide > 0 }
    }

    /** 고른 글을 번역하는 페이지에서 온 소식. */
    val words = kotlinx.coroutines.flow.MutableSharedFlow<JSONObject>(extraBufferCapacity = 32)
    fun ticket() = next.getAndIncrement()

    private fun JSONArray.each() = (0 until length()).mapNotNull { optJSONObject(it) }

    suspend fun pictures(): List<Picture> = gather("images", 500).filterIsInstance<JSONArray>().flatMap { it.each() }.map { Picture(it.getString("url"), it.optInt("w"), it.optInt("h")) }.distinctBy { it.url }

    suspend fun films(): List<Film> {
        val all = gather("videos", 400 * SLOW) { it is JSONObject && it.has("page") }.filterIsInstance<JSONObject>()
        val page = all.flatMap { it.optJSONArray("page")?.each().orEmpty() }
        val net = all.flatMap { it.optJSONArray("net")?.each().orEmpty() }.map { Film(it.getString("url"), it.optString("type"), it.optLong("size"), page.firstOrNull { p -> p.optString("url") == it.getString("url") }?.optDouble("length", 0.0) ?: 0.0, it.optString("type").startsWith("audio")) }
        val rest = page.filter { p -> net.none { it.url == p.getString("url") } }.map { Film(it.getString("url"), "", 0, it.optDouble("length", 0.0), it.optBoolean("audio")) }
        return (net + rest).distinctBy { it.url }.sortedWith(compareBy<Film> { it.audio }.thenByDescending { it.stream || it.dash }.thenByDescending { if (it.stream || it.dash) 0 else it.size })
    }

    /** 영상의 상태를 묻거나 바꿔요. [player]면 플레이어로 보는 영상만 답해요. */
    suspend fun media(op: String = "", value: Any? = null, player: Boolean = false): Playing? {
        // 페이지를 만지지 않고 앱의 재생 버튼부터 누르면 엔진이 자동 재생으로 보고 막아요. 사용자가 눌렀다고 먼저 알리고, 그 소식이 닿은 뒤에 시켜요.
        if (op == "toggle") { withContext(Dispatchers.Main) { press?.invoke() }; delay(60 * SLOW) }
        return (ask("media", 1200 * SLOW, "op" to op, "value" to value, "player" to player) as? JSONObject)?.let(::playing)
    }
    /** 지금 보는 페이지를 사용자가 만진 것으로 엔진에 알려요. 맨 앞에 있는 창이 정해 둬요. */
    var press: (() -> Unit)? = null
    private fun playing(it: JSONObject) =
        Playing(it.optBoolean("playing"), it.optDouble("rate", 1.0).toFloat(), it.optBoolean("loop"), it.optDouble("at", 0.0), it.optDouble("length", 0.0), it.optBoolean("live"), it.optBoolean("wait"), it.optString("src"),
            it.optJSONArray("texts")?.each().orEmpty().map { t -> t.optString("name") to t.optBoolean("on") })

    /** 페이지가 영상을 화면 가득 띄웠거나(비율) 내려놨어요(null). */
    var player: ((ratio: Float?, url: String) -> Unit)? = null

    suspend fun read(): Script? = (ask("read", 4000) as? JSONObject)?.let { o -> val t = o.getJSONArray("text"); Script(o.optString("lang"), o.optInt("from"), (0 until t.length()).map(t::getString)) }?.takeIf { it.text.isNotEmpty() }
    /** 열려 있는 [page]가 자기 로그인으로 받아 온 것: 상태, 마지막 주소, 내용. */
    suspend fun fetch(page: String, href: String, body: String?): Triple<Int, String, String>? = (ask("fetch", 15_000, "url" to page, "href" to href, "body" to body) as? String)?.let(::JSONObject)?.let { Triple(it.optInt("status"), it.optString("url"), it.optString("text")) }
    suspend fun insert(text: String): Boolean = ask("insert", 800, "text" to text) != null
    /** 주소를 넣고, 넣은 칸 수를 알려 줘요. [all]이면 커서가 없어도 페이지에서 주소 칸을 찾아요. */
    suspend fun address(a: mozilla.components.concept.storage.Address, all: Boolean): Int {
        val lines = a.streetAddress.lines().map { it.trim() }.filter { it.isNotEmpty() }; val tel = Wallet.phone(a.tel)
        val value = JSONObject().put("name", a.name).put("zip", a.postalCode).put("one", lines.firstOrNull().orEmpty()).put("two", lines.drop(1).joinToString(" ")).put("email", a.email)
            .put("tel", if (Wallet.parts(Wallet.digits(tel)) != null) Wallet.digits(tel) else a.tel).put("raw", a.tel).put("parts", JSONArray(Wallet.parts(Wallet.digits(tel)).orEmpty()))
        return (ask("address", 1200, "all" to all, "value" to value) as? JSONObject)?.optInt("count") ?: 0
    }
    /** 고른 로그인 정보를 넣고, 켜 뒀으면 로그인 버튼까지 눌러요. 그 양식을 찾은 페이지만 답해요. */
    suspend fun fill(form: Form, values: Map<Int, String>, secret: String?): Fills.Put? {
        val all = JSONArray(values.map { (n, v) -> JSONObject().put("n", n).put("value", v) })
        return (ask("fill", 1500, "tab" to form.tab, "doc" to form.doc, "values" to all, "secret" to secret, "go" to (core.local.value.safe.go && form.sure && !form.sign)) as? JSONObject)?.let { Fills.Put(it.optInt("left"), it.optBoolean("open")) }
    }
    /** 아이디를 넣고 넘어간 다음 화면에 비밀번호 칸이 나왔으면 넣어요. */
    suspend fun next(form: Form, secret: String): Boolean = (ask("next", 320, "tab" to form.tab, "origin" to form.origin, "secret" to secret, "go" to core.local.value.safe.go) as? JSONObject)?.optBoolean("ok") == true
    suspend fun sweep(): Int = (ask("sweep", 2500) as? JSONObject)?.optInt("count") ?: 0

    /** 그림과 모양까지 한 파일에 담은 웹페이지. 인터넷 없이도 다시 볼 수 있어요. */
    suspend fun whole(): String? = ask("page", 90_000) as? String

    /** 페이지 처음부터 끝까지를 한 장의 그림(JPEG)으로 만들어요. */
    suspend fun capture(): ByteArray? {
        val size = ask("size", 2000) as? JSONObject ?: return null
        val data = ask("capture", 60_000, "width" to size.getInt("width"), "height" to size.getInt("height"), "scale" to size.getDouble("scale"))
        return (data as? String)?.let { android.util.Base64.decode(it, android.util.Base64.DEFAULT) }
    }
}
