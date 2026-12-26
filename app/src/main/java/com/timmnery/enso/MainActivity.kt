package com.timmnery.enso

import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.allViews
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.timmnery.enso.ui.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.action.WebExtensionAction
import mozilla.components.browser.state.state.extension.WebExtensionPromptRequest
import mozilla.components.concept.engine.webextension.PermissionPromptResponse
import mozilla.components.concept.storage.Address
import mozilla.components.concept.storage.CreditCardEntry
import mozilla.components.concept.storage.Login
import mozilla.components.feature.accounts.FxaCapability
import mozilla.components.feature.accounts.FxaWebChannelFeature
import mozilla.components.feature.downloads.DownloadsFeature
import mozilla.components.feature.downloads.manager.FetchDownloadManager
import mozilla.components.feature.prompts.PromptFeature
import mozilla.components.feature.prompts.address.AddressDelegate
import mozilla.components.feature.prompts.concept.AutocompletePrompt
import mozilla.components.feature.prompts.concept.SelectablePromptView
import mozilla.components.feature.prompts.creditcard.CreditCardDelegate
import mozilla.components.feature.prompts.login.LoginDelegate
import mozilla.components.feature.readerview.ReaderViewFeature
import mozilla.components.feature.session.FullScreenFeature
import mozilla.components.feature.sitepermissions.SitePermissionsFeature
import mozilla.components.feature.sitepermissions.SitePermissionsRules
import mozilla.components.feature.webnotifications.WebNotificationIntentProcessor
import mozilla.components.service.sync.logins.DefaultLoginValidationDelegate
import mozilla.components.support.base.feature.LifecycleAwareFeature
import mozilla.components.support.base.feature.PermissionsFeature
import org.mozilla.geckoview.GeckoView

class MainActivity : AppCompatActivity() {
    lateinit var ui: Ui
        private set
    private lateinit var prompts: PromptFeature
    private lateinit var downloads: DownloadsFeature
    private lateinit var sites: SitePermissionsFeature
    private lateinit var full: FullScreenFeature
    private var features: List<LifecycleAwareFeature> = emptyList()

