package com.timmnery.enso

import java.lang.ref.WeakReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.ExperimentalAndroidComponentsApi
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.SessionState
import mozilla.components.concept.engine.mediasession.MediaSession.PlaybackState
import mozilla.components.concept.engine.preferences.Branch
import mozilla.components.support.base.log.Log
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/**
 * 앱이 화면에서 사라지면 페이지의 소리를 멈춰요. ‘백그라운드 재생’을 켜 두면 그대로 두고, 앱을 닫을 때만 멈춰요.
 * 엔진은 화면에서 내려간 페이지를 스스로 멈추지 않고, 유튜브처럼 알아서 멈추는 사이트는 일부뿐이에요.
 *
 * 앱 안에서 다른 탭을 볼 때의 ‘PIP 재생’과는 서로 상관없어요.
 */
class Halt(private val core: Core, private val pages: (BrowserState) -> List<SessionState> = { it.tabs }) {
    /** 엔진의 재생 조종기. 재생 목록에 오르지 않은 소리(짧은 소리, 게임처럼 코드로 만드는 소리)까지 다뤄요. */
    private class Remote(session: GeckoSession) : MediaSession(session)

    private var watch: Job? = null
    /** 재워 둔 페이지들. 앱으로 돌아오면 깨워요. */
    private val quiet = mutableListOf<WeakReference<GeckoSession>>()

    /** 게임처럼 코드로 만드는 소리도 ‘쉬어라’는 말을 듣게 해요. 엔진에 있는 기능인데 꺼져 있어요. */
    @OptIn(ExperimentalAndroidComponentsApi::class)
    fun start() = core.engine.setBrowserPref("media.audioFocus.webaudio.enabled", true, Branch.USER, {}, { Log.log(Log.Priority.WARN, "enso", it, "pref") })

    /** 앱이 화면에서 사라졌어요. [closed]면 앱을 닫은 거라 설정과 상관없이 멈춰요. */
    fun leave(closed: Boolean = false) {
        watch?.cancel(); if (core.local.value.mine.play && !closed) return
        pages(core.store.state).forEach(::cut)
        // 다음 곡으로 넘어가거나 이어폰 버튼을 눌러서 다시 재생해도 또 멈춰요.
        watch = core.scope.launch { core.store.stateFlow.map { s -> pages(s).filter { it.mediaSessionState?.playbackState == PlaybackState.PLAYING } }.distinctUntilChanged { a, b -> a.map { it.id } == b.map { it.id } }.collect { it.forEach(::cut) } }
    }

    /** 앱으로 돌아왔어요. 영상과 음악은 멈춘 자리에 그대로 있고, 게임 소리는 다시 이어져요. */
    fun back() {
        watch?.cancel(); watch = null
        quiet.mapNotNull { it.get() }.filter { it.isOpen }.forEach { Remote(it).notifySystemAudioFocusChange(MediaSession.SYSTEM_AUDIO_FOCUS_GAIN) }; quiet.clear()
    }

    /** 이 탭의 소리를 멈추고 재생 알림도 치워요. 카메라나 마이크를 쓰는 탭은 통화 중이라 건드리지 않아요. */
    private fun cut(t: SessionState) {
        if (t.content.recordingDevices.isNotEmpty()) return
        core.stay.face(t.id)?.takeIf { it.isOpen }?.let { s ->
            Remote(s).notifySystemAudioFocusChange(MediaSession.SYSTEM_AUDIO_FOCUS_TRANSIENT_LOSS)
            if (quiet.none { it.get() === s }) quiet += WeakReference(s)
        }
        // ‘잠깐 멈추기’는 알림에 재생 버튼을 남겨요. ‘그만’은 알림까지 치워요.
        t.mediaSessionState?.controller?.stop()
    }
}
