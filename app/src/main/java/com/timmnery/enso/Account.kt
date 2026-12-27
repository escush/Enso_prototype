package com.timmnery.enso

import android.app.Application
import android.os.Build
import com.timmnery.enso.core.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mozilla.components.browser.state.action.CustomTabListAction
import mozilla.components.browser.state.selector.findCustomTab
import mozilla.components.browser.state.state.CustomTabConfig
import mozilla.components.browser.state.state.createCustomTab
import mozilla.components.concept.sync.AccountObserver
import mozilla.components.concept.sync.AuthFlowError
import mozilla.components.concept.sync.AuthType
import mozilla.components.concept.sync.DeviceConfig
import mozilla.components.concept.sync.DeviceType
import mozilla.components.concept.sync.FxAEntryPoint
import mozilla.components.concept.sync.OAuthAccount
import mozilla.components.concept.sync.PeriodicSyncConfig
import mozilla.components.concept.sync.Profile
import mozilla.components.concept.sync.SyncConfig
import mozilla.components.concept.sync.SyncEngine
import mozilla.appservices.fxaclient.FxaServer
import mozilla.components.service.fxa.FxaService
import mozilla.components.service.fxa.ServerConfig
import mozilla.components.service.fxa.manager.FxaAccountManager
import mozilla.components.service.fxa.manager.SCOPE_PROFILE
import mozilla.components.service.fxa.manager.SCOPE_SESSION
import mozilla.components.service.fxa.manager.SCOPE_SYNC
import mozilla.components.service.fxa.manager.SyncEnginesStorage
import mozilla.components.service.fxa.sync.GlobalSyncableStoreProvider
import mozilla.components.service.fxa.sync.SyncReason

/** 화면에 보여줄 동기화 상태. */
data class SyncView(
    val signedIn: Boolean = false, val email: String? = null, val needsLogin: Boolean = false,
    val busy: Boolean = false, val result: SyncResult? = null, val error: String? = null,
    /** 설정을 맞춘 결과. 맞추지 않기로 했으면 null이에요. */
    val prefs: PrefResult? = null,
)

private object Entry : FxAEntryPoint { override val entryName = "enso" }

/**
 * 계정 연결과 동기화.
 *
 * 로그인, 방문 기록, 북마크, 비밀번호, 카드, 주소는 모질라가 만든 부품이 맡고, 스페이스와 탭은 [SpacesSync]가 맡아요.
 * 계정 비밀번호는 모질라 로그인 페이지에만 입력하고 앱은 받지 않아요.
 */
class Account(private val app: Application, private val core: Core) : SyncHost {
    val view = MutableStateFlow(SyncView())
    private val lock = Mutex()
    private var loop: Job? = null
    /** 연결되어 있는지 알게 되면 끝나요. */
    private val known = Job()

    val server = ServerConfig(FxaServer.Release, CLIENT_ID, REDIRECT)
    val manager by lazy {
        FxaAccountManager(
            app, server,
            DeviceConfig(name = L("{0} · 엔소", Build.MODEL), type = DeviceType.MOBILE, capabilities = emptySet(), secureStateAtRest = true),
            SyncConfig(setOf(SyncEngine.History, SyncEngine.Bookmarks, SyncEngine.Passwords, SyncEngine.CreditCards, SyncEngine.Addresses), PeriodicSyncConfig(periodMinutes = 240)),
            applicationScopes = setOf(SCOPE_SYNC, SCOPE_PROFILE, SCOPE_SESSION),
        )
    }

    override fun update(change: (SyncState) -> SyncState): SyncState = core.side.updateAndGet(change)

    /** 개발용 앱에서만: 진짜 계정 대신 시험 서버를 써요. */
    private val test: SyncAuth? by lazy {
        if (!BuildConfig.TEST) null else runCatching {
            Json.parseToJsonElement(File(app.filesDir, "test-sync.json").readText()).jsonObject.let { SyncAuth(it.str("kid")!!, it.str("token")!!, it.str("key")!!, it.str("server")!!) }
        }.getOrNull()
    }

    @OptIn(FlowPreview::class)
    fun start() {
        GlobalSyncableStoreProvider.configureStore(SyncEngine.History to core.history)
        GlobalSyncableStoreProvider.configureStore(SyncEngine.Bookmarks to core.bookmarks)
        GlobalSyncableStoreProvider.configureStore(SyncEngine.Passwords to core.logins, lazy { core.logins.value.crypto })
        GlobalSyncableStoreProvider.configureStore(SyncEngine.CreditCards to core.wallet.store, lazy { core.wallet.store.value.crypto })
        GlobalSyncableStoreProvider.configureStore(SyncEngine.Addresses to core.wallet.store)
        // 목록이 바뀌면 조금 기다렸다가 올려요.
        core.scope.launch { core.side.map { it.library }.distinctUntilChanged { a, b -> a === b }.drop(1).debounce(4_000).collect { if (view.value.signedIn && core.side.value.changes().size > 0) sync() } }
        // 젠과 함께 쓰는 설정을 바꿨을 때도 올려요.
        core.scope.launch {
            combine(core.local, core.side) { l, s -> core.settings.mine(l, s.syncsNormalTabs) }.distinctUntilChanged().drop(1).debounce(4_000)
                .collect { now -> val base = core.settings.prefState.base; if (view.value.signedIn && core.local.value.tune && base != null && now.any { (k, v) -> k in base && base[k] != v }) sync() }
        }
    }

