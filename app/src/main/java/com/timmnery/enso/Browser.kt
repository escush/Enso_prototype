package com.timmnery.enso

import android.content.Intent
import com.timmnery.enso.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import mozilla.components.browser.session.storage.SessionStorage
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.createTab
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.prompt.PromptRequest
import mozilla.components.concept.engine.window.WindowRequest
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import mozilla.components.support.ktx.kotlin.isUrl
import mozilla.components.support.ktx.kotlin.toNormalizedUrl

/** 짧은 알림. [undo]가 있으면 되돌리기 버튼이 붙어요. */
/** 화면 아래에 잠깐 떠 있는 알림. [ms]는 떠 있는 시간. */
class Note(val text: String, val undo: (() -> Unit)? = null, val action: String = L("되돌리기"), val ms: Long = if (undo != null) 5_500 else 3_000)

/** 다른 앱을 열지 물어볼 때. */
class AppAsk(val name: String?, val open: () -> Unit, val fallback: (() -> Unit)?)

/**
 * 사이드바의 탭 목록([Library])과 엔진이 실제로 열어 둔 탭([BrowserState])을 이어 줘요.
 *
 * 목록이 기준이에요. 목록에 있어도 아직 누르지 않은 탭은 엔진에 없고, 고정 탭을 닫으면 엔진에서만 내려가고 목록에는 남아요.
 * 두 쪽의 탭 id는 같아요.
 */
class Browser(private val core: Core) {
    private val side get() = core.side
    val local get() = core.local
    val store get() = core.store
    val lib: Library get() = side.value.library

    /** true면 탭 대신 스페이스 첫 화면을 보여줘요. */
    val home = MutableStateFlow(true)
    /** [home]인 동안, 탭 목록 대신 새 탭 화면을 보여 주는 중이면 true. */
    val fresh = MutableStateFlow(false)
    val glance = MutableStateFlow<String?>(null)
    val secret = MutableStateFlow(false)
    val unlocked = MutableStateFlow<Set<String>>(emptySet())
    val ask = MutableStateFlow<AppAsk?>(null)
    val notes = MutableSharedFlow<Note>(extraBufferCapacity = 8)

    fun edit(change: (Library) -> Library) { side.update { it.copy(library = change(it.library)) } }
    fun set(change: (Local) -> Local) { local.update(change) }
    fun note(text: String, undo: (() -> Unit)? = null) { notes.tryEmit(Note(text, undo)) }

    val space: String get() = local.value.space?.takeIf { lib[it]?.kind == Kind.SPACE } ?: lib.spaces.first().id
    fun live(id: String): TabSessionState? = store.state.findTab(id)
    val current: TabSessionState? get() = if (home.value) null else store.state.selectedTab?.takeUnless { it.content.private && veiled }

    /** 비밀 탭이 잠겨 있어서 아무것도 보여 주면 안 되면 true. 그동안은 보는 탭이 없는 것처럼 굴어서, 주소도 도구도 새지 않아요. */
    val veiled: Boolean get() = core.guard.sealed.value && store.state.tabs.any { it.content.private }

    // ---- 열기와 고르기 ----

    fun go(text: String, newTab: Boolean = true) {
        val url = target(text)
        val now = current
        if (newTab || now == null) open(url) else core.sessions.loadUrl(url, now.id)
    }

    fun target(text: String): String {
        val t = text.trim()
        return if (t.isUrl()) t.toNormalizedUrl() else local.value.search.url.replace("%s", java.net.URLEncoder.encode(t, "UTF-8"))
    }

