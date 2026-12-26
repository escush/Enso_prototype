package com.timmnery.enso

import android.util.AtomicFile
import android.util.JsonWriter
import java.io.File
import java.io.StringWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.recover.RecoverableTab
import mozilla.components.browser.state.state.recover.TabState
import mozilla.components.lib.dataprotect.Keystore
import org.json.JSONObject

/**
 * 앱을 완전히 종료해도 비밀 탭을 남겨 두기로 했을 때만 쓰는 보관함.
 *
 * 폰의 보안 저장소에 든 열쇠로 암호화해서 앱 안에만 둬요. 동기화, 백업 파일, 방문 기록에는 넣지 않아요.
 * 사이트의 로그인은 엔진이 메모리에만 들고 있어서, 주소와 뒤로 갈 기록만 남아요.
 */
class Hush(private val core: Core, folder: File, private val lock: Lock = Phone()) {
    /** 잠그고 여는 열쇠. 시험할 때는 다른 것으로 바꿔요. */
    interface Lock { fun shut(plain: ByteArray): ByteArray; fun open(shut: ByteArray): ByteArray }
    private class Phone : Lock {
        private val key by lazy { Keystore("enso.hush") }
        override fun shut(plain: ByteArray) = key.encryptBytes(plain)
        override fun open(shut: ByteArray) = key.decryptBytes(shut)
    }

    @Serializable private data class Leaf(val id: String, val url: String, val title: String = "", val parent: String? = null, val at: Long = 0, val desktop: Boolean = false, val state: String? = null)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val shape = ListSerializer(Leaf.serializer())
    private val file = AtomicFile(File(folder.apply { mkdirs() }, "hush"))
    private val turn = Mutex()
    /** 되살리기 전에는 쓰지 않아요. 아직 비어 있는 목록으로 덮으면 남겨 둔 탭이 사라져요. */
    private var ready = false

    private val stay get() = core.local.value.safe.stay
    private fun of(s: BrowserState) = s.tabs.filter { it.content.private && !it.id.startsWith(Browser.GLANCE) && it.content.url.startsWith("http") }
    private fun leaf(t: TabSessionState) = Leaf(t.id, t.content.url, t.content.title, t.parentId, t.lastAccess, t.content.desktopMode,
        t.engineState.engineSessionState?.let { s -> StringWriter().also { w -> JsonWriter(w).use(s::writeTo) }.toString() })

    /** 남겨 둔 비밀 탭을 되살려요. 남기지 않기로 했으면 남은 것도 지워요. */
    suspend fun restore() {
        val old = if (!stay) emptyList() else withContext(Dispatchers.IO) {
            if (!file.baseFile.exists()) emptyList()
            else runCatching { json.decodeFromString(shape, lock.open(file.readFully()).decodeToString()) }.onFailure { Log.w(it) }.getOrDefault(emptyList())
        }
        val have = core.store.state.tabs.map { it.id }.toSet()
        val back = old.filter { it.id !in have }.map { l ->
            RecoverableTab(l.state?.let { core.engine.createSessionState(JSONObject(it)) }, TabState(l.id, l.url, parentId = l.parent, title = l.title, lastAccess = l.at, desktopMode = l.desktop, private = true))
        }
        if (back.isNotEmpty()) core.store.dispatch(TabListAction.RestoreAction(back, null, TabListAction.RestoreAction.RestoreLocation.END))
        ready = true
    }

    @OptIn(FlowPreview::class)
    fun follow() {
        core.scope.launch {
            combine(core.store.stateFlow.map(::of).distinctUntilChanged { a, b -> a.size == b.size && a.indices.all { same(a[it], b[it]) } }, core.local.map { it.safe.stay }.distinctUntilChanged()) { _, _ -> }
                .debounce(700).collect { now() }
        }
    }
    private fun same(a: TabSessionState, b: TabSessionState) = a.id == b.id && a.content.url == b.content.url && a.content.title == b.content.title && a.engineState.engineSessionState === b.engineState.engineSessionState && a.lastAccess == b.lastAccess

    /** 지금 상태를 바로 적어요. */
    suspend fun now() {
        if (!ready) return
        val tabs = if (stay) of(core.store.state) else emptyList()
        withContext(Dispatchers.IO) { turn.withLock {
            if (tabs.isEmpty()) { file.delete(); return@withLock }
            runCatching {
                val data = lock.shut(json.encodeToString(shape, tabs.map(::leaf)).encodeToByteArray())
                val out = file.startWrite(); try { out.write(data); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
            }.onFailure { Log.w(it) }
        } }
    }
}
