package com.timmnery.enso

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import mozilla.components.ExperimentalAndroidComponentsApi
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession.BounceTrackingProtectionMode
import mozilla.components.concept.engine.EngineSession.TrackingProtectionPolicy
import mozilla.components.concept.engine.EngineSession.TrackingProtectionPolicy.CookiePolicy
import mozilla.components.concept.engine.EngineSession.TrackingProtectionPolicy.TrackingCategory as Kind
import mozilla.components.concept.engine.preferences.Branch
import mozilla.components.feature.session.TrackingProtectionUseCases
import mozilla.components.support.base.log.Log

/** 개인 정보와 보안 설정. */
@Serializable
data class Safe(
    /** 추적 방지: strict, standard, off */
    val shield: String = "strict",
    val https: Boolean = true,
    /** 보안 DNS: off, [DNS]의 id, custom */
    val dns: String = "off", val dnsUrl: String = "", val dnsOnly: Boolean = false,
    val signal: Boolean = true,
    val passwords: Boolean = true,
    /** 저장한 비밀번호를 채우기 전에 지문을 확인해요. */
    val askFill: Boolean = false,
    /** 폰의 비밀번호 앱마다 로그인 칸을 알려 주는 방식: site, app. [Fills]를 보세요. */
    val fill: Map<String, String> = emptyMap(),
    /** 비밀번호 앱에서 고른 뒤 로그인 버튼까지 누르기. */
    val go: Boolean = true,
    /** 카드와 주소를 저장하고 채우기. 카드를 넣기 전에는 지문을 확인해요. */
    val cards: Boolean = true, val askCard: Boolean = true, val addresses: Boolean = true,
    val lock: Boolean = false, val cover: Boolean = false,
    /** 비밀 탭: 지문으로 잠그기, 앱을 완전히 종료해도 남겨 두기. */
    val seal: Boolean = false, val stay: Boolean = false,
    /** 앱을 닫으면 지울 것: cookies, cache, history */
    val wipe: Set<String> = emptySet(),
    /** 페이지가 다른 앱을 열려고 할 때: ask, off */
    val apps: String = "ask",
    /** 방문 기록을 며칠 동안 둘지. 0이면 지우지 않아요. */
    val days: Int = 0,
    /** 저절로 뜨는 새 창: block, ask(누른 것도 물어보기), allow */
    val popups: String = "block",
    /** 웹사이트가 알림을 보내도 되는지 물어볼 수 있게 할지. */
    val notices: Boolean = true,
    /** 폰에 직접 설치한 인증서를 믿기. HTTPS까지 걸러 주는 광고 차단 앱과 함께 쓸 때 필요해요. */
    val trust: Boolean = false,
    /** 엔진에 들어 있는 AI 기능. PC 젠과 맞추지 않아서, 젠에 AI가 켜져도 폰은 그대로예요. */
    val ai: Boolean = false,
)

class Resolver(val id: String, val name: String, val url: String)

val DNS = listOf(
    Resolver("cloudflare", "Cloudflare", "https://mozilla.cloudflare-dns.com/dns-query"),
    Resolver("quad9", "Quad9", "https://dns.quad9.net/dns-query"),
    Resolver("adguard", L("AdGuard (광고도 막아요)"), "https://dns.adguard-dns.com/dns-query"),
    Resolver("google", "Google", "https://dns.google/dns-query"),
)

/** 설정을 엔진에 적용하고, 앱 잠금과 닫을 때 지우기를 맡아요. */
class Guard(private val core: Core) {
    val tracking by lazy { TrackingProtectionUseCases(core.store, core.engine) }
    private val now get() = core.local.value.safe
    /** 앱이 잠겨 있으면 true. 지문을 확인해야 풀려요. */
    val locked = MutableStateFlow(now.lock)
    /** 비밀 탭이 잠겨 있으면 true. 가릴 비밀 탭이 있을 때만 화면을 막아요. */
    val sealed = MutableStateFlow(now.seal)
    private var left = 0L
    private var spoke = false
    /** 지울 것을 다 지운 뒤에 탭을 되살리려고 기다려요. */
    private val clean = CompletableDeferred<Unit>()