    fun open(url: String, space: String? = null, background: Boolean = false, parent: String? = null, source: SessionState.Source = SessionState.Source.Internal.NewTab): String {
        if (secret.value) return core.tabs.addTab(url, selectTab = !background, private = true, parentId = parent, source = source)
        val at = space ?: route(url)?.also { if (it != this.space) note(L("‘{0}’에 새 탭이 열렸어요", lib[it]?.str("name"))) } ?: this.space
        val container = lib[at]?.str("containerGuid")
        val id = Library.newTabId()
        edit { it.addTab(url, "", Place(at, before = it.open(at).firstOrNull()?.id), pinned = false, container = container, id = id) }
        store.dispatch(TabListAction.AddTabAction(createTab(url, id = id, contextId = container, parentId = parent, source = source), select = !background))
        if (background) store.dispatch(EngineAction.CreateEngineSessionAction(id))
        return id
    }

    /** 목록에 있는 탭을 화면에 띄워요. 아직 열지 않았으면 그때 열어요. */
    fun select(id: String) {
        if (live(id) == null) {
            val rec = lib[id]?.takeIf { it.isTab } ?: return
            store.dispatch(TabListAction.AddTabAction(createTab(rec.str("url") ?: "about:blank", id = id, title = title(rec), contextId = rec.str("containerGuid")), select = true))
        } else store.dispatch(TabListAction.SelectTabAction(id))
    }

    /** 새 탭 화면을 보여줘요. 보던 탭은 그대로 있어요. */
    fun blank() { closeGlance(); fresh.value = true; home.value = true }

    /** 새 탭 화면을 닫고 보던 탭으로 돌아가요. 돌아갈 탭이 없으면 탭 목록이 나와요. */
    fun unblank() {
        val last = store.state.selectedTab?.takeIf { !it.content.private && !it.id.startsWith(GLANCE) }
        if (last != null) select(last.id) else fresh.value = false
    }

    fun load(id: String) {
        if (live(id) == null) lib[id]?.let { rec -> store.dispatch(TabListAction.AddTabAction(createTab(rec.str("url") ?: "about:blank", id = id, title = title(rec), contextId = rec.str("containerGuid")))) }
    }

    fun title(rec: Rec): String = rec.str("staticLabel")?.ifBlank { null } ?: (if (rec.normal) live(rec.id)?.content?.title?.ifBlank { null } else null) ?: rec.str("title")?.ifBlank { null } ?: rec.str("url").orEmpty().short()

    fun goSpace(id: String) {
        if (lib[id]?.kind != Kind.SPACE) return
        secret.value = false
        set { it.copy(space = id) }
        val last = local.value.last[id]
        if (last != null && live(last) != null && (lib[last]?.essential == true || lib.spaceOf(last) == id)) store.dispatch(TabListAction.SelectTabAction(last)) else home.value = true
    }

    fun secrets(): List<String> = store.state.tabs.filter { it.content.private && !it.id.startsWith(GLANCE) }.map { it.id }

    /** 비밀 탭으로 가요. 열어 둔 비밀 탭이 있으면 마지막에 보던 것을 보여줘요. */
    fun hide() {
        if (secret.value) return
        val last = store.state.tabs.filter { it.content.private && !it.id.startsWith(GLANCE) }.maxByOrNull { it.lastAccess }
        secret.value = true
        if (last != null) select(last.id) else home.value = true
    }

    /** 비밀 탭을 모두 닫아요. */
    fun hushed() {
        glance.value?.let(::live)?.let { if (it.content.private) closeGlance() }
        if (store.state.tabs.any { it.content.private }) core.tabs.removePrivateTabs()
        if (secret.value) { secret.value = false; home.value = true }
    }

    fun stepSpace(by: Int) {
        val all = lib.spaces.map { it.id }
        all.getOrNull(all.indexOf(space) + by)?.let(::goSpace)
    }

    /** 이 스페이스에서 열어 둔 옆 탭으로 넘어가요. */
    fun stepTab(by: Int) {
        val now = current ?: return
        val all = if (now.content.private) secrets()
            else (lib.essentials(space) + (lib.pinned(space) + lib.open(space)).flatMap(::tabsIn)).map { it.id }.filter { live(it) != null }
        all.getOrNull(all.indexOf(now.id) + by)?.let(::select)
    }

