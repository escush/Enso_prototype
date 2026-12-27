package com.timmnery.enso

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import com.timmnery.enso.core.Awake
import com.timmnery.enso.core.naps
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.ExperimentalAndroidComponentsApi
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.concept.engine.mediasession.MediaSession.PlaybackState
import mozilla.components.concept.engine.preferences.Branch

/**
 * 메모리를 아껴요. 한참 안 본 탭을 엔진에서 내려놔요. 목록에는 그대로 있고, 다시 누르면 보던 자리부터 열려요.
 *
 * 안드로이드 14부터는 메모리가 모자란다는 소식을 앱에 거의 보내지 않아요. 엔진은 그 소식을 기다리기만 해서, 맡겨 두면 탭이 끝없이 쌓여요.
 * 앱을 나갈 때 안 보는 탭을 먼저 내려놓으면, 안드로이드가 앱을 통째로 닫을 일이 줄어서 보던 페이지가 그대로 남아요.
 */
class Room(private val core: Core) {
    private val board = core.app.getSystemService(ActivityManager::class.java)
    private fun now() = ActivityManager.MemoryInfo().also(board::getMemoryInfo)
    private val size = now().totalMem / 1_073_741_824f
    /** 메모리가 적은 폰. 처음부터 아껴 써요. */
    val small = board.isLowRamDevice || size < 3.7f
    private val saving get() = core.local.value.saving ?: small
    /** 화면에 보이거나 작은 창으로 보는 탭이면 true. 화면이 알려 줘요. */
    var held: (String) -> Boolean = { false }
    /** 보다가 떠난 때. 엔진은 고른 때만 적어 둬서, 오래 본 탭을 막 떠나도 오래전에 본 것처럼 보여요. */
    private val left = mutableMapOf<String, Long>()
    private var beat: Job? = null

    fun start() {
        core.scope.launch { core.local.map { saving }.distinctUntilChanged().collect(::tune) }
        core.scope.launch {
            var was: String? = null
            core.store.stateFlow.map { it.selectedTabId }.distinctUntilChanged().collectLatest { id -> was?.let { left[it] = System.currentTimeMillis() }; was = id; delay(4_000); tidy() }
        }
    }

    /** 앱이 화면에 있는 동안에는 가끔 보고, 나가면 바로 정리해요. */
    fun front(on: Boolean) {
        beat?.cancel()
        beat = core.scope.launch { if (on) while (true) { delay(5 * 60_000L); tidy() } else { delay(2_500); tidy(away = true) } }
    }

    fun trim(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) tidy(away = true, tight = true) }

    /** [away]면 앱이 뒤에 있고, [tight]면 안드로이드가 자리를 비워 달라고 했어요. */
    private fun tidy(away: Boolean = false, tight: Boolean = false) {
        val m = now(); val tense = tight || m.lowMemory || m.availMem < m.threshold * 3 / 2
        val keep = if (tense) 1 else if (saving) 2 else (if (size < 6f) 4 else if (size < 9f) 7 else 12).let { if (away) (it + 1) / 2 else it }
        val old = (if (saving) 10 else if (size < 6f) 60 else 180) * 60_000L
        val s = core.store.state; val at = System.currentTimeMillis(); left.keys.retainAll(s.tabs.mapTo(mutableSetOf()) { it.id })
        val loading = s.downloads.values.filter { it.status == DownloadState.Status.DOWNLOADING }.mapNotNullTo(mutableSetOf()) { it.sessionId }
        val all = s.tabs.filter { it.engineState.engineSession != null }.map { t -> Awake(t.id, maxOf(t.lastAccess, t.createdAt, left[t.id] ?: 0), t.id == s.selectedTabId || t.id in loading || held(t.id) || busy(t)) }
        naps(all, keep, old, at).forEach { core.store.dispatch(EngineAction.SuspendEngineSessionAction(it)) }
        if (away) com.timmnery.enso.ui.forget()
    }

    /** 내려놓으면 잃을 것이 있는 탭. 비밀 탭은 마지막 하나가 내려가면 로그인이 풀려서 건드리지 않아요. */
    private fun busy(t: TabSessionState): Boolean = t.content.private || t.content.loading || t.content.hasFormData || t.content.recordingDevices.isNotEmpty() || t.content.promptRequests.isNotEmpty() ||
        t.content.pictureInPictureEnabled || t.mediaSessionState?.playbackState == PlaybackState.PLAYING || t.id.startsWith(Browser.GLANCE) || t.id == Account.LOGIN

    /** 엔진이 미리 쌓아 두는 것들. 아낄 때는 뒤로 갈 페이지를 하나만 들고 있고, 프로세스도 미리 띄우지 않아요. */
    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun tune(save: Boolean) {
        fun put(name: String, value: Any?) = when (value) {
            is Int -> core.engine.setBrowserPref(name, value, Branch.USER, {}, { Log.w(it) }); is Boolean -> core.engine.setBrowserPref(name, value, Branch.USER, {}, { Log.w(it) })
            else -> core.engine.clearBrowserUserPref(name, {}, {})
        }
        put("browser.sessionhistory.max_total_viewers", if (save) 1 else if (size < 9f) 3 else null)
        // 뒤로 갔을 때 새로 받지 않고 바로 보여 줄 페이지를 엔진의 6분 대신 30분 동안 들고 있어요.
        put("browser.sessionhistory.contentViewerTimeout", if (save) 300 else 1_800)
        put("dom.ipc.processPrelaunch.enabled", if (save) false else null)
        put("browser.cache.memory.capacity", if (save) 8_192 else null)
        // 안 보이는 페이지가 쥐고만 있는 빈 자리를 돌려줘요. 아낄 때는 쓰레기도 바로 치워요.
        put("dom.memory.memory_pressure_on_background", if (save) 2 else 1)
    }
}