    @OptIn(ExperimentalAndroidComponentsApi::class)
    fun start() {
        core.scope.launch { core.local.map { it.safe to it.light }.distinctUntilChanged().collect { (s, light) -> apply(s, light) } }
        core.scope.launch { core.local.map { it.mine.calm }.distinctUntilChanged().collect { calm ->
            if (calm) number("ui.prefersReducedMotion", 1) else core.engine.clearBrowserUserPref("ui.prefersReducedMotion", {}, {})
        } }
        // 젠의 설정 가운데 엔진이 직접 읽는 것. 기본값이면 엔진의 값을 그대로 둬요.
        for (p in listOf(Zen.smooth, Zen.caret, Zen.drm)) core.scope.launch { core.local.map { it[p] }.distinctUntilChanged().collect { on -> if (on == p.usual) core.engine.clearBrowserUserPref(p.name, {}, {}) else pref(p.name, on) } }
        core.scope.launch { core.local.map { it[Zen.tongues] }.distinctUntilChanged().collect { t -> val all = com.timmnery.enso.ui.tags(t); if (all.isNotEmpty() || spoke) { spoke = true; core.speak(all) } } }
        // 0은 페이지를 한 번 누르면 재생을 풀어 주고, 1은 누른 지 5초 안에 시작하는 것만 풀어 줘요.
        // 1로 두면 광고 뒤의 본편, 늦게 시작하는 영상, 작은 창의 재생 버튼까지 막혀요. 소리 없는 영상이 저절로 재생되는 것은 still.js가 막아요.
        number("media.autoplay.blocking_policy", 0)
        // 0.13과 0.14의 영상 플레이어가 적어 둔 ‘보던 자리’를 지워요.
        core.scope.launch(Dispatchers.IO) { core.app.deleteSharedPreferences("reel") }
        if (now.wipe.isEmpty()) clean.complete(Unit)
        // 앞으로 엔진에 새 AI 기능이 들어와도 ‘모두 막기’를 따라요. 번역은 따로 정하는 기능이라 그대로 쓸 수 있어요.
        core.scope.launch { core.local.map { it.safe.ai }.distinctUntilChanged().collect { on ->
            if (on) for (n in listOf("browser.ai.control.default", "browser.ml.enable")) core.engine.clearBrowserUserPref(n, {}, {})
            else { core.engine.setBrowserPref("browser.ai.control.default", "blocked", Branch.USER, {}, { Log.log(Log.Priority.WARN, "enso", it, "pref") }); pref("browser.ml.enable", false) }
        } }
        // 엔진에 딸려 오는 모질라 VPN은 쓰지 않아요.
        pref("browser.ipProtection.enabled", false)
        // 0.16에서 끈 엔진의 연결 확인을 원래대로 둬요. 엔진은 이걸로 이 네트워크에서 되지 않는 조회를 골라내고 건너뛰어요.
        core.engine.clearBrowserUserPref("network.connectivity-service.enabled", {}, {})
    }

    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun apply(s: Safe, light: Boolean) {
        val e = core.engine.settings; val strict = s.shield == "strict"
        val policy = policy(s.shield, light)
        e.trackingProtectionPolicy = policy
        core.store.state.tabs.forEach { it.engineState.engineSession?.updateTrackingProtection(policy) }
        e.fingerprintingProtection = strict
        e.fingerprintingProtectionPrivateBrowsing = s.shield != "off"
        e.baselineFingerprintingProtection = s.shield != "off"
        e.queryParameterStripping = strict
        e.globalPrivacyControlEnabled = s.signal
        // 확인을 켜면 페이지가 열릴 때 저절로 채우지 않고, 칸을 누르고 고를 때 물어봐요.
        e.loginAutofillEnabled = !s.askFill
        e.httpsOnlyMode = if (s.https) Engine.HttpsOnlyMode.ENABLED else Engine.HttpsOnlyMode.ENABLED_PRIVATE_ONLY
        val url = if (s.dns == "custom") s.dnsUrl else DNS.firstOrNull { it.id == s.dns }?.url.orEmpty()
        if (url.startsWith("https://")) { e.dohProviderUrl = url; e.dohSettingsMode = if (s.dnsOnly) Engine.DohSettingsMode.MAX else Engine.DohSettingsMode.INCREASED }
        else e.dohSettingsMode = Engine.DohSettingsMode.DEFAULT
        // 화상 통화 주소 교환 때 이 폰의 다른 네트워크 주소가 사이트에 보이지 않게 해요.
        core.engine.setBrowserPref("media.peerconnection.ice.default_address_only", strict, Branch.USER, {}, { Log.log(Log.Priority.WARN, "enso", it, "pref") })
        if (!s.lock) locked.value = false
        if (!s.seal) sealed.value = false
        trust(s.trust)
    }

    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun number(name: String, value: Int) = core.engine.setBrowserPref(name, value, Branch.USER, {}, { Log.log(Log.Priority.WARN, "enso", it, "pref") })
    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun pref(name: String, on: Boolean) = core.engine.setBrowserPref(name, on, Branch.USER, {}, { Log.log(Log.Priority.WARN, "enso", it, "pref") })

    // ---- 폰에 설치한 인증서 ----

    /** 앱이 직접 여는 연결(동기화, 알림)에 쓰는 믿음 목록. null이면 안드로이드 기본값이에요. */
    val sockets = MutableStateFlow<Pair<javax.net.ssl.SSLSocketFactory, javax.net.ssl.X509TrustManager>?>(null)