    /**
     * 뒤로 가기. 유튜브는 댓글이나 설명을 열어도 방문 기록에 남기지 않아서, 그냥 돌아가면 보던 영상까지 나가 버려요.
     * 그래서 유튜브에서는 열린 창이 있는지 페이지에 먼저 물어보고, 있으면 그 창만 닫아요. 없으면 [then]을 해요.
     */
    fun back(id: String, then: () -> Unit = { step(id) }) {
        val url = live(id)?.content?.url.orEmpty()
        if (!tube(url)) then() else core.scope.launch { if (!core.page.shut(url)) then() }
    }

    /** 한 쪽 뒤로. 유튜브에서는 누르지 않은 쪽을 건너뛰지 않아야 첫 화면까지 가 버리지 않아요. */
    fun step(id: String) = core.sessions.goBack(id, userInteraction = !tube(live(id)?.content?.url.orEmpty()))

    /** 탭을 하나 더 만들어요. 뒤로 갈 기록과 보던 자리까지 그대로예요. 고정한 탭도 새 탭은 열린 탭에 생겨요. */
    fun duplicate(id: String) {
        val tab = live(id); val rec = lib[id]; val url = tab?.content?.url ?: rec?.str("url") ?: return
        store.dispatch(TabListAction.AddTabAction(createTab(url, private = tab?.content?.private == true, id = Library.newTabId(), parentId = id, title = tab?.content?.title ?: rec?.str("title").orEmpty(),
            contextId = if (tab != null) tab.contextId else rec?.str("containerGuid"), engineSessionState = tab?.engineState?.engineSessionState, desktopMode = tab?.content?.desktopMode == true), select = true))
        note(L("탭을 복제했어요"))
    }

    private fun route(url: String): String? {
        val low = url.lowercase()
        return local.value.routes.firstOrNull { r ->
            val text = r.text.trim()
            text.isNotEmpty() && lib[r.space]?.kind == Kind.SPACE && when (r.match) {
                "equal-to" -> low.trimEnd('/') == text.lowercase().trimEnd('/') || low.substringAfter("://").trimEnd('/') == text.lowercase().trimEnd('/')
                "regex" -> runCatching { Regex(text).containsMatchIn(url) }.getOrDefault(false)
                else -> text.lowercase() in low
            }
        }?.space
    }

    // ---- 닫기 ----

    /** 일반 탭은 닫고, 고정 탭과 에센셜은 메모리에서만 내려요. */
    fun close(id: String) { if (live(id) != null) core.tabs.removeTab(id, selectParentIfExists = false) else if (lib[id]?.normal == true) forget(listOf(id)) }

    /** 파일을 받는 링크 때문에 새로 열린, 아무것도 없는 탭이면 true. */
    fun bare(id: String) = live(id)?.content?.let { c -> c.title.isBlank() && c.history.items.none { it.uri.startsWith("http") } } == true && lib[id]?.normal != false
    /** 빈 탭을 닫고 원래 보던 탭으로 돌아가요. */
    fun drop(id: String) { if (bare(id)) core.tabs.removeTab(id, selectParentIfExists = true) }

    /** 고정한 것까지 목록에서 지워요. */
    fun delete(id: String) {
        val before = side.value.library
        val rec = lib[id] ?: return
        remember(rec)
        edit { it.removeTab(id) }
        if (live(id) != null) core.tabs.removeTab(id, selectParentIfExists = false)
        note(L("탭을 지웠어요")) { restoreTab(before, rec) }
    }

    /** 지운 탭을 원래 자리에 되돌려요. */
    private fun restoreTab(before: Library, rec: Rec) = edit { now ->
        if (now[rec.id] != null) return@edit now
        val space = before.spaceOf(rec.id)
        if (rec.essential || space == null || now[space] == null) return@edit now.put(rec)
        val folder = rec.folder?.takeIf { now[it] != null }
        val list = (if (folder != null) before.inFolder(folder) else if (rec.normal) before.open(space) else before.pinned(space)).map { it.id }
        val next = list.drop(list.indexOf(rec.id) + 1).firstOrNull { now[it] != null }
        now.put(rec.with("folderId" to folder.json())).move(rec.id, Place(space, folder, next), !rec.normal)
    }

