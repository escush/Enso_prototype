package com.timmnery.enso

import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.TranslationsAction
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.concept.engine.translate.ModelManagementOptions
import mozilla.components.concept.engine.translate.ModelOperation
import mozilla.components.concept.engine.translate.OperationLevel
import mozilla.components.concept.engine.translate.TranslationOperation
import mozilla.components.concept.engine.translate.TranslationOptions

/** 저절로 번역하기. 번역은 모두 폰 안에서 해요. */
class Tongue(private val core: Core) {
    private data class Ask(val tab: String, val url: String, val from: String, val to: String)
    /** 이미 번역해 본 페이지. "원문 보기"를 누른 뒤 다시 번역하지 않게 해요. */
    private val done = LinkedHashSet<Pair<String, String>>()

    fun mother(l: Local = core.local.value) = l.mine.lang.ifEmpty { Lang.phone.language }

    fun start() {
        core.scope.launch {
            combine(core.store.stateFlow, core.local) { s, l ->
                if (!l[Zen.translate]) return@combine null; val t = s.selectedTab ?: return@combine null; val tr = t.translationsState; val found = tr.translationEngineState?.detectedLanguages ?: return@combine null
                val from = found.documentLangTag?.substringBefore('-') ?: return@combine null; val to = mother(l)
                val all = s.translationEngine.supportedLanguages?.fromLanguages ?: return@combine null
                val code = all.firstOrNull { it.code == found.documentLangTag }?.code ?: all.firstOrNull { it.code == from }?.code
                if (code == null || from == to || from !in l.mine.always || host(t.content.url) in l.mine.still || tr.isTranslated || tr.isTranslateProcessing || t.content.loading) null else Ask(t.id, t.content.url, code, to)
            }.distinctUntilChanged().collect { a ->
                if (a == null || !done.add(a.tab to a.url)) return@collect
                if (done.size > 200) done.remove(done.first())
                core.sessions.translate(a.tab, a.from, a.to, TranslationOptions())
            }
        }
    }

    /** 처음 쓰는 언어는 자료를 받아야 해요. 미리 받아 두면 인터넷 없이도 번역돼요. */
    fun model(code: String, get: Boolean) = core.store.dispatch(TranslationsAction.ManageLanguageModelsAction(ModelManagementOptions(code, if (get) ModelOperation.DOWNLOAD else ModelOperation.DELETE, OperationLevel.LANGUAGE)))
    fun look() { val id = core.store.state.selectedTabId; listOf(TranslationOperation.FETCH_SUPPORTED_LANGUAGES, TranslationOperation.FETCH_LANGUAGE_MODELS).forEach { core.store.dispatch(TranslationsAction.OperationRequestedAction(id, it)) } }
}
