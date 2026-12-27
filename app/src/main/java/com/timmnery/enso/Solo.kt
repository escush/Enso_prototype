package com.timmnery.enso

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.timmnery.enso.ui.*
import java.util.UUID
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.CustomTabListAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.selector.findCustomTab
import mozilla.components.browser.state.state.CustomTabConfig
import mozilla.components.browser.state.state.CustomTabSessionState
import mozilla.components.browser.state.state.ExternalAppType
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.createCustomTab
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.manifest.WebAppManifest.DisplayMode
import mozilla.components.concept.engine.window.WindowRequest
import mozilla.components.feature.session.FullScreenFeature
import mozilla.components.support.base.feature.LifecycleAwareFeature

/**
 * 설치한 웹앱의 창. 웹앱마다 따로 하나씩 떠서 최근 앱에서도 그 앱의 이름으로 보여요.
 * 탭 목록에는 들어가지 않고, 창을 닫으면 페이지도 닫혀요.
 */
class Solo : Stage() {
    var app by mutableStateOf<WebApp?>(null); private set
    private var tab = ""
    /** 앱이 새로 연 창들(로그인 창 같은 것). 마지막 것이 맨 위에 보여요. */
    val pops = mutableStateListOf<String>()
    val base get() = tab
    val top get() = pops.lastOrNull() ?: tab
    /** 앱의 바깥으로 나가기 전에 마지막으로 보던 주소. */
    private var last = ""
    private var parts: List<LifecycleAwareFeature> = emptyList()
    private var begun = false
    private val halt by lazy { Halt(core) { s -> s.customTabs.filter { mine(it.id) } } }

    private fun mine(id: String) = id == tab || id in pops
    private fun live(id: String) = core.store.state.findCustomTab(id)
    override fun face(url: String) = (pops.reversed() + tab).firstOrNull { live(it)?.content?.url == url }
    override val bare get() = app?.display == DisplayMode.FULLSCREEN.name
    override fun here() = live(top)?.engineState?.engineSession

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(null)
        val a = core.apps[intent.data?.schemeSpecificPart]
        if (a == null) { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finishAndRemoveTask(); return }
        app = a; core.opening = true; tab = "app:${a.id}"; last = a.start
        ui = Ui(core); ui.solo = this
        if (live(tab) == null) add(tab, savedInstanceState?.getString("at") ?: a.start)
        // 앱이 색을 정해 두었으면 최근 앱의 이름 줄도 그 색이에요. 이 색은 비치면 안 돼요.
        lifecycleScope.launch { val icon = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { core.apps.icon(a) }
            @Suppress("DEPRECATION") setTaskDescription(ActivityManager.TaskDescription(a.name, icon, (a.color ?: core.blank(null)) or (0xFF shl 24))) }
        equip()
        setContentView(ComposeView(this).apply { setContent { CompositionLocalProvider(LocalUi provides ui, LocalStage provides this@Solo) { Alone(this@Solo) } } })
        if (bare) clean(true)
        onBackPressedDispatcher.addCallback(this) { back() }