    fun clearOpen(space: String) {
        val before = lib
        val gone = lib.open(space).flatMap { n -> when (n) { is Node.Tab -> listOf(n.rec); is Node.Split -> n.tabs; is Node.Folder -> emptyList() } }
        if (gone.isEmpty()) return
        val alive = gone.filter { live(it.id) != null }.map { it.id }
        forget(gone.map { it.id })
        if (alive.isNotEmpty()) core.tabs.removeTabs(alive)
        note(L("탭 {0}개를 닫았어요", gone.size)) { edit { now -> gone.fold(now) { l, r -> if (l[r.id] == null) l.put(r) else l }.let { l -> before[space]?.let { s -> l.edit(space, "children" to s.data["children"]!!) } ?: l } } }
    }

    fun unload(space: String) {
        val ids = (lib.pinned(space) + lib.open(space)).flatMap(::tabsIn).map { it.id }.toSet()
        store.state.tabs.filter { it.id in ids && it.id != current?.id }.forEach { t ->
            if (lib[t.id]?.normal == true) store.dispatch(EngineAction.SuspendEngineSessionAction(t.id)) else core.tabs.removeTab(t.id, selectParentIfExists = false)
        }
    }

    fun tabsIn(node: Node): List<Rec> = when (node) { is Node.Tab -> listOf(node.rec); is Node.Split -> node.tabs; is Node.Folder -> node.children.flatMap(::tabsIn) }

    private fun remember(rec: Rec) {
        val url = live(rec.id)?.content?.url ?: rec.str("url") ?: return
        if (!url.startsWith("http")) return
        set { it.copy(closed = (listOf(Closed(url, title(rec), lib.spaceOf(rec.id), rec.str("containerGuid"), System.currentTimeMillis())) + it.closed).take(100)) }
    }

    private fun forget(ids: List<String>) {
        ids.mapNotNull { lib[it] }.filter { it.normal }.forEach { rec -> remember(rec); edit { it.removeTab(rec.id) } }
    }

    fun reopen(item: Closed) {
        set { it.copy(closed = it.closed - item) }
        open(item.url, item.space?.takeIf { lib[it]?.kind == Kind.SPACE })
    }

    // ---- 고정, 에센셜, 나눠 보기, 글랜스 ----

    fun pin(id: String) { sync(id); edit { it.move(id, Place(it.spaceOf(id) ?: space), pinned = true) } }
    fun unpin(id: String) { edit { l -> val s = l.spaceOf(id) ?: space; l.move(id, Place(s, before = l.open(s).firstOrNull()?.id), pinned = false) } }
    fun essential(id: String, before: String? = null) { sync(id); edit { it.toEssential(id, before) } }
    fun moveTo(id: String, target: String) {
        val rec = lib[id] ?: return
        edit { it.move(id, Place(target), pinned = !rec.normal) }
        note(L("‘{0}’로 옮겼어요", lib[target]?.str("name")))
        if (current?.id == id) set { it.copy(space = target) }
    }

    /** 고정할 때 지금 보는 주소와 제목을 기록에 옮겨 적어요. */
    private fun sync(id: String) { live(id)?.content?.let { c -> if (lib[id]?.normal == true && c.url.startsWith("http")) edit { it.edit(id, "url" to c.url.json(), "title" to c.title.json()) } } }
    fun repin(id: String) { live(id)?.content?.let { c -> edit { it.edit(id, "url" to c.url.json(), "title" to c.title.json()) }; note(L("고정 URL을 지금 주소로 바꿨어요")) } }
    fun reset(id: String) { lib[id]?.str("url")?.let { if (live(id) != null) core.sessions.loadUrl(it, id) }; select(id) }
    fun moved(id: String): Boolean { val rec = lib[id] ?: return false; val url = live(id)?.content?.url ?: return false; return !rec.normal && url.startsWith("http") && url.trimEnd('/') != rec.str("url")?.trimEnd('/') }

