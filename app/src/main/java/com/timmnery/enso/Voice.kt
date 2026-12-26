package com.timmnery.enso

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 소리내어 읽기. 폰에 들어 있는 음성을 쓰고, 읽는 문단을 페이지에 표시해요. */
class Voice(private val core: Core) {
    data class Now(val tab: String, val at: Int, val all: Int, val playing: Boolean, val rate: Float)
    val now = MutableStateFlow<Now?>(null)
    private var engine: TextToSpeech? = null
    private var text: List<String> = emptyList()

    fun start(tab: String) {
        core.scope.launch {
            val script = core.page.read() ?: run { core.browser.note(L("읽을 글을 찾지 못했어요")); return@launch }
            text = script.text
            ready { e ->
                val lang = script.lang.ifBlank { null }?.let(Locale::forLanguageTag) ?: guess(script.text)
                if (e.setLanguage(lang) < TextToSpeech.LANG_AVAILABLE) e.language = Locale.getDefault()
                now.value = Now(tab, script.from.coerceIn(0, text.lastIndex), text.size, true, now.value?.rate ?: 1f); say()
            }
        }
    }

    private fun guess(text: List<String>) = if (text.take(20).joinToString("").count { it in '가'..'힣' } > 10) Locale.KOREAN else Locale.getDefault()

    private fun ready(run: (TextToSpeech) -> Unit) {
        engine?.let { run(it); return }
        var made: TextToSpeech? = null
        made = TextToSpeech(core.app) { ok ->
            val e = made
            if (ok != TextToSpeech.SUCCESS || e == null) { core.browser.note(L("폰 설정에서 음성 읽기(TTS)를 먼저 켜 주세요")); return@TextToSpeech }
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit
                override fun onDone(id: String) { core.scope.launch { val n = now.value; if (n != null && n.playing && id == n.at.toString()) step(1) } }
                @Deprecated("Deprecated in Java") override fun onError(id: String) = onDone(id)
            })
            engine = e; core.scope.launch { run(e) }
        }
    }

    private fun say() {
        val n = now.value ?: return; val e = engine ?: return
        core.page.tell("light", "at" to n.at)
        e.setSpeechRate(n.rate); e.speak(text[n.at].take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, n.at.toString())
    }

    fun step(by: Int) { val n = now.value ?: return; val to = n.at + by; if (to > n.all - 1) { stop(); return }; now.value = n.copy(at = to.coerceAtLeast(0)); if (n.playing) say() else core.page.tell("light", "at" to to) }
    fun toggle() { val n = now.value ?: return; now.value = n.copy(playing = !n.playing); if (n.playing) engine?.stop() else say() }
    fun rate(r: Float) { val n = now.value ?: return; now.value = n.copy(rate = r); if (n.playing) say() }
    fun stop() { now.value = null; engine?.stop(); core.page.tell("light", "at" to -1) }
}