    private fun asker(target: () -> PermissionsFeature) = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        target().onPermissionsResult(r.keys.toTypedArray(), r.values.map { if (it) 0 else -1 }.toIntArray())
    }
    private val promptAsk = asker { prompts }
    private val downloadAsk = asker { downloads }
    private val siteAsk = asker { sites }
    private var noticed: ((Boolean) -> Unit)? = null
    /** 받는 파일과, 그 파일 때문에 열린 빈 탭. */
    private val spare = mutableMapOf<String, String>()
    /** 다 받으면 바로 보여 줄 PDF. */
    private val soon = mutableSetOf<String>()
    private val noticeAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> val done = noticed; noticed = null; done?.invoke(ok) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // 시스템이 앱을 다시 켤 때 예전 대화상자가 주인 없이 되살아나지 않게 해요. 탭은 저장 파일에서 이어져요.
        super.onCreate(null)
        core.opening = true; ui = Ui(core); ui.door = ::secretly
        val b = core.browser; val store = core.store
        prompts = PromptFeature(
            activity = this, store = store, fragmentManager = supportFragmentManager, tabsUseCases = core.tabs,
            loginValidationDelegate = DefaultLoginValidationDelegate(core.logins),
            isLoginAutofillEnabled = { true }, isSaveLoginEnabled = { !b.secret.value && core.local.value.safe.passwords }, loginDelegate = picker,
            creditCardValidationDelegate = core.wallet.check, isCreditCardAutofillEnabled = { core.local.value.safe.cards }, creditCardDelegate = cards,
            isAddressAutofillEnabled = { core.local.value.safe.addresses }, addressDelegate = places,
            isSuggestEmailMaskEnabled = { false }, isEmailMaskFeatureEnabled = { false },
            fileUploadsDirCleaner = core.uploads, onNeedToRequestPermissions = { promptAsk.launch(it) },
        )
        downloads = DownloadsFeature(
            applicationContext, store, core.downloads, downloadFileUtils = core.downloadFiles, onNeedToRequestPermissions = { downloadAsk.launch(it) },
            // 꼭 정해 줘야 해요. 비워 두면 안드로이드의 기본 다운로드에도 같은 파일을 시켜서, 두 번 받거나 ‘제목 없음’ 실패 알림이 떠요.
            downloadManager = FetchDownloadManager(applicationContext, store, DownloadService::class, notificationsDelegate = core.notifications),
            onDownloadStopped = { d, _, status ->
                spare.remove(d.id)?.let(b::drop)
                if (status == mozilla.components.browser.state.state.content.DownloadState.Status.COMPLETED) core.scope.launch { val f = core.loads.tidy(d); if (soon.remove(d.id) && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) open(f) else b.notes.tryEmit(Note(L("{0} 저장했어요", f.fileName), { open(f) }, if (com.timmnery.enso.core.Names.ending(f.fileName.orEmpty()) == "apk") L("설치") else L("열기"))) }
                else soon -= d.id
                if (status == mozilla.components.browser.state.state.content.DownloadState.Status.FAILED) b.note(L("{0}을 받지 못했어요", d.fileName))
            },
            customFirstPartyDownloadDialog = { d, same, ok, no, open ->
                val file = d.value; val m = core.local.value.mine
                val tab = (file.sessionId ?: b.current?.id)?.takeIf(b::bare)
                fun stop() { no.value(); tab?.let(b::drop) }
                fun go(name: String, view: Boolean = false) {
                    if (view) soon += file.id
                    ok.value(file.copy(fileName = name)); val from = tab?.let { b.live(it)?.parentId }?.takeIf { b.live(it) != null }
                    // 빈 탭은 다 받을 때까지 남겨 둬요. 먼저 닫으면 받던 연결이 끊겨요.
                    if (tab != null) spare[file.id] = tab
                    if (view) { from?.let { core.tabs.selectTab(it) }; b.note(L("다 받으면 바로 보여 줄게요")) } else if (tab != null && from == null) ui.show(Screen.Library(2)) else { from?.let { core.tabs.selectTab(it) }; b.notes.tryEmit(Note(L("파일을 받고 있어요"), { ui.show(Screen.Library(2)) }, L("보기"))) }
                }
                val later: ((String) -> Unit)? = if (file.url.startsWith("http") && !file.private) { name -> core.loads.wait(file.copy(fileName = name)) } else null
                val cell = m.wifi && core.loads.metered.value && later != null
                if (!m.ask && same.value == null) { if (cell) { stop(); later(file.fileName ?: L("파일")) } else go(file.fileName ?: L("파일")) }
                else ui.sheet = Sheet.Download(file.fileName ?: L("파일"), file.contentLength?.takeIf { it > 0 }?.let { core.sizes.formatSizeInBytes(it) }, same.value != null, { go(it) }, later, { open.value() }, ::stop, if (file.fileName.orEmpty().endsWith(".pdf", true) && b.live(file.sessionId.orEmpty())?.content?.isPdf != true) { n -> go(n, true) } else null)
            },
        )
        sites = SitePermissionsFeature(
            context = this, storage = core.permissions, fragmentManager = supportFragmentManager, onNeedToRequestPermissions = { siteAsk.launch(it) },
            onShouldShowRequestPermissionRationale = { ActivityCompat.shouldShowRequestPermissionRationale(this, it) }, store = store, coroutineScope = lifecycleScope,
            sitePermissionsRules = rules(core.local.value),
            promptsStyling = SitePermissionsFeature.PromptsStyling(android.view.Gravity.BOTTOM, shouldWidthMatchParent = true),
        )
        core.notifications.bindToActivity(this)
        lifecycleScope.launch { core.local.map(::rules).distinctUntilChanged().collect { sites.sitePermissionsRules = it } }
        lifecycleScope.launch { core.push.began.collect { notices() } }
        core.push.permit = { done -> runOnUiThread { if (android.os.Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == 0) done(true) else if (b.local.value.offered.contains("notices") && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            // 전에 거절해서 안드로이드가 더는 묻지 않아요. 사이트의 질문 다음에 폰 설정으로 안내해요.
            done(true)
        } else { b.set { it.copy(offered = it.offered + "notices") }; val before = noticed; noticed = { ok -> before?.invoke(ok); done(ok) }; if (before == null) noticeAsk.launch(Manifest.permission.POST_NOTIFICATIONS) } } }
        // 보안 연결이 폰에 직접 설치한 인증서 때문에 막힌 것 같으면 한 번 물어봐요.
        lifecycleScope.launch { core.guard.offer.collect { name -> if (name != null) { core.guard.offer.value = null; b.set { it.copy(offered = it.offered + "roots") }
            ui.sheet = Sheet.Confirm(L("이 인증서를 믿을까요?"), L("폰에 ‘{0}’ 인증서가 설치되어 있어요. 유니콘 프로처럼 HTTPS 광고까지 걸러 주는 앱이 쓰는 것이라면, 믿어야 페이지가 열려요. 내가 설치한 게 아니라면 믿지 마세요.", name), L("믿기"), danger = false) {
                b.set { it.copy(safe = it.safe.copy(trust = true)) }; b.current?.id?.let { id -> core.scope.launch { kotlinx.coroutines.delay(600); core.sessions.reload(id) } } } } } }
        // 페이지가 새 창을 열려고 할 때.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { store.stateFlow.map { s -> s.tabs.firstOrNull { it.content.windowRequest != null } }.distinctUntilChanged { x, y -> x?.content?.windowRequest === y?.content?.windowRequest }.collect { it?.let(b::window) } } }
        full = FullScreenFeature(store, core.sessions, fullScreenChanged = ::fullscreen)
        // 계정 로그인 화면하고만 이야기하는 부품이라 첫 화면이 뜬 다음에 붙여요.
        lifecycleScope.launch { core.drawn.await(); val channel = FxaWebChannelFeature(Account.LOGIN, core.engine, store, core.account.manager, core.account.server, setOf(FxaCapability.ChooseWhatToSync, FxaCapability.PairingV2)); features = features + channel; if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) channel.start() }
        val reader = ReaderViewFeature(this, core.engine, store, ui.reading).also { ui.reader = it }
        features = features + listOf(prompts, downloads, sites, full, reader)

        core.guard.open(savedInstanceState == null)
        lifecycleScope.launch { combine(b.secret, hiding, core.local) { secret, hide, l -> (secret || hide) to (l.safe.lock || l.safe.cover) }.distinctUntilChanged().collect { (secret, cover) ->
            // 새 안드로이드에서는 캡처를 막지 않고 최근 앱 화면만 가릴 수 있어요.
            val new = android.os.Build.VERSION.SDK_INT >= 33
            if (new) setRecentsScreenshotEnabled(!cover)
            window(WindowManager.LayoutParams.FLAG_SECURE, secret || (cover && !new))
        } }
        lifecycleScope.launch { store.stateFlow.map { it.webExtensionPromptRequest }.distinctUntilChanged().collect(::extension) }
        lifecycleScope.launch { store.stateFlow.map { s -> s.selectedTab?.let { t -> t.content.hitResult?.let { t.id to it } } }.distinctUntilChanged().collect { it?.let { (id, hit) -> core.menus.consumeHitResult(id); ui.sheet = Sheet.Link(id, hit) } } }
        lifecycleScope.launch { store.stateFlow.map { s -> s.tabs.firstOrNull { it.id == b.glance.value }?.let { t -> t.content.hitResult?.let { t.id to it } } }.distinctUntilChanged().collect { it?.let { (id, hit) -> core.menus.consumeHitResult(id); ui.sheet = Sheet.Link(id, hit) } } }

        lifecycleScope.launch { core.local.map { it.mine.clean }.distinctUntilChanged().collect { clean(it) } }
        // 확장이 작은 창을 띄우면 카드로 보여줘요.
        lifecycleScope.launch { store.stateFlow.map { s -> s.extensions.values.firstOrNull { it.popupSession != null }?.id }.distinctUntilChanged().collect { id -> if (id != null) ui.sheet = Sheet.Popup(id) else if (ui.sheet is Sheet.Popup) ui.sheet = null } }

        core.key = { used -> keys.answer(used) }
        setContentView(object : android.widget.FrameLayout(this) {
            // 자판 앱이 Ctrl 키를 먼저 가져가지 않게 그 앞에서 받아요.
            override fun dispatchKeyEventPreIme(e: android.view.KeyEvent) = keys.take(e) || super.dispatchKeyEventPreIme(e)
        }.apply {
            addView(androidx.compose.ui.platform.ComposeView(context).apply { setContent { CompositionLocalProvider(LocalUi provides ui, LocalActivity provides this@MainActivity) { Root() } } })
        })
        if (!core.local.value.welcomed) ui.screens += Screen.Welcome
        handle(intent); core.ready()
    }

    /** 사이트가 권한을 달라고 할 때의 기본 답. 영상 자동 재생은 접근성 설정에서 켜기 전까지 막아요. */
    private fun rules(l: Local): SitePermissionsRules {
        val ask = SitePermissionsRules.Action.ASK_TO_ALLOW; val play = SitePermissionsRules.AutoplayAction.ALLOWED; val stop = SitePermissionsRules.AutoplayAction.BLOCKED
        return SitePermissionsRules(camera = ask, location = ask, notification = if (l.safe.notices) ask else SitePermissionsRules.Action.BLOCKED, microphone = ask,
            autoplayAudible = if (l.mine.auto && l.mine.loud) play else stop, autoplayInaudible = if (l.mine.auto) play else stop,
            persistentStorage = ask, mediaKeySystemAccess = ask, crossOriginStorageAccess = ask, localDeviceAccess = ask, localNetworkAccess = ask)
    }

    /** 카드 번호를 보여 주는 동안 화면 캡처를 막아요. */
    private val hiding = kotlinx.coroutines.flow.MutableStateFlow(false)
    fun hide(on: Boolean) { hiding.value = on }
    private fun window(flag: Int, on: Boolean) = if (on) window.addFlags(flag) else window.clearFlags(flag)

    /** 새 언어로 보이도록 앱을 다시 켜요. */
    private var leaving = false
    fun again() { if (leaving) return; leaving = true; core.scope.launch { core.saveNow(); startActivity(Intent(this@MainActivity, Again::class.java).putExtra("pid", android.os.Process.myPid()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    /** 폰의 언어가 바뀌었으면 다시 켜요. 잃을 것이 있으면 다음에 켤 때 바뀌어요. */
    private fun spoken() {
        val busy = core.store.state.tabs.any { it.content.private } || core.store.state.downloads.values.any { it.status == mozilla.components.browser.state.state.content.DownloadState.Status.DOWNLOADING }
        if (!busy && Lang.changed(this)) again()
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig); spoken() }

    override fun onResume() { super.onResume(); core.fills.look(); core.fills.back() }
    override fun onPause() { core.fills.left(); super.onPause() }
    override fun onStart() { super.onStart(); core.halt.back(); spoken(); core.guard.back(); veil(); features.forEach { it.start() }; core.account.foreground(true); core.push.foreground(true); core.loads.front.value = true }
    override fun onStop() {
        super.onStop(); features.forEach { it.stop() }; core.account.foreground(false); core.push.foreground(false); core.loads.front.value = false
        core.scope.launch { core.saveNow() }
        if (!isChangingConfigurations) { core.halt.leave(); core.guard.leave() }
        // 잠근 스페이스는 앱을 나가면 다시 잠겨요.
        if (!isChangingConfigurations) core.browser.unlocked.value = emptySet()
    }

    // 앱을 닫아도 재생 서비스가 엔진을 붙잡고 있을 수 있어서, 닫을 때는 설정과 상관없이 멈춰요.
    override fun onDestroy() { if (isFinishing && !isChangingConfigurations) core.halt.leave(closed = true); if (isFinishing && !isChangingConfigurations && !core.local.value.safe.stay) core.browser.hushed(); if (!isChangingConfigurations) { noticed?.invoke(false); noticed = null; core.push.permit = null; core.key = null }; super.onDestroy() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!prompts.onActivityResult(requestCode, data, resultCode)) super.onActivityResult(requestCode, resultCode, data)
    }

    /** 다른 앱에서 연 링크, 공유한 글, 검색. */
    private fun handle(intent: Intent?) {
        if (intent != null && notice(intent)) return
        intent?.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "content" }?.let { u ->
            intent.action = Intent.ACTION_MAIN; val name = nameOf(u); if (!look(u, name, intent.type ?: contentResolver.getType(u), outside = true)) core.browser.note(L("이 파일은 여기서 열 수 없어요")); return
        }
        // 다른 앱에서 ‘공유’로 보낸 PDF.
        if (intent?.action == Intent.ACTION_SEND && intent.type == "application/pdf") androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)?.let { u -> intent.action = Intent.ACTION_MAIN; look(u, nameOf(u), "application/pdf", outside = true); return }
        val text = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()?.take(2_000)?.ifEmpty { null }
            else -> null
        } ?: return
        intent?.action = Intent.ACTION_MAIN
        val b = core.browser
        ui.sheet = null; ui.screens.removeAll { it != Screen.Welcome }; ui.drawer = false; b.closeGlance(); b.secret.value = false
        b.open(b.target(text), source = SessionState.Source.External.ActionView(null))
    }

    /** 웹사이트 알림을 눌렀을 때. 사이트가 스스로 탭을 열지 않으면 그 사이트의 탭으로 가요. */
    private fun notice(intent: Intent): Boolean {
        val b = core.browser; val before = core.store.state.selectedTabId
        @Suppress("DEPRECATION") val from = (intent.extras?.get("mozac.feature.webnotifications.generic.onclick") as? org.mozilla.geckoview.WebNotification)?.source
        if (!WebNotificationIntentProcessor(core.engine).process(intent)) return false
        setIntent(Intent(Intent.ACTION_MAIN)); ui.sheet = null; ui.screens.removeAll { it != Screen.Welcome }; ui.drawer = false
        lifecycleScope.launch {
            kotlinx.coroutines.delay(1_500)
            if (core.store.state.selectedTabId != before || from == null) return@launch
            core.store.state.tabs.firstOrNull { !it.content.private && host(it.content.url) == host(from) }?.let { b.select(it.id) } ?: b.open(from)
        }
        return true
    }

    fun fullscreen(on: Boolean) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
        ui.full = on
        // 화면이 돌 때 아직 그려지지 않은 자리가 하얗게 번쩍이지 않게, 전체 화면 동안에는 엔진의 바탕을 검게 해요.
        val ground = if (on) android.graphics.Color.BLACK else core.blank(core.local.value.dark)
        window.decorView.allViews.filterIsInstance<GeckoView>().forEach { it.session?.compositorController?.clearColor = ground }
        if (!on && core.local.value.mine.clean) clean(true)
        window(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, on || ui.awake)
    }

    private val opener = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null && !look(u, nameOf(u), contentResolver.getType(u))) core.browser.note(L("PDF와 텍스트 파일을 열 수 있어요")) }
    /** 폰에 있는 PDF와 글을 골라서 열어요. */
    fun pick() = opener.call(arrayOf("application/pdf", "text/*", "application/octet-stream"), core.browser)

    private val folder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) keep(u) }
    /** 받을 폴더를 골라요. */
    fun folder() { runCatching { folder.launch(null) }.onFailure { core.browser.note(L("폴더를 고를 수 없어요")) } }
    /** 고른 폴더를 앞으로도 쓸 수 있게 해요. null이면 폰의 다운로드 폴더로 돌아가요. 전에 고른 폴더에 받은 파일도 계속 열려야 해서, 그 폴더의 허락은 놓지 않아요. */
    fun keep(u: android.net.Uri?) {
        if (u != null) runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }.onFailure { core.browser.note(L("이 폴더에는 저장할 수 없어요")); return }
        core.browser.set { it.copy(mine = it.mine.copy(folder = u?.toString().orEmpty())) }
    }

    fun leaveFullscreen() = full.onBackPressed()

    /** 화면을 꽉 채우려고 시계 줄을 숨겨요. 쓸어내리면 잠깐 보여요. */
    private fun clean(on: Boolean) = WindowInsetsControllerCompat(window, window.decorView).run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) hide(WindowInsetsCompat.Type.statusBars()) else show(WindowInsetsCompat.Type.statusBars())
    }

    // ---- 도구 ----

    fun awake(on: Boolean) { ui.awake = on; window(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, on || ui.full) }

    /** 페이지 처음부터 끝까지를 그림 한 장으로 저장해요. */
    fun capture(id: String) {
        val tab = core.browser.live(id) ?: return; core.browser.note(L("페이지를 캡처하고 있어요"))
        core.scope.launch {
            val data = core.page.capture() ?: run { core.browser.note(L("캡처하지 못했어요")); return@launch }
            runCatching { core.shelf.save(core.shelf.clean(tab.content.title.ifBlank { host(tab.content.url) }) + " ${core.shelf.stamp()}.jpg", "image/jpeg", tab.content.url, tab.content.private) { it.write(data) } }
                .onSuccess { d -> core.browser.notes.tryEmit(Note(L("캡처를 저장했어요"), { open(d) }, L("열기"))) }.onFailure { Log.w(it); core.browser.note(L("저장하지 못했어요")) }
        }
    }

    private var heard: ((String) -> Unit)? = null
    private val hear = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard?.invoke(it) }; heard = null }
    fun listen(done: (String) -> Unit) {
        heard = done
        runCatching { hear.launch(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)) }.onFailure { core.browser.note(L("이 폰에 음성 입력 앱이 없어요")) }
    }

    /** 이 주소를 다른 앱에서 열어요. */
    fun elsewhere(url: String, type: String? = null) {
        val view = Intent(Intent.ACTION_VIEW).apply { if (type != null) setDataAndType(android.net.Uri.parse(url), type) else data = android.net.Uri.parse(url); if (url.startsWith("content:")) addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        runCatching { startActivity(Intent.createChooser(view, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(componentName))) }.onFailure { core.browser.note(L("열 수 있는 앱이 없어요")) }
    }

    /** 폰 홈 화면에 이 페이지의 아이콘을 만들어요. */
    fun shortcut(id: String) {
        val c = core.browser.live(id)?.content?.takeIf { it.url.startsWith("http") } ?: return
        if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(this)) { core.browser.note(L("이 폰의 홈 화면은 아이콘 추가를 받지 않아요")); return }
        val icon = c.icon?.let { i ->
            val n = 216; val out = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888); val at = 62
            android.graphics.Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(i, null, android.graphics.Rect(at, at, n - at, n - at), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
            androidx.core.graphics.drawable.IconCompat.createWithAdaptiveBitmap(out)
        } ?: androidx.core.graphics.drawable.IconCompat.createWithResource(this, R.mipmap.ic_launcher)
        val go = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(c.url), this, MainActivity::class.java)
        androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(this, androidx.core.content.pm.ShortcutInfoCompat.Builder(this, c.url).setShortLabel(c.title.ifBlank { host(c.url) }.take(24)).setIcon(icon).setIntent(go).build(), null)
    }

    val keys by lazy { com.timmnery.enso.ui.Keys(ui, this) }
    override fun onProvideKeyboardShortcuts(data: MutableList<android.view.KeyboardShortcutGroup>, menu: android.view.Menu?, deviceId: Int) { data += keys.list(); super.onProvideKeyboardShortcuts(data, menu, deviceId) }

    /** 음량 버튼으로 페이지 넘기기. 소리가 나오는 중이면 원래대로 음량을 바꿔요. */
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        if (keys.take(e)) return true
        val way = when (e.keyCode) { android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> "down"; android.view.KeyEvent.KEYCODE_VOLUME_UP -> "up"; else -> null }
        if (way == null || !core.local.value.mine.keys || ui.covered || ui.drawer || ui.full || core.browser.current == null || getSystemService(android.media.AudioManager::class.java).isMusicActive) return super.dispatchKeyEvent(e)
        if (e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount % 4 == 0) core.page.tell("scroll", "to" to way)
        return true
    }

    /** 배경이 밝으면 시계와 배터리를 어둡게 그려요. */
    fun bars(dark: Boolean) = WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }

    fun notices() { if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != 0) noticeAsk.launch(Manifest.permission.POST_NOTIFICATIONS) }

    /** 받은 파일을 열어요. 여기서 볼 수 있는 파일은 여기서, 나머지는 다른 앱으로 열어요. */
    fun open(got: mozilla.components.browser.state.state.content.DownloadState, elsewhere: Boolean = false) { lifecycleScope.launch { show(core.loads.tidy(got), elsewhere) } }
    private fun show(d: mozilla.components.browser.state.state.content.DownloadState, elsewhere: Boolean) {
        val there = core.downloadFiles.there(d)
        if (!elsewhere) core.downloadFiles.findShareableDownloadFileUri(d.fileName, d.directoryPath)?.let { if (look(it, d.fileName.orEmpty(), d.contentType)) return }
        val ok = there && core.downloadFiles.openFile(d.fileName, d.directoryPath, core.downloadFiles.getSafeContentType(d.fileName, d.contentType, null))
        if (!ok) core.browser.note(if (there) L("이 파일을 열 앱이 없어요") else L("파일이 지워졌거나 옮겨졌어요"))
    }

    /** 지문이나 화면 잠금으로 본인인지 확인해요. */
    /** 앱 잠금을 풀어요. */
    fun enter() = unlock(L("엔소 잠금 해제")) { core.guard.locked.value = false; if (core.browser.secret.value) core.guard.sealed.value = false }

    /** 비밀 탭이 잠겨 있으면 풀고 나서 해요. 보던 비밀 탭 때문에 앱을 막 풀었으면 두 번 묻지 않아요. */
    private fun secretly(done: () -> Unit) = if (!core.browser.veiled) done() else unlock(L("비밀 탭 잠금 해제")) { core.guard.sealed.value = false; done() }

    /** 비밀 탭이 잠기면 그 위에 떠 있던 메뉴와 화면도 치워요. */
    private fun veil() {
        val b = core.browser; if (!b.veiled) return
        b.glance.value?.let(b::live)?.let { if (it.content.private) b.closeGlance() }
        if (!b.secret.value) return
        val s = ui.sheet; ui.sheet = null; if (s is Sheet.Download) s.no(); if (s is Sheet.Permission) s.done(false)
        ui.screens.removeAll { it != Screen.Welcome }; if (ui.full) leaveFullscreen()
    }

    fun unlock(title: String = L("스페이스 잠금"), no: () -> Unit = {}, done: () -> Unit) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done()
            override fun onAuthenticationError(code: Int, text: CharSequence) { if (code == BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL || code == BiometricPrompt.ERROR_NO_BIOMETRICS) core.browser.note(L("폰에 화면 잠금을 먼저 설정해 주세요")); no() }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
    }

    private val picker = object : LoginDelegate {
        override val loginPickerView = Bar<Login> { ui.logins = it }
    }
    fun pick(login: Login) {
        fun fill() { picker.loginPickerView.selectablePromptListener?.onOptionSelect(login) }
        if (core.local.value.safe.askFill) unlock(L("비밀번호 채우기"), done = ::fill) else fill()
    }

    /** 카드. 고르면 지문을 확인한 다음에 넣어요. */
    private val cards = object : CreditCardDelegate {
        override val creditCardPickerView = Bar<CreditCardEntry> { ui.cards = it }
        override val onSelectCreditCard = {
            if (core.local.value.safe.askCard) unlock(L("카드 채우기"), { prompts.onBiometricResult(false) }) { prompts.onBiometricResult(true) } else prompts.onBiometricResult(true)
        }
    }
    fun pick(card: CreditCardEntry) { cards.creditCardPickerView.selectablePromptListener?.onOptionSelect(card) }

    private val places = object : AddressDelegate {
        override val addressPickerView = Bar<Address> { ui.places = it }
        override val onManageAddresses = { }
    }
    fun pick(address: Address) { places.addressPickerView.selectablePromptListener?.onOptionSelect(address); core.wallet.finish(address) }

    private fun extension(r: WebExtensionPromptRequest?) {
        fun done() = core.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
        fun name(e: mozilla.components.concept.engine.webextension.WebExtension) = e.getMetadata()?.name ?: e.id
        when (r) {
            null -> Unit
            is WebExtensionPromptRequest.AfterInstallation.Permissions.Required -> {
                fun answer(ok: Boolean) { r.onConfirm(PermissionPromptResponse(isPermissionsGranted = ok, isPrivateModeGranted = ok, isTechnicalAndInteractionDataGranted = false)); done() }
                // 광고 차단은 처음 화면이나 설정에서 이미 켜겠다고 했으니 다시 묻지 않아요.
                if (r.extension.id == Blocker.ID && core.local.value.adblock || r.extension.id in core.shop.trusted) answer(true) else ui.sheet = Sheet.Permission(name(r.extension), r.permissions + r.origins, ::answer)
            }
            is WebExtensionPromptRequest.AfterInstallation.Permissions.Optional -> ui.sheet = Sheet.Permission(name(r.extension), r.permissions + r.origins) { r.onConfirm(it); done() }
            is WebExtensionPromptRequest.AfterInstallation.PostInstallation -> { if (r.extension.id == Blocker.ID) core.blocker.turned(true) else if (r.extension.id !in core.shop.trusted) core.browser.note(L("‘{0}’을 설치했어요. 메뉴의 ‘확장 프로그램’에서 쓸 수 있어요", name(r.extension))); done() }
            is WebExtensionPromptRequest.BeforeInstallation.InstallationFailed -> done()
            else -> done()
        }
    }
}

/** 키보드 위에 고를 것을 띄우는 자리. 화면은 [Ui]가 그려요. */
private class Bar<T>(private val show: (List<T>) -> Unit) : AutocompletePrompt<T> {
    override var selectablePromptListener: SelectablePromptView.Listener<T>? = null
    override var isPromptDisplayed = false; private set
    override fun populate(options: List<T>) = show(options)
    override fun showPrompt() { isPromptDisplayed = true }
    override fun hidePrompt() { isPromptDisplayed = false; show(emptyList()) }
}