    /** 사용자가 폰에 직접 설치한 인증서들의 이름. */
    fun roots(): List<String> = runCatching {
        val store = java.security.KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        store.aliases().toList().filter { it.startsWith("user:") }.mapNotNull { store.getCertificate(it) as? java.security.cert.X509Certificate }
            .map { c -> Regex("(?:CN|O)=([^,]+)").find(c.subjectX500Principal.name)?.groupValues?.get(1)?.replace("\\", "") ?: L("이름 없는 인증서") }.distinct()
    }.getOrDefault(emptyList())

    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun trust(on: Boolean) {
        core.engine.settings.enterpriseRootsEnabled = on
        // 이 두 값은 확장 상점의 인증서가 모질라 것인지만 따로 확인해요. 확장 자체의 서명 확인은 그대로 남아요.
        pref("extensions.install.requireBuiltInCerts", !on); pref("extensions.update.requireBuiltInCerts", !on)
        // 인증서 목록을 읽는 건 오래 걸려서 옆에서 해요.
        if (!on) { sockets.value = null; com.timmnery.enso.core.UrlHttp.sockets = null; return }
        if (sockets.value == null) core.scope.launch { val s = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ours() }; if (now.trust) { sockets.value = s; com.timmnery.enso.core.UrlHttp.sockets = s?.first } }
    }
    private fun ours(): Pair<javax.net.ssl.SSLSocketFactory, javax.net.ssl.X509TrustManager>? = runCatching {
            val store = java.security.KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            val m = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }.trustManagers.filterIsInstance<javax.net.ssl.X509TrustManager>().first()
            javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(m), null) }.socketFactory to m
        }.getOrNull()

    /** 보안 연결이 막혔는데 폰에 직접 설치한 인증서가 있으면, 그것 때문일 수 있으니 한 번 물어봐요. */
    val offer = MutableStateFlow<String?>(null)
    fun refused(url: String?) {
        if (now.trust || "roots" in core.local.value.offered) return
        core.scope.launch { val names = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { roots() }; if (names.isNotEmpty() && !now.trust) offer.value = names.joinToString(", ") }
    }

    // ---- 앱 잠금 ----

    fun leave() { left = System.currentTimeMillis() }
    /** 돌아왔을 때 잠가야 하면 true. 지문 창이나 파일 고르기처럼 잠깐 나갔다 온 것은 넘어가요. */
    fun back(): Boolean {
        if (left > 0 && System.currentTimeMillis() - left > 20_000) { if (now.lock) locked.value = true; if (now.seal) sealed.value = true }
        return locked.value
    }

    // ---- 앱을 닫으면 지우기 ----

    /** 앱을 새로 켰을 때(시스템이 잠깐 내렸다 되살린 게 아닐 때) 불러요. */
    fun open(fresh: Boolean) {
        // 앱은 껐지만 프로세스가 살아 있던 때도 새로 켠 것과 똑같이 해요.
        if (fresh) { locked.value = now.lock; sealed.value = now.seal; if (!now.stay) core.browser.hushed() }
        if (clean.isCompleted) return
        core.scope.launch { forget() }
        if (!fresh) { clean.complete(Unit); return }
        core.scope.launch {
            withTimeoutOrNull(5_000) { wipe(now.wipe) }
            clean.complete(Unit)
        }
    }
    suspend fun ready() = clean.await()

    /** 정한 날짜보다 오래된 방문 기록을 지워요. */
    private suspend fun forget() { val days = now.days; if (days > 0) runCatching { core.history.value.deleteVisitsBetween(0, System.currentTimeMillis() - days * 86_400_000L) } }

    suspend fun wipe(what: Set<String>) {
        val kinds = (if ("cookies" in what) listOf(Engine.BrowsingData.COOKIES, Engine.BrowsingData.DOM_STORAGES, Engine.BrowsingData.AUTH_SESSIONS) else emptyList()) +
            (if ("cache" in what) listOf(Engine.BrowsingData.ALL_CACHES) else emptyList())
        if (kinds.isNotEmpty()) clear(Engine.BrowsingData.select(*kinds.toIntArray()))
        if ("history" in what) runCatching { core.history.value.deleteEverything() }
    }

    suspend fun clear(data: Engine.BrowsingData, host: String? = null): Boolean {
        val done = CompletableDeferred<Boolean>()
        core.engine.clearData(data, host, { done.complete(true) }, { Log.log(Log.Priority.WARN, "enso", it, "clear"); done.complete(false) })
        return done.await()
    }

    companion object {
        /** @param light 앱에 들어 있는 광고 차단을 쓰면 true. 엔진은 요청 막기를 켠 창에서만 광고 필터를 봐요. */
        fun policy(level: String, light: Boolean) = when (level) {
            "off" -> if (light) TrackingProtectionPolicy.select(arrayOf(Kind.SCRIPTS_AND_SUB_RESOURCES), CookiePolicy.ACCEPT_ALL, strictSocialTrackingProtection = false, bounceTrackingProtectionMode = BounceTrackingProtectionMode.ENABLED_STANDBY) else TrackingProtectionPolicy.none()
            "standard" -> if (light) TrackingProtectionPolicy.select(arrayOf(Kind.RECOMMENDED, Kind.SCRIPTS_AND_SUB_RESOURCES), strictSocialTrackingProtection = false, cookiePurging = true, allowListConvenienceTrackingProtection = true, fingerprintingProtection = false, fingerprintingProtectionPrivateBrowsing = true)
                else TrackingProtectionPolicy.recommended()
            else -> TrackingProtectionPolicy.strict(allowListBaselineTrackingProtection = true, allowListConvenienceTrackingProtection = true)
        }
    }
}