        val store = core.store
        // 페이지가 ‘앱으로 열렸다’는 것을 알 수 있게 해요. 앱 설치를 권하는 배너를 스스로 감추는 사이트가 많아요.
        lifecycleScope.launch { store.stateFlow.map { s -> s.customTabs.filter { mine(it.id) }.mapNotNull { it.engineState.engineSession } }.distinctUntilChanged().collect { all ->
            all.forEach { it.setDisplayMode(DisplayMode.valueOf(a.display)) }
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) active(true)
        } }
        lifecycleScope.launch { store.stateFlow.map { s -> s.findCustomTab(tab)?.content?.webAppManifest }.distinctUntilChanged().collect { m -> if (m != null) { core.apps.fresh(a, m); app = core.apps[a.id] ?: a } } }
        lifecycleScope.launch { store.stateFlow.map { s -> s.findCustomTab(tab)?.content?.url }.distinctUntilChanged().collect { u -> if (u != null && app?.holds(u) == true) last = u } }
        lifecycleScope.launch { store.stateFlow.map { s -> s.customTabs.firstOrNull { mine(it.id) && it.content.hitResult != null } }.distinctUntilChanged { x, y -> x?.content?.hitResult === y?.content?.hitResult }.collect { t ->
            val hit = t?.content?.hitResult ?: return@collect; core.menus.consumeHitResult(t.id); ui.sheet = Sheet.Link(t.id, hit)
        } }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { store.stateFlow.map { s -> s.customTabs.firstOrNull { mine(it.id) && it.content.windowRequest != null } }.distinctUntilChanged { x, y -> x?.content?.windowRequest === y?.content?.windowRequest }.collect { it?.let(::window) } } }
        core.ready()
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("at", last) }

    private fun add(id: String, url: String) = core.store.dispatch(CustomTabListAction.AddCustomTabAction(createCustomTab(url, id, CustomTabConfig(externalAppType = ExternalAppType.PROGRESSIVE_WEB_APP), source = SessionState.Source.Internal.HomeScreen)))
    private fun drop(id: String) { if (live(id) != null) core.store.dispatch(CustomTabListAction.RemoveCustomTabAction(id)) }

    /** 맨 위에 보이는 페이지에 받기, 권한, 자동 입력, 전체 화면을 붙여요. */
    private fun equip() {
        parts.forEach { it.stop() }; val id = top
        prompts = prompts(id); sites = sites(id)
        downloads = loads(id)
        full = FullScreenFeature(core.store, core.sessions, id, fullScreenChanged = ::fullscreen)
        parts = listOf(prompts, sites, downloads, full); if (begun) parts.forEach { it.start() }
        ui.showing = listOf(id)
    }

    // ---- 새 창과 바깥 주소 ----

    private fun window(t: CustomTabSessionState) {
        val r = t.content.windowRequest ?: return; core.store.dispatch(ContentAction.ConsumeWindowRequestAction(t.id))
        if (r.type == WindowRequest.Type.CLOSE) { core.store.state.customTabs.firstOrNull { it.engineState.engineSession === r.prepare() }?.let { shut(it.id) }; return }
        val id = "pop:${UUID.randomUUID()}"; add(id, r.url); core.store.dispatch(EngineAction.LinkEngineSessionAction(id, r.prepare(), skipLoading = true)); r.start()
        active(false); pops += id; equip(); active(true)
    }
    /** 앱이 연 창을 닫아요. */
    fun shut(id: String) { if (id !in pops) return; active(false); pops -= id; equip(); drop(id); active(true) }
    /** 앱의 바깥 페이지에서 앱으로 돌아와요. */
    fun home() = core.sessions.loadUrl(last, tab, EngineSession.LoadUrlFlags.none())
    /** 엔소의 탭에서 열어요. */
    fun browse(url: String) = startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url), this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** 닫을 것부터 차례로 닫고, 더 돌아갈 곳이 없으면 켜 둔 채 홈 화면으로 가요. */
    fun back() {
        val s = ui.sheet; val id = top; val c = live(id)?.content
        when {
            core.guard.locked.value -> moveTaskToBack(true)
            s != null -> { ui.sheet = null; if (s is Sheet.Download) s.no(); if (s is Sheet.Permission) s.done(false) }
            ui.full -> leaveFullscreen()
            c != null && tube(c.url) -> lifecycleScope.launch { if (!core.page.shut(c.url)) leave(id) }
            else -> leave(id)
        }
    }
    private fun leave(id: String) {
        val c = live(id)?.content
        when {
            c?.canGoBack == true -> core.sessions.goBack(id, userInteraction = !tube(c.url))
            id != tab -> shut(id)
            else -> moveTaskToBack(true)
        }
    }

    // ---- 켜고 끄기 ----

    override fun onStart() { super.onStart(); if (app == null) return; begun = true; halt.back(); core.guard.back(); parts.forEach { it.start() }; core.push.foreground(true); core.loads.front.value = true }
    override fun onStop() {
        super.onStop(); if (app == null) return; begun = false; parts.forEach { it.stop() }
        if (!isChangingConfigurations) { halt.leave(); if (alone) { core.guard.leave(); core.push.foreground(false); core.loads.front.value = false } }
    }
    override fun onDestroy() {
        if (app != null && isFinishing && !isChangingConfigurations) { halt.leave(closed = true); (pops + tab).forEach(::drop) }
        super.onDestroy()
    }
}