    fun split(first: String, second: String, grid: String) {
        if (secret.value) return
        val pair = listOf(first, second).map { id -> if (lib[id]?.essential == true) open(live(id)?.content?.url ?: lib[id]!!.str("url")!!, background = true) else id }
        if ((lib.splitWith(pair[0])?.list("tabs")?.size ?: 0) >= Library.MAX_SPLIT) { note(L("패널을 더 추가할 수 없어요")); return }
        edit { it.split(pair, grid) }
        pair.forEach(::load)
        select(pair[0])
    }

    /** 나눠 본 칸 하나를 닫아요. 고정한 탭은 목록에 남고 칸에서만 빠져요. */
    fun closePane(id: String) {
        val rest = lib.splitWith(id)?.list("tabs").orEmpty() - id
        if (current?.id == id) rest.firstOrNull { live(it) != null }?.let(::select)
        if (lib[id]?.normal == false) edit { it.leaveSplit(id) }
        close(id)
    }

    fun glance(url: String, parent: TabSessionState?) {
        closeGlance()
        val id = GLANCE + Library.newTabId()
        store.dispatch(TabListAction.AddTabAction(createTab(url, id = id, private = parent?.content?.private == true, contextId = parent?.contextId, parentId = parent?.id)))
        glance.value = id
    }

    fun closeGlance() { val id = glance.value ?: return; glance.value = null; core.tabs.removeTab(id, selectParentIfExists = false) }

    /** 글랜스로 보던 것을 진짜 탭으로 바꿔요. */
    fun keepGlance(splitWith: String? = null) {
        val tab = live(glance.value ?: return) ?: return
        val id = open(tab.content.url, background = splitWith != null, parent = tab.parentId)
        closeGlance()
        if (splitWith != null) split(splitWith, id, "vsep")
    }

    /** 에센셜에서 다른 사이트로 가는 링크는 글랜스로 열어요. 젠과 같아요. true면 원래 이동을 막아요. */
    fun redirect(session: EngineSession, uri: String, gesture: Boolean): Boolean {
        if (!gesture || !uri.startsWith("http")) return false
        val tab = store.state.tabs.firstOrNull { it.engineState.engineSession === session } ?: return false
        val rec = lib[tab.id]?.takeIf { it.essential } ?: return false
        if (site(uri) == site(rec.str("url").orEmpty()) || site(uri) == site(tab.content.url)) return false
        core.scope.launch { glance(uri, tab) }
        return true
    }

    // ---- 새 창 ----

    /** 이 사이트의 새 창을 어떻게 할지: 따로 정한 사이트가 먼저예요. */
    private fun windows(url: String) = local.value.popups[host(url)]?.let { if (it) "allow" else "never" } ?: local.value.safe.popups

    /** 누르지 않았는데 페이지가 저절로 띄우려는 창. 엔진이 먼저 막고 물어봐요. */
    private fun popup(tab: String, r: PromptRequest.Popup) {
        val from = live(tab)?.content?.url.orEmpty(); val how = windows(from)
        if (how == "allow") return r.onAllow()
        if (how == "never") return r.onDeny()
        // 잠깐 붙들고 있다가, 누르지 않으면 그대로 막아요.
        val wait = core.scope.launch { delay(9_000 * SLOW); r.onDeny() }
        notes.tryEmit(Note(L("{0}의 팝업을 막았어요", host(from)), { wait.cancel(); r.onAllow(); set { it.copy(popups = it.popups + (host(from) to true)) } }, L("허용")))
    }

