package com.timmnery.enso

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationManagerCompat
import com.timmnery.enso.core.SyncState
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mozilla.components.browser.engine.gecko.GeckoEngine
import mozilla.components.browser.engine.gecko.autofill.GeckoAutocompleteStorageDelegate
import mozilla.components.browser.engine.gecko.fetch.GeckoViewFetchClient
import mozilla.components.browser.icons.BrowserIcons
import mozilla.components.browser.session.storage.SessionStorage
import mozilla.components.browser.state.action.ExtensionsProcessAction
import mozilla.components.browser.state.action.SystemAction
import mozilla.components.browser.state.engine.EngineMiddleware
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.browser.storage.sync.PlacesBookmarksStorage
import mozilla.components.browser.storage.sync.PlacesHistoryStorage
import mozilla.components.concept.engine.DefaultSettings
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.mediaquery.PreferredColorScheme
import mozilla.components.browser.engine.gecko.permission.GeckoSitePermissionsStorage
import mozilla.components.feature.addons.AddonManager
import mozilla.components.feature.addons.amo.AMOAddonsProvider
import mozilla.components.feature.addons.update.DefaultAddonUpdater
import mozilla.components.feature.addons.update.GlobalAddonDependencyProvider
import mozilla.components.browser.state.engine.middleware.SessionPrioritizationMiddleware
import mozilla.components.browser.state.engine.middleware.TranslationsMiddleware
import mozilla.components.feature.app.links.AppLinksUseCases
import mozilla.components.feature.contextmenu.ContextMenuUseCases
import mozilla.components.support.utils.DefaultDateTimeProvider
import mozilla.components.feature.downloads.DefaultFileSizeFormatter
import mozilla.components.feature.downloads.DownloadEstimator
import mozilla.components.feature.downloads.DownloadMiddleware
import mozilla.components.feature.downloads.DownloadsUseCases
import mozilla.components.feature.media.MediaSessionFeature
import mozilla.components.feature.media.middleware.LastMediaAccessMiddleware
import mozilla.components.feature.media.middleware.RecordingDevicesMiddleware
import mozilla.components.feature.prompts.PromptMiddleware
import mozilla.components.feature.prompts.file.FileUploadsDirCleaner
import mozilla.components.feature.prompts.file.FileUploadsDirCleanerMiddleware
import mozilla.components.feature.readerview.ReaderViewMiddleware
import mozilla.components.feature.session.HistoryDelegate
import mozilla.components.feature.session.SessionUseCases
import mozilla.components.feature.session.middleware.LastAccessMiddleware
import mozilla.components.feature.sitepermissions.OnDiskSitePermissionsStorage
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.feature.webcompat.WebCompatFeature
import mozilla.components.lib.dataprotect.SecureAbove22Preferences
import mozilla.components.service.sync.logins.GeckoLoginStorageDelegate
import mozilla.components.service.sync.logins.SyncableLoginsStorage
import mozilla.components.support.AppServicesInitializer
import mozilla.components.support.base.android.NotificationsDelegate
import mozilla.components.support.base.log.Log
import mozilla.components.support.base.log.sink.AndroidLogSink
import mozilla.components.support.base.worker.Frequency
import mozilla.components.support.rusthttp.RustHttpConfig
import mozilla.components.support.webextensions.WebExtensionSupport
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/** 앱 전체에서 하나씩만 있는 것들. */
class Core(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.log(Log.Priority.ERROR, "enso", e, "background") })
    private val dir = File(app.filesDir, "side").apply { mkdirs() }

    // ---- 이 폰의 데이터 ----
    /** 파일은 엔진을 준비하는 동안 옆에서 읽어요. */
    private fun <T> early(read: () -> T): Lazy<T> { val job = java.util.concurrent.FutureTask(read); Thread(job, "early").start(); return lazy { job.get() } }
    val sideFile = Saved(dir, "side", { s: SyncState -> s.toJson().toString() }, { SyncState.fromJson(Json.parseToJsonElement(it).jsonObject) })
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val localFile = Saved(dir, "local", { v: Local -> json.encodeToString(Local.serializer(), v) }, { json.decodeFromString(Local.serializer(), it) })
    val side: MutableStateFlow<SyncState> by early { MutableStateFlow(sideFile.load() ?: SyncState.fresh(L("스페이스"))) }
    val local: MutableStateFlow<Local> by early { MutableStateFlow((localFile.load() ?: Local()).let { l ->
        // 메뉴를 직접 고쳐 둔 사람에게도 나중에 생긴 비밀 탭과 스크랩 버튼을 한 번 넣어 줘요. 그 뒤에 빼면 다시 넣지 않아요.
        listOf("secret", "scrap").fold(l) { all, id -> if (id in all.offered) all else all.copy(offered = all.offered + id, mine = if (id in all.mine.menu) all.mine else all.mine.copy(menu = all.mine.menu + id)) }
    }) }

    suspend fun saveNow() { sideFile.save(side.value); localFile.save(local.value); hush.now() }

    /** 백업 파일의 내용. 계정 정보와 비밀번호는 넣지 않아요. */
    fun backup(): String = kotlinx.serialization.json.buildJsonObject {
        put("app", kotlinx.serialization.json.JsonPrimitive("enso")); put("version", kotlinx.serialization.json.JsonPrimitive(1))
        put("side", side.value.forgetServer().copy(account = null, syncId = null).toJson()); put("local", json.encodeToJsonElement(Local.serializer(), local.value))
    }.toString()

    fun restore(text: String): Boolean = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val library = SyncState.fromJson(o["side"]!!.jsonObject).library; require(library.spaces.isNotEmpty())
        val saved = o["local"]?.let { json.decodeFromJsonElement(Local.serializer(), it) }
        replace(library)
        if (saved != null) local.value = saved.copy(welcomed = true, adblock = local.value.adblock, ads = saved.ads.copy(strong = local.value.ads.strong))
    }.isSuccess

    /** 탭 목록을 통째로 바꿔요. 없어진 것을 지운 것으로 치지 않아서, 다른 기기의 탭은 지워지지 않아요. */
    fun replace(library: com.timmnery.enso.core.Library) { side.value = side.value.copy(library = library.copy(tombs = emptySet())); browser.afterSync() }

    // ---- 엔진 ----
    private val runtime by lazy {
        GeckoRuntime.create(app, GeckoRuntimeSettings.Builder().aboutConfigEnabled(true).consoleOutput(BuildConfig.TEST)
            // 광고 차단 같은 확장을 따로 돌려요. 화면을 그리는 일과 한자리에서 돌면 페이지가 뜰 때 손놀림이 끊겨요.
            .extensionsProcessEnabled(true).build())
    }
    val client by lazy { GeckoViewFetchClient(app, runtime) }
    val history = lazy { PlacesHistoryStorage(app) }
    val bookmarks = lazy { PlacesBookmarksStorage(app) }
    private val securePrefs = lazy { SecureAbove22Preferences(app, "key_store") }
    val logins = lazy { SyncableLoginsStorage(app, securePrefs) }

    val engine: Engine by lazy {
        val settings = DefaultSettings(
            requestInterceptor = Interceptor(app) { browser },
            historyTrackingDelegate = HistoryDelegate(history),
            supportMultipleWindows = true,
            remoteDebuggingEnabled = BuildConfig.TEST,
            trackingProtectionPolicy = Guard.policy(local.value.safe.shield, local.value.light),
            useContentBlockingDatabase = true,
            loginAutofillEnabled = true,
            fontInflationEnabled = false,
            automaticFontSizeAdjustment = false,
            forceUserScalableContent = true,
            queryParameterStrippingPrivateBrowsing = true,
            downloadDelegate = downloadFiles,
        )
        GeckoEngine(app, settings, runtime)
    }

    val notifications by lazy { NotificationsDelegate(NotificationManagerCompat.from(app)) }
    val downloadFiles by lazy { Files(app) { local.value.mine.folder } }
    val uploads by lazy { FileUploadsDirCleaner(scope) { app.cacheDir } }
    val permissions by lazy { GeckoSitePermissionsStorage(runtime, OnDiskSitePermissionsStorage(app, coroutineScope = scope)) }
    val sizes by lazy { DefaultFileSizeFormatter(app) }
    val estimator by lazy { DownloadEstimator(DefaultDateTimeProvider()) }

    val store: BrowserStore by lazy {
        BrowserStore(
            middleware = listOf(
                SideMiddleware { browser },
                DownloadMiddleware(app, DownloadService::class.java, { false }, downloadFiles),
                ReaderViewMiddleware(), LastAccessMiddleware(), LastMediaAccessMiddleware(), PromptMiddleware(scope),
                FileUploadsDirCleanerMiddleware(uploads), RecordingDevicesMiddleware(app, notifications, scope),
                TranslationsMiddleware(engine, scope) { true },
                // 보고 있는 탭을 안드로이드가 먼저 내리지 않게 해요. 내려가면 돌아왔을 때 새로고침돼요.
                SessionPrioritizationMiddleware(),
            ) + EngineMiddleware.create(engine),
        )
    }
    val icons by lazy { BrowserIcons(app, client, preparers = listOf(Known(app))) }
    val tabs by lazy { TabsUseCases(store) }
    val sessions by lazy { SessionUseCases(store) }
    val menus by lazy { ContextMenuUseCases(store) }
    val downloads by lazy { DownloadsUseCases(store, downloadFiles) }
    val appLinks by lazy { AppLinksUseCases(app) }
    val addons by lazy {
        AddonManager(store, engine, AMOAddonsProvider(app, client, collectionName = "Extensions-for-Android", collectionUser = "mozilla", maxCacheAgeInMinutes = 24 * 60),
            updater)
    }
    private val updater by lazy { DefaultAddonUpdater(app, Frequency(12, TimeUnit.HOURS), store) }
    val browser: Browser by lazy { Browser(this) }
    val account: Account by lazy { Account(app, this) }
    val scraps by lazy { Scraps(this) }
    val blocker by lazy { Blocker(this) }
    val sieve by lazy { Sieve(this) }
    val boosts by lazy { Boosts(this) }
    val guard by lazy { Guard(this) }
    val feeds by lazy { Feeds(this) }
    val page by lazy { Page(this) }
    val halt by lazy { Halt(this) }
    val stay = com.timmnery.enso.ui.Stay()
    /** 페이지가 방금 누른 단축키를 직접 썼는지 알려 줄 때. */
    var key: ((Boolean) -> Unit)? = null
    val shelf by lazy { Shelf(this) }
    val voice by lazy { Voice(this) }
    val move by lazy { Move(this) }
    val shop by lazy { Shop(this) }
    val push by lazy { Push(this) }
    val loads by lazy { Loads(this) }
    val tongue by lazy { Tongue(this) }
    val faces by lazy { Faces(this) }
    val wallet by lazy { Wallet(this, securePrefs) }
    val fills by lazy { Fills(app, scope, { local.value.safe.fill }, { id, way -> browser.set { it.copy(safe = it.safe.copy(fill = it.safe.fill + (id to way))) } }, browser::note, page::fill, page::next) }
    /** 설치한 확장이 스스로 최신 버전이 되게 해요. */
    fun updates(found: List<mozilla.components.concept.engine.webextension.WebExtension>) = updater.registerForFutureUpdates(found)
    private val hush by lazy { Hush(this, app.noBackupFilesDir) }
    private val sessionFile by lazy { SessionStorage(app, engine, applicationScope = scope) }

    fun start() {
        Log.addSink(AndroidLogSink("enso"))
        Log.logLevel = if (BuildConfig.TEST) Log.Priority.DEBUG else Log.Priority.WARN
        AppServicesInitializer.init(AppServicesInitializer.Config(null))
        RustHttpConfig.setClient(lazy { client })
        faces.ready()
        engine.warmUp()
        sideFile.follow(scope, side)
        localFile.follow(scope, local)
        icons.install(engine, store)
        WebCompatFeature.install(engine)
        boosts.install()
        guard.start(); halt.start()
        GlobalAddonDependencyProvider.initialize(addons, updater) { Log.log(Log.Priority.WARN, "enso", it, "addon update") }
        WebExtensionSupport.initialize(engine, store,
            onNewTabOverride = { _, session, url, _, _ -> tabs.addTab(url = url, selectTab = true, engineSession = session) },
            onCloseTabOverride = { _, id -> tabs.removeTab(id) },
            onSelectTabOverride = { _, id -> browser.select(id) },
            onUpdatePermissionRequest = updater::onUpdatePermissionRequest,
            onExtensionsLoaded = { found -> updater.registerForFutureUpdates(found) },
        )
        MediaSessionFeature(app, MediaService::class.java, store).start()
        scope.launch {
            guard.ready()
            browser.restore(sessionFile)
            hush.restore(); hush.follow()
            sessionFile.autoSave(store).periodicallyInForeground(30, TimeUnit.SECONDS).whenGoingToBackground().whenSessionsChange()
        }
        downloads.restoreDownloads()
        // 확장이 도는 자리가 자꾸 멈추면 엔진이 다시 켜기를 그만둬요. 광고 차단이 꺼진 채로 남지 않게 몇 번은 다시 켜요.
        scope.launch { var left = 3; store.stateFlow.map { it.showExtensionsProcessDisabledPrompt }.distinctUntilChanged().collect { off ->
            if (off) { store.dispatch(ExtensionsProcessAction.ShowPromptAction(false)); if (left-- > 0) store.dispatch(ExtensionsProcessAction.EnabledAction) else browser.note(L("확장 프로그램이 멈췄어요. 엔소를 껐다 켜 주세요")) }
        } }
        scope.launch { local.map { it.dark }.distinctUntilChanged().collect { d ->
            engine.settings.clearColor = blank(d)
            engine.settings.preferredColorScheme = when (d) { null -> PreferredColorScheme.System; true -> PreferredColorScheme.Dark; false -> PreferredColorScheme.Light }
            AppCompatDelegate.setDefaultNightMode(when (d) { null -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM; true -> AppCompatDelegate.MODE_NIGHT_YES; false -> AppCompatDelegate.MODE_NIGHT_NO })
        } }
        scope.launch { local.map { it.mine.text }.distinctUntilChanged().collect { n ->
            if (n == 0) engine.settings.automaticFontSizeAdjustment = true
            else { engine.settings.automaticFontSizeAdjustment = false; engine.settings.fontSizeFactor = n / 100f }
        } }
        runtime.autocompleteStorageDelegate = GeckoAutocompleteStorageDelegate(wallet.delegate, GeckoLoginStorageDelegate(logins, isLoginAutofillEnabled = { true }), scope)
        wallet.start()
        account.start()
        blocker.ensure()
        sieve.start()
        faces.start()
    }

    /** 첫 화면을 그리는 데 필요 없는 준비. 화면을 열 때는 첫 화면이 뜬 다음에 하나씩, 화면 없이 깨어났으면 바로 해요. */
    private var rest = false
    var opening = false
    val drawn = kotlinx.coroutines.CompletableDeferred<Unit>()
    fun later() {
        if (rest) return; rest = true
        push.start()
        for (go in listOf(loads::start, account::begin, tongue::start, feeds::start)) scope.launch { go() }
    }

    /** 페이지가 아직 아무것도 그리지 않은 자리의 색. 어두운 화면에서 하얗게 번쩍이지 않게 해요. */
    fun blank(dark: Boolean?): Int = if (dark ?: (app.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES)) 0xFF1C1C1F.toInt() else 0xFFFFFFFF.toInt()

    /** 화면이 뜬 다음에, 곧 쓸 것들을 미리 열어 둬요. 그래야 주소창을 처음 눌렀을 때 바로 떠요. */
    private var warm = false
    fun ready() {
        if (warm) return; warm = true
        val main = android.os.Handler(app.mainLooper)
        android.view.Choreographer.getInstance().postFrameCallback { main.post { drawn.complete(Unit); later() } }
        scope.launch {
            kotlinx.coroutines.delay(1_200)
            kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { history.value.warmUp() }.onFailure { Log.log(Log.Priority.WARN, "enso", it, "history") }; runCatching { bookmarks.value.warmUp() }.onFailure { Log.log(Log.Priority.WARN, "enso", it, "bookmarks") } }
        }
    }

    /** 페이지를 그릴 화면을 만들어요. */
    fun page(context: android.content.Context) = mozilla.components.browser.engine.gecko.PageView.into(engine.createView(context), engine.settings.preferredColorScheme)

    /** 새 탭을 곧 열 것 같을 때 미리 준비해요. 주소를 알면 그 사이트에 먼저 연결해 둬요. 비밀 탭에서는 하지 않아요. */
    fun soon(url: String? = null, tab: Boolean = false) {
        if (browser.secret.value) return
        if (tab) runCatching { engine.speculativeCreateSession(false, browser.lib[browser.space]?.str("containerGuid")) }
        if (url?.startsWith("https://") == true) runCatching { engine.speculativeConnect(url) }
    }

    fun trim(level: Int) {
        store.dispatch(SystemAction.LowMemoryAction(level))
        icons.onTrimMemory(level)
    }
}