    /** 저장해 둔 연결을 되살려요. 첫 화면이 뜬 다음에 해요. */
    fun begin() {
        if (test != null) { view.update { it.copy(signedIn = true, email = L("시험용")) }; known.complete() }
        else {
            manager.register(object : AccountObserver {
                override fun onReady(authenticatedAccount: OAuthAccount?) { if (authenticatedAccount != null) joined() }
                override fun onAuthenticated(account: OAuthAccount, authType: AuthType) { closeLogin(); joined(); sync() }
                override fun onProfileUpdated(profile: Profile) { view.update { it.copy(email = profile.email) } }
                override fun onLoggedOut() { view.value = SyncView() }
                override fun onAuthenticationProblems() { view.update { it.copy(needsLogin = true) } }
                override fun onFlowError(error: AuthFlowError) { core.browser.note(L("연결하지 못했어요. 잠시 뒤 다시 해 주세요")) }
            })
            core.scope.launch { try { manager.start() } finally { known.complete() } }
        }
    }

    private fun joined() = view.update { it.copy(signedIn = true, needsLogin = false, email = manager.accountProfile()?.email ?: it.email) }

    /** 앱을 보는 동안에는 5분마다, 다시 돌아올 때마다 맞춰요. */
    fun foreground(on: Boolean) {
        loop?.cancel()
        loop = if (!on) { if (view.value.signedIn && core.side.value.changes().size > 0) sync(); null }
        else core.scope.launch { delay(800); known.join(); if (now() - marked > 5 * 60_000) marks(all = true); while (true) { if (view.value.signedIn) sync(); delay(5 * 60_000) } }
    }

    /** @param settings PC 젠에서 꺼져 있는 설정 동기화를 켤지. PC에서도 함께 켜져요. */
    fun sync(turnOn: Boolean = false, user: Boolean = false, settings: Boolean = false): Job = core.scope.launch {
        if (!lock.tryLock()) return@launch
        val mine = core.side.value.let { s -> if (s.joining) s.library.tabs.map { it.id }.toSet() else null }
        try {
            view.update { it.copy(busy = true, error = null) }
            val auth = test ?: auth()
            if (auth == null) { view.update { it.copy(needsLogin = true) }; return@launch }
            val result = withContext(Dispatchers.IO) {
                try { exchange(auth, turnOn, settings) }
                catch (e: SyncAuthException) {
                    if (test != null) throw e
                    manager.authenticatedAccount()?.authErrorDetected()
                    exchange(auth() ?: throw e, turnOn, settings)
                }
            }
            core.browser.afterSync()
            view.update { it.copy(result = result.first, prefs = result.second, needsLogin = false) }
            // 처음에는 젠의 목록을 그대로 가져와요. 폰에만 있던 탭이 어디로 갔는지 알려 줘요.
            if (mine != null && !core.side.value.joining) {
                val kept = core.side.value.library.let { l -> l.tabs.count { it.id in mine && l[l.spaceOf(it.id)]?.mobile == true } }
                core.browser.note(if (kept > 0) L("PC 젠의 목록을 가져왔어요. 폰에 있던 탭 {0}개는 모바일 스페이스에 있어요", kept) else L("PC 젠의 목록을 가져왔어요"))
            }
            if (test == null && (user || turnOn)) manager.syncNow(SyncReason.User)
        } catch (e: SyncAuthException) { view.update { it.copy(needsLogin = true) }
        } catch (e: SyncServerException) { view.update { it.copy(error = L("서버가 바빠요. 잠시 뒤 다시 맞출게요")) }
        } catch (e: SyncException) { Log.w(e); view.update { it.copy(error = L("동기화 데이터를 읽지 못했어요 ({0})", e.message)) }
        } catch (e: IOException) { view.update { it.copy(error = L("인터넷에 연결되지 않았어요")) }
        } finally { view.update { it.copy(busy = false) }; lock.unlock() }
    }

