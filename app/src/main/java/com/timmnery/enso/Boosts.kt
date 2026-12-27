package com.timmnery.enso

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.engine.gecko.webextension.Ports
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.permission.SitePermissions
import org.json.JSONObject

/** 부스트: 사이트마다 색, 글꼴, 크기를 바꾸고 보기 싫은 부분을 날려요. 앱에 들어 있는 작은 확장이 페이지에 적용해요. */
class Boosts(private val core: Core) {
    private var port: Port? = null; private val linked = MutableStateFlow(false)
    /** 페이지 안의 도구와 이어질 때까지 기다려요. 앱을 막 켰을 때는 엔진이 도구를 조금 늦게 깨워요. */
    suspend fun link(ms: Long): Boolean = withTimeoutOrNull(ms) { linked.first { it } } == true
    /** 앱에 들어 있는 확장의 페이지 주소. */
    var base: String? = null; private set
    /** 날리기로 고르는 중인 사이트. */
    val zapping = MutableStateFlow<String?>(null)

    fun install() {
        core.engine.installBuiltInWebExtension(ID, "resource://android/assets/extensions/enso/",
            onSuccess = { ext -> base = ext.getMetadata()?.baseUrl; core.aside.ready(ext); ext.registerBackgroundMessageHandler("enso", handler) }, onError = { Log.w(it) })
        core.scope.launch { core.local.map { it.boosts }.distinctUntilChanged().collect { push() } }
        core.scope.launch { core.local.map { it.zooms to it.mine.page }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.blocks }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.mine.play }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.mine.wrap }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { listOf(it[Zen.pip], it.mine.player, it[Zen.glanceKey], it[Zen.seek]) }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.mine.scale }.distinctUntilChanged().drop(1).collect { scale() } }
        core.scope.launch { core.local.map { it.mine.auto }.distinctUntilChanged().drop(1).collect { still() } }
        core.scope.launch { core.fills.passkeys.drop(1).collect { push() } }
        core.scope.launch { combine(core.dusk, core.local.map { it.night.sites }.distinctUntilChanged(), dim) { on, sites, own -> on to sites + own }.distinctUntilChanged().collect { dusk = it; dusk() } }
        core.scope.launch { core.blocker.status.drop(1).collect { hold() } }
    }

    fun post(o: JSONObject): Boolean { val p = port ?: return false; p.postMessage(o); return true }

    private val handler = object : MessageHandler {
        override fun onPortConnected(port: Port) { this@Boosts.port = port; linked.value = true; core.blocker.ready(null); push(); scale(); still(); hold(); core.sieve.push(); core.aside.push(); dusk(); if (BuildConfig.TEST) android.util.Log.i("ensoS", "link") }
        // 확장이 도는 자리를 폰이 내렸다가 다시 켜면 통로도 새로 생겨요. 그 사이에 물어본 것은 새 통로가 이어질 때까지 기다려요.
        override fun onPortDisconnected(port: Port) { val now = this@Boosts.port; if (now != null && Ports.same(now, port)) { this@Boosts.port = null; linked.value = false }; if (BuildConfig.TEST) android.util.Log.i("ensoS", "cut linked=${linked.value}") }
        override fun onPortMessage(message: Any, port: Port) {
            val o = message as? JSONObject ?: return
            when (o.optString("type")) {
                "zapped" -> { val site = o.optString("site"); val sel = o.optString("selector"); if (site.isNotEmpty() && sel.isNotEmpty()) edit(site) { it.copy(zap = (it.zap + sel).distinct()) } }
                "zapEnd" -> zapping.value = null
                "awake" -> core.sieve.wake()
                "pipScale" -> o.optDouble("scale").takeIf { it in .1..10.0 }?.let { n -> core.browser.set { it.copy(mine = it.mine.copy(scale = n.toFloat())) } }
                "player" -> core.page.player?.invoke(if (o.optBoolean("on")) o.optDouble("ratio", 1.78).toFloat() else null, o.optString("url"))
                "done", "part" -> core.page.got(o)
                "words" -> core.page.words.tryEmit(o)
                "key" -> core.key?.invoke(o.optBoolean("used"))
                "glance" -> o.optString("url").takeIf { it.startsWith("http") }?.let { u -> core.scope.launch { if (core.browser.glance.value == null) core.browser.glance(u, core.browser.current) else core.browser.current?.let { core.sessions.loadUrl(u, core.browser.glance.value!!) } } }
                "seek" -> core.typed?.invoke(o.optString("text"))
                "login", "loginOff", "loginMoved", "loginTyped", "loginAway" -> core.fills.heard(o)
            }
        }
        override fun onMessage(message: Any, source: EngineSession?): Any? = null
    }

    fun edit(site: String, change: (Boost) -> Boost) = core.browser.set { it.copy(boosts = it.boosts + (site to change(it.boosts[site] ?: Boost()))) }
    fun remove(site: String) = core.browser.set { it.copy(boosts = it.boosts - site) }

    /** 비밀 탭에서 바꾼 크기는 어디에도 적지 않고 앱이 켜져 있는 동안만 기억해요. */
    private val secret = mutableMapOf<String, Int>()
    fun zoomed(site: String, private: Boolean) = private && site in secret || site in core.local.value.zooms
    fun zoom(site: String, private: Boolean): Int = secret[site]?.takeIf { private } ?: core.local.value.zooms[site] ?: core.local.value.mine.page
    /** [n]이 null이면 이 사이트도 모든 사이트의 크기를 따라요. */
    fun zoom(site: String, n: Int?, private: Boolean) {
        if (private && n != null) { secret[site] = n; push() } else { secret -= site; core.browser.set { it.copy(zooms = if (n == null) it.zooms - site else it.zooms + (site to n)) }; push() }
    }

    /** 어두운 페이지: 모든 사이트에 켰는지, 따로 정한 사이트. 비밀 탭에서 정한 것은 앱이 켜져 있는 동안만 기억해요. */
    private val dim = MutableStateFlow(emptyMap<String, Boolean>()); private var dusk = false to emptyMap<String, Boolean>()
    private fun dusk() { port?.postMessage(JSONObject().put("type", "night").put("on", dusk.first).put("sites", JSONObject(dusk.second))) }
    fun dark(site: String, all: Boolean = dusk.first): Boolean { val own = core.local.value.night.sites + dim.value; return generateSequence(site) { it.substringAfter('.', "").ifEmpty { null } }.firstNotNullOfOrNull(own::get) ?: all }
    fun dark(site: String, on: Boolean, private: Boolean) {
        if (private) { dim.value += site to on; return }
        dim.value -= site; core.browser.set { it.copy(night = it.night.copy(sites = it.night.sites - site)) }
        if (dark(site) != on) core.browser.set { it.copy(night = it.night.copy(sites = it.night.sites + (site to on))) }
    }

    fun zap(site: String, on: Boolean) {
        zapping.value = if (on) site else null
        port?.postMessage(JSONObject().put("type", if (on) "zapStart" else "zapStop").put("site", site))
    }

    private fun push() {
        val all = JSONObject()
        for ((site, b) in core.local.value.boosts) if (b.on) all.put(site, css(b))
        val page = core.local.value.mine.page; val zooms = JSONObject(); (core.local.value.zooms + secret).forEach { (site, n) -> zooms.put(site, n * 100.0 / page) }
        port?.postMessage(JSONObject().put("type", "boosts").put("all", all).put("zooms", zooms))
        val off = JSONObject(); for ((site, b) in core.local.value.blocks) off.put(site, JSONObject().put("js", b.js).put("img", b.img))
        port?.postMessage(JSONObject().put("type", "blocks").put("all", off))
        port?.postMessage(JSONObject().put("type", "keep").put("on", core.local.value.mine.play))
        port?.postMessage(JSONObject().put("type", "wrap").put("on", core.local.value.mine.wrap))
        port?.postMessage(JSONObject().put("type", "passkeys").put("on", core.fills.passkeys.value))
        val words = JSONObject().put("pip", L("PIP로 보기")).put("back", L("원래 자리로 되돌리기")).put("close", L("작은 창 닫기")).put("play", L("재생")).put("pause", L("멈추기")).put("size", L("크기 바꾸기")).put("here", L("작은 창으로 보는 중")).put("player", L("플레이어로 보기"))
            .put("ms", 3_500 * SLOW).put("tags", org.json.JSONArray(listOfNotNull("pip".takeIf { core.local.value[Zen.pip] }, "player".takeIf { core.local.value.mine.player })))
        port?.postMessage(JSONObject().put("type", "pip").put("on", core.local.value.let { it[Zen.pip] || it.mine.player }).put("words", words))
        port?.postMessage(JSONObject().put("type", "ways").put("glance", core.local.value[Zen.glanceKey]).put("seek", core.local.value[Zen.seek]))
    }

    /** 손으로 바꾼 작은 창의 크기를 페이지에도 알려요. */
    private fun scale() { port?.postMessage(JSONObject().put("type", "pipScale").put("scale", core.local.value.mine.scale.toDouble())) }

    /** 유튜브의 첫 화면에서 uBlock Origin이 준비되기를 기다릴지. 켜져 있는지 아직 모를 때는 기다리는 쪽으로 둬요. */
    private fun hold() { val s = core.blocker.status.value; if (s != Blocker.Status.UNKNOWN) port?.postMessage(JSONObject().put("type", "wait").put("on", s == Blocker.Status.ON)) }

    /** 자동 재생을 허용한 사이트. 비밀 탭에서 허용한 곳은 앱이 켜져 있는 동안만 기억해요. */
    private val free = mutableSetOf<String>()
    /** 소리 없는 영상이 저절로 재생되지 않게 하는 도구를 켜거나 꺼요. */
    private fun still() = core.scope.launch {
        val all = runCatching { core.permissions.all() }.getOrDefault(emptyList()).filter { it.autoplayInaudible == SitePermissions.AutoplayStatus.ALLOWED }.mapNotNull { name(it.origin) } + free
        port?.postMessage(JSONObject().put("type", "still").put("on", !core.local.value.mine.auto).put("free", org.json.JSONArray(all.distinct())))
    }
    fun autoplay(url: String, on: Boolean) { val site = name(url) ?: return; if (on) free += site else free -= site; still() }
    private fun name(url: String) = android.net.Uri.parse(url).host

    companion object {
        const val ID = "side@enso"
        fun css(b: Boost): String = buildString {
            val filters = buildList {
                if (b.brightness != 1f) add("brightness(${b.brightness})")
                if (b.contrast != 1f) add("contrast(${b.contrast})")
                if (b.saturation != 1f) add("saturate(${b.saturation})")
            }
            if (filters.isNotEmpty()) append("html{filter:${filters.joinToString(" ")}!important}")
            // 색은 페이지 위에 얇게 덮어서 사진과 글자 대비가 남게 해요.
            b.color?.let { append("html::after{content:'';position:fixed;inset:0;z-index:2147483646;pointer-events:none;background:$it;opacity:${b.strength};mix-blend-mode:color}") }
            if (b.font.isNotBlank()) append("body,body *:not(i):not([class*=icon]):not([class*=Icon]):not(svg *){font-family:${b.font},sans-serif!important}")
            if (b.size != 100) append("body{zoom:${b.size / 100f}!important}")
            if (b.case != "none") append("body *{text-transform:${b.case}!important}")
            if (b.zap.isNotEmpty()) append(b.zap.joinToString(",") { it.replace("{", "").replace("}", "") } + "{display:none!important}")
            append(b.css)
        }
    }
}