    /** 페이지가 새 창을 열거나 스스로 닫으려고 할 때. */
    fun window(tab: TabSessionState) {
        val r = tab.content.windowRequest ?: return
        store.dispatch(ContentAction.ConsumeWindowRequestAction(tab.id))
        if (r.type == WindowRequest.Type.CLOSE) { store.state.tabs.firstOrNull { it.engineState.engineSession === r.prepare() }?.let { close(it.id) }; return }
        fun go() { core.tabs.addTab(selectTab = true, parentId = tab.id.takeIf { !it.startsWith(GLANCE) }, engineSession = r.prepare(), private = tab.content.private); r.start() }
        val from = tab.content.url; val how = windows(from); val same = r.url.isBlank() || r.url.startsWith("about:") || site(r.url) == site(from)
        when {
            how == "never" && !same -> r.prepare().close()
            how == "ask" && !same -> { val wait = core.scope.launch { delay(9_000 * SLOW); r.prepare().close() }; notes.tryEmit(Note(L("새 창: {0}", host(r.url)), { wait.cancel(); go() }, L("열기"))) }
            else -> go()
        }
    }

    /** intent: 같은 주소. 앱이 있으면 물어보고, 없으면 대신 열 주소로 가요. */
    fun outside(uri: String, gesture: Boolean) {
        if (local.value.safe.apps == "off") { val low = uri.substringBefore(':').lowercase(); if (low !in setOf("tel", "mailto", "sms", "geo")) { if (gesture) note(L("다른 앱 열기를 막았어요")); return } }
        core.scope.launch {
            val found = withContext(Dispatchers.Default) { core.appLinks.interceptedAppLinkRedirect(uri) }
            val back = found.fallbackUrl?.let { url -> { current?.let { core.sessions.loadUrl(url, it.id) } ?: open(url); Unit } }
            val intent = found.appIntent?.takeIf { found.hasExternalApp() } ?: found.marketplaceIntent
            when {
                intent != null -> ask.value = AppAsk(found.appName, { core.appLinks.openAppLink(intent.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }) }, back)
                back != null -> back()
                gesture -> note(L("이 주소를 열 앱이 없어요"))
            }
        }
    }

    // ---- 이어 주기 ----

    suspend fun restore(file: SessionStorage) {
        val old = withContext(Dispatchers.IO) { runCatching { file.restore { !it.state.id.startsWith(GLANCE) } }.getOrNull() }
        if (old != null) store.dispatch(TabListAction.RestoreAction(old.tabs, null, TabListAction.RestoreAction.RestoreLocation.BEGINNING))
        // 갑자기 꺼져서 목록에 적히지 못한 탭을 되살려요.
        store.state.tabs.filter { !it.content.private && lib[it.id] == null }.forEach(::adopt)
        val last = local.value.last[space]
        if (local.value.mine.start == "last" && last != null && live(last) != null && home.value && store.state.selectedTabId == null) store.dispatch(TabListAction.SelectTabAction(last))
    }

    /** 다른 기기에서 지운 탭을 엔진에서도 닫아요. 지금 보고 있는 탭은 닫지 않고 일반 탭으로 남겨요. */
    fun afterSync() {
        for (tab in store.state.tabs) {
            if (tab.content.private || tab.id.startsWith(GLANCE)) continue
            val rec = lib[tab.id]
            if (rec == null) { if (tab.id == current?.id) adopt(tab) else core.tabs.removeTab(tab.id, selectParentIfExists = false) }
            else if (rec.str("containerGuid") != tab.contextId && tab.id != current?.id) core.tabs.removeTab(tab.id, selectParentIfExists = false)
        }
    }

    /** 페이지가 스스로 연 창처럼, 엔진에 먼저 생긴 탭을 목록에 넣어요. */
    private fun adopt(tab: TabSessionState) = edit { l ->
        if (l[tab.id] != null) return@edit l
        val parent = tab.parentId?.let(l::get)
        val at = parent?.let { l.spaceOf(it.id) } ?: space
        val open = l.open(at)
        val next = open.indexOfFirst { n -> tabsIn(n).any { it.id == parent?.id } }.takeIf { it >= 0 }?.let { open.getOrNull(it + 1) } ?: open.firstOrNull()
        l.addTab(tab.content.url, tab.content.title, Place(at, before = next?.id), pinned = false, container = tab.contextId, id = tab.id)
    }

    private fun picked(id: String?) {
        val tab = live(id ?: return) ?: return
        home.value = false; fresh.value = false
        secret.value = tab.content.private
        if (tab.content.private) return
        val rec = lib[id] ?: return
        val at = if (rec.essential) space else lib.spaceOf(id) ?: space
        set { it.copy(space = at, last = it.last + (at to id)) }
    }

    /** 보던 탭이 닫혔을 때 갈 곳: 이 탭을 연 탭, 바로 옆 탭, 없으면 첫 화면. */
    private fun next(state: BrowserState, id: String): String? {
        val tab = state.findTab(id) ?: return null
        fun alive(x: String?) = x?.takeIf { it != id && state.findTab(it) != null }
        alive(tab.parentId)?.let { return it }
        if (tab.content.private) { val all = state.tabs.filter { it.content.private }.map { it.id }; val i = all.indexOf(id); return all.getOrNull(i + 1) ?: all.getOrNull(i - 1) }
        lib.splitWith(id)?.list("tabs")?.firstOrNull { alive(it) != null }?.let { return it }
        if (lib[id]?.normal != true) return null
        val all = lib.open(lib.spaceOf(id) ?: return null).flatMap(::tabsIn).map { it.id }
        val i = all.indexOf(id)
        return all.drop(i + 1).firstNotNullOfOrNull(::alive) ?: all.take(maxOf(i, 0)).lastOrNull { alive(it) != null }
    }

    fun handle(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        // 사이트가 알림을 보내고 싶어 하면 폰의 알림 권한부터 확인해요. 폰에서 거절하면 사이트에도 거절해요.
        if (action is ContentAction.UpdatePermissionsRequest && action.permissionRequest.permissions.any { it is mozilla.components.concept.engine.permission.Permission.ContentNotification }) core.push.permit?.let { ask ->
            ask { ok -> core.scope.launch { if (ok) next(action) else action.permissionRequest.reject() } }; return
        }
        if (action is ContentAction.UpdatePromptRequestAction) (action.promptRequest as? PromptRequest.Popup)?.let { r -> core.scope.launch { popup(action.sessionId, r) }; return }
        val gone = when (action) { is TabListAction.RemoveTabAction -> listOf(action.tabId); is TabListAction.RemoveTabsAction -> action.tabIds; else -> emptyList() }
        // 가릴 비밀 탭이 없을 때 새로 열면 잠글 것도 없어요. 잠금은 앱을 나갔다 오면 다시 걸려요.
        if (action is TabListAction.AddTabAction && action.tab.content.private && store.state.tabs.none { it.content.private }) core.guard.sealed.value = false
        val shown = if (home.value) null else store.state.selectedTabId
        val follow = if (shown in gone) next(store.state, shown!!)?.takeIf { it !in gone } else null
        if (gone.isNotEmpty()) forget(gone)
        next(action)
        when (action) {
            is TabListAction.AddTabAction -> {
                if (!action.tab.content.private && !action.tab.id.startsWith(GLANCE)) adopt(action.tab)
                if (action.select) picked(action.tab.id)
            }
            is TabListAction.SelectTabAction -> picked(action.tabId)
            is ContentAction.UpdateUrlAction -> if (action.url.startsWith("http") && lib[action.sessionId].let { it != null && it.isTab && it.normal && it.str("url") != action.url }) edit { it.edit(action.sessionId, "url" to action.url.json()) }
            is ContentAction.UpdateTitleAction -> if (action.title.isNotBlank() && lib[action.sessionId].let { it != null && it.isTab && it.normal && it.str("title") != action.title }) edit { it.edit(action.sessionId, "title" to action.title.json()) }
            else -> Unit
        }
        if (shown in gone) { if (follow != null) this.store.dispatch(TabListAction.SelectTabAction(follow)) else home.value = true }
    }

    // ---- 스페이스 ----

    fun newSpace(name: String, icon: String?, container: String?): String {
        val id = Library.newSpaceId()
        edit { it.addSpace(name.ifBlank { L("스페이스") }, icon, JsonNull, container, id) }
        goSpace(id)
        return id
    }

    fun newFolder(name: String, parent: String? = null, tabs: List<String> = emptyList()) {
        tabs.forEach(::sync)
        val id = Library.newFolderId()
        edit { l -> val at = parent?.let(l::spaceOf) ?: space; l.addFolder(name.ifBlank { L("새 폴더") }, Place(at, parent, l.pinned(at).firstOrNull()?.id.takeIf { parent == null }), tabs, id) }
        set { it.copy(collapsed = it.collapsed - id - listOfNotNull(parent).toSet()) }
    }

    fun toFolder(id: String, folder: String) { sync(id); edit { it.move(id, Place(it.spaceOf(folder) ?: space, folder), pinned = true) } }

    /** 폴더를 스페이스로 바꿔요. 안에 있던 것은 새 스페이스의 고정 탭이 돼요. */
    fun folderToSpace(folder: String) {
        val rec = lib[folder] ?: return
        val inside = lib.inFolder(folder).map { it.id }
        val id = newSpace(rec.str("name").orEmpty(), rec.str("icon"), null)
        edit { l -> inside.fold(l) { a, n -> a.move(n, Place(id), pinned = true) }.removeFolder(folder, keepTabs = true) }
    }

    fun deleteFolder(id: String, keep: Boolean) {
        val before = lib; val ids = lib.inFolder(id).flatMap(::tabsIn).map { it.id }
        edit { it.removeFolder(id, keep) }
        if (keep) return
        val alive = ids.filter { live(it) != null }
        if (alive.isNotEmpty()) core.tabs.removeTabs(alive)
        val lost = before.recs.filterKeys { lib[it] == null }.values
        note(L("폴더를 지웠어요")) { edit { now -> lost.fold(now) { l, r -> if (l[r.id] == null) l.put(r) else l }.let { l -> val at = before[id]?.folder ?: before.spaceOf(id); before[at]?.let { p -> l.edit(p.id, "children" to p.data["children"]!!) } ?: l } } }
    }

    fun deleteSpace(id: String) {
        if (lib.spaces.size <= 1) return
        val ids = (lib.pinned(id) + lib.open(id)).flatMap(::tabsIn).map { it.id }
        val next = lib.spaces.map { it.id }.let { it.getOrNull(it.indexOf(id) - 1) ?: it.first { s -> s != id } }
        if (space == id) goSpace(next)
        edit { it.removeSpace(id) }
        val alive = ids.filter { live(it) != null }
        if (alive.isNotEmpty()) core.tabs.removeTabs(alive)
        set { it.copy(locked = it.locked - id, last = it.last - id) }
    }

    fun hidden(space: String) = space in local.value.locked && space !in unlocked.value

    companion object { const val GLANCE = "glance-" }
}

@Suppress("FunctionName")
fun SideMiddleware(browser: () -> Browser): Middleware<BrowserState, BrowserAction> = { store, next, action -> browser().handle(store, next, action) }

fun String.short(): String = substringAfter("://").removePrefix("www.").trimEnd('/').ifBlank { this }
fun tube(url: String): Boolean = host(url).let { it == "youtube.com" || it.endsWith(".youtube.com") }
fun host(url: String): String = runCatching { android.net.Uri.parse(url).host }.getOrNull()?.removePrefix("www.").orEmpty()

private val SECOND = setOf("co", "or", "go", "ac", "ne", "re", "pe", "com", "net", "org", "gov", "edu")
/** 같은 사이트인지 비교할 때 쓰는 이름. mail.naver.com과 naver.com은 같게 봐요. */
fun site(url: String): String {
    val p = host(url).split('.')
    return if (p.size > 2 && p[p.size - 2] in SECOND && p.last().length == 2) p.takeLast(3).joinToString(".") else p.takeLast(2).joinToString(".")
}