    /**
     * 탭 목록을 먼저 맞추고, 그다음에 설정을 맞춰요. 설정에서 문제가 생겨도 탭 목록은 그대로 맞춰져요.
     * 처음 연결할 때만 설정이 먼저예요. 고정하지 않은 탭까지 맞출지를 젠이 정한 대로 알고 시작해야 해서요.
     */
    private fun exchange(auth: SyncAuth, turnOn: Boolean, settings: Boolean): Pair<SyncResult, PrefResult?> {
        val storage = Storage(UrlHttp, auth); val spaces = SpacesSync(this) { Log.d(it) }
        fun prefs() = if (!core.local.value.tune) null else try { PrefsSync(core.settings) { Log.d(it) }.run(storage, auth.syncKey, settings) } catch (e: SyncAuthException) { throw e } catch (e: Exception) { Log.w(e); view.value.prefs }
        if (spaces.claim(storage).joining) { val first = prefs(); return spaces.run(storage, auth.syncKey, turnOn) to first }
        return spaces.run(storage, auth.syncKey, turnOn) to prefs()
    }

    /** 설정을 따로 쓰기로 했을 때. 다시 맞추면 처음처럼 PC 젠이 기준이에요. */
    fun forget() { core.browser.set { it.copy(matched = null) }; view.update { it.copy(prefs = null) } }

    /** 방문 기록, 북마크처럼 종류마다 맞출지. PC 젠의 ‘동기화할 항목’과 같은 자리라서 PC에서도 함께 바뀌어요. */
    fun engines(): Map<SyncEngine, Boolean> = SyncEnginesStorage(app).getStatus()
    fun engine(e: SyncEngine, on: Boolean): Job = core.scope.launch { runCatching { manager.setEngineEnabled(e, on) }.onFailure { Log.w(it) } }

    private var marked = 0L
    private fun now() = android.os.SystemClock.elapsedRealtime() + 5 * 60_000
    /** 북마크를 지금 맞춰요. [all]이면 방문 기록과 비밀번호까지요. 앱이 막 켜졌으면 계정이 준비될 때까지 기다려요. */
    fun marks(all: Boolean = false): Job = core.scope.launch {
        if (test != null) return@launch
        withTimeoutOrNull(20_000) { view.first { it.signedIn } } ?: return@launch
        marked = now()
        // 맞추는 중이면 새로 부탁한 것을 버리기 때문에, 끝나기를 기다렸다가 부탁해요.
        withTimeoutOrNull(60_000) { while (manager.isSyncActive()) delay(500) }
        try { manager.syncNow(SyncReason.User, customEngineSubset = if (all) emptyList() else listOf(SyncEngine.Bookmarks)) } catch (e: IllegalStateException) { Log.w(e) }
    }

    /** PC 젠에 설치된 확장들. 연결되지 않았거나 PC에서 확장 동기화를 껐으면 null이에요. */
    suspend fun addons(): List<com.timmnery.enso.core.PcAddon>? {
        val auth = test ?: auth() ?: return null
        return withContext(Dispatchers.IO) { runCatching { com.timmnery.enso.core.Extras.read(Storage(UrlHttp, auth), auth.syncKey) }.onFailure { if (it is Exception) Log.w(it) else throw it }.getOrNull() }
    }

    private suspend fun auth(): SyncAuth? {
        val account = manager.authenticatedAccount() ?: return null
        val token = account.getAccessToken(SCOPE_SYNC) ?: return null
        val key = token.key ?: return null
        val url = account.getTokenServerEndpointURL() ?: return null
        return SyncAuth(key.kid, token.token, key.k, url)
    }

    // ---- 로그인 화면 ----

    /** [pairing]은 PC 젠의 QR 코드에 들어 있는 주소예요. 없으면 이메일로 로그인해요. */
    suspend fun login(pairing: String? = null): Boolean {
        val url = runCatching { manager.beginAuthentication(pairingUrl = pairing, entrypoint = Entry, authScopes = setOf(SCOPE_SYNC, SCOPE_PROFILE, SCOPE_SESSION), service = FxaService.Sync.identifier) }.getOrNull() ?: return false
        closeLogin()
        core.store.dispatch(CustomTabListAction.AddCustomTabAction(createCustomTab(url, id = LOGIN, config = CustomTabConfig(), source = mozilla.components.browser.state.state.SessionState.Source.Internal.None)))
        return true
    }

    fun closeLogin() { if (core.store.state.findCustomTab(LOGIN) != null) core.store.dispatch(CustomTabListAction.RemoveCustomTabAction(LOGIN)) }

    suspend fun logout() { manager.logout(); update { it.leave() } }

    companion object {
        const val LOGIN = "login"
        // 파이어폭스 안드로이드의 공개 식별자. 모질라 계정은 등록된 앱만 받아서, 파이어폭스 계열 브라우저들이 이 값을 같이 써요.
        private const val CLIENT_ID = "a2270f727f45f648"
        const val REDIRECT = "urn:ietf:wg:oauth:2.0:oob:oauth-redirect-webchannel"
        fun isPairing(text: String) = text.startsWith("https://accounts.firefox.com/pair") && "channel_id=" in text
    }
}

object Log {
    fun d(text: String) { if (BuildConfig.TEST) android.util.Log.d("enso", text) }
    fun w(e: Throwable) { android.util.Log.w("enso", e) }
}
