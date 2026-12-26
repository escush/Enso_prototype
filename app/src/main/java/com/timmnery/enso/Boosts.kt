package com.timmnery.enso

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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
        core.engine.installBuiltInWebExtension("side@enso", "resource://android/assets/extensions/enso/",
            onSuccess = { ext -> base = ext.getMetadata()?.baseUrl; ext.registerBackgroundMessageHandler("enso", handler) }, onError = { Log.w(it) })
        core.scope.launch { core.local.map { it.boosts }.distinctUntilChanged().collect { push() } }
        core.scope.launch { core.local.map { it.zooms }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.blocks }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.mine.play }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.mine.wrap }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.mine.mini }.distinctUntilChanged().drop(1).collect { push() } }
        core.scope.launch { core.local.map { it.mine.scale }.distinctUntilChanged().drop(1).collect { scale() } }
        core.scope.launch { core.local.map { it.mine.auto }.distinctUntilChanged().drop(1).collect { still() } }
        core.scope.launch { core.fills.passkeys.drop(1).collect { push() } }
    }

    fun post(o: JSONObject): Boolean { val p = port ?: return false; p.postMessage(o); return true }

    private val handler = object : MessageHandler {
        override fun onPortConnected(port: Port) { this@Boosts.port = port; linked.value = true; push(); scale(); still(); core.sieve.push(); if (BuildConfig.TEST) android.util.Log.i("ensoS", "link") }
        override fun onPortDisconnected(port: Port) { if (this@Boosts.port === port) { this@Boosts.port = null; linked.value = false } }
        override fun onPortMessage(message: Any, port: Port) {
            val o = message as? JSONObject ?: return
            when (o.optString("type")) {
                "zapped" -> { val site = o.optString("site"); val sel = o.optString("selector"); if (site.isNotEmpty() && sel.isNotEmpty()) edit(site) { it.copy(zap = (it.zap + sel).distinct()) } }
                "zapEnd" -> zapping.value = null
                "awake" -> core.sieve.wake()
                "pipScale" -> o.optDouble("scale").takeIf { it in .1..10.0 }?.let { n -> core.browser.set { it.copy(mine = it.mine.copy(scale = n.toFloat())) } }
                "done", "part" -> core.page.got(o)
                "words" -> core.page.words.tryEmit(o)
                "key" -> core.key?.invoke(o.optBoolean("used"))
                "login", "loginOff", "loginMoved", "loginTyped", "loginAway" -> core.fills.heard(o)
            }
        }
        override fun onMessage(message: Any, source: EngineSession?): Any? = null
    }

    fun edit(site: String, change: (Boost) -> Boost) = core.browser.set { it.copy(boosts = it.boosts + (site to change(it.boosts[site] ?: Boost()))) }
    fun remove(site: String) = core.browser.set { it.copy(boosts = it.boosts - site) }

    /** 비밀 탭에서 바꾼 크기는 어디에도 적지 않고 앱이 켜져 있는 동안만 기억해요. */
    private val secret = mutableMapOf<String, Int>()
    fun zoom(site: String, private: Boolean): Int = secret[site]?.takeIf { private } ?: core.local.value.zooms[site] ?: 100
    fun zoom(site: String, n: Int, private: Boolean) {
        if (private) { secret[site] = n; push() } else { secret -= site; core.browser.set { it.copy(zooms = if (n == 100) it.zooms - site else it.zooms + (site to n)) } }
    }

    fun zap(site: String, on: Boolean) {
        zapping.value = if (on) site else null
        port?.postMessage(JSONObject().put("type", if (on) "zapStart" else "zapStop").put("site", site))
    }

    private fun push() {
        val all = JSONObject()
        for ((site, b) in core.local.value.boosts) if (b.on) all.put(site, css(b))
        val zooms = JSONObject(core.local.value.zooms); secret.forEach { (site, n) -> zooms.put(site, n) }
        port?.postMessage(JSONObject().put("type", "boosts").put("all", all).put("zooms", zooms))
        val off = JSONObject(); for ((site, b) in core.local.value.blocks) off.put(site, JSONObject().put("js", b.js).put("img", b.img))
        port?.postMessage(JSONObject().put("type", "blocks").put("all", off))
        port?.postMessage(JSONObject().put("type", "keep").put("on", core.local.value.mine.play))
        port?.postMessage(JSONObject().put("type", "wrap").put("on", core.local.value.mine.wrap))
        port?.postMessage(JSONObject().put("type", "passkeys").put("on", core.fills.passkeys.value))
        val words = JSONObject().put("pip", L("PIP로 보기")).put("back", L("원래 자리로 되돌리기")).put("close", L("작은 창 닫기")).put("play", L("재생")).put("pause", L("멈추기")).put("size", L("크기 바꾸기")).put("here", L("작은 창으로 보는 중"))
        port?.postMessage(JSONObject().put("type", "pip").put("on", core.local.value.mine.mini).put("words", words))
    }

    /** 손으로 바꾼 작은 창의 크기를 페이지에도 알려요. */
    private fun scale() { port?.postMessage(JSONObject().put("type", "pipScale").put("scale", core.local.value.mine.scale.toDouble())) }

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
        fun css(b: Boost): String = buildString {
            val filters = buildList {
                if (b.invert) { add("invert(1)"); add("hue-rotate(180deg)") }
                if (b.brightness != 1f) add("brightness(${b.brightness})")
                if (b.contrast != 1f) add("contrast(${b.contrast})")
                if (b.saturation != 1f) add("saturate(${b.saturation})")
            }
            if (filters.isNotEmpty()) append("html{filter:${filters.joinToString(" ")}!important;${if (b.invert) "background:#fff!important" else ""}}")
            if (b.invert) append("img,video,canvas,picture,iframe,[style*='background-image']{filter:invert(1) hue-rotate(180deg)!important}picture img{filter:none!important}")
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
