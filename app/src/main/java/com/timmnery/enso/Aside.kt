package com.timmnery.enso

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.WebExtension
import org.json.JSONObject

/** 나란히 열기: 나눠 본 두 칸 가운데 하나를 ‘받는 칸’으로 정하면, 옆 칸에서 누른 링크가 그 칸에 열려요. */
class Aside(private val core: Core) {
    private val ext = MutableStateFlow<WebExtension?>(null)
    /** 누른 링크를 옆으로 보내는 탭 → 받는 탭. */
    private val ways = AtomicReference(emptyMap<String, String>())

    fun ready(e: WebExtension) { ext.value = e }

    fun start() {
        core.scope.launch { core.local.map { it.aside }.distinctUntilChanged().collectLatest { all ->
            if (all.isEmpty()) { tell(emptyMap()); return@collectLatest }
            val sessions = core.store.stateFlow.map { s -> s.tabs.associate { it.id to it.engineState.engineSession } }.distinctUntilChanged()
            combine(ext, core.side.map { it.library }.distinctUntilChanged(), sessions) { e, lib, open -> Triple(e, lib, open) }.collect { (e, lib, open) ->
                val gone = all.keys.filter { lib[it] == null }
                if (gone.isNotEmpty()) { core.browser.set { it.copy(aside = it.aside - gone.toSet()) }; return@collect }
                val now = buildMap { for ((split, to) in all) { val tabs = lib[split]?.list("tabs").orEmpty(); if (to in tabs && tabs.size == 2) (tabs - to).forEach { put(it, to) } } }
                if (e != null) now.keys.mapNotNull(open::get).forEach { if (!e.hasContentMessageHandler(it, NAME)) e.registerContentMessageHandler(it, NAME, handler) }
                tell(now, open.filterKeys(now::containsKey))
            }
        } }
    }

    /** 이 탭에서 누른 링크를 받을 탭. 없으면 누른 칸에서 그대로 열려요. */
    private fun way(session: EngineSession?): String? = session?.let { s -> core.store.state.tabs.firstOrNull { it.engineState.engineSession === s } }?.let { ways.get()[it.id] }

    private var told: Any? = null
    private fun tell(now: Map<String, String>, open: Any? = null) { ways.set(now); if (told != now to open) { told = now to open; push() } }
    fun push() { core.boosts.post(JSONObject().put("type", "aside").put("on", ways.get().isNotEmpty())) }

    private val handler = object : MessageHandler {
        override fun onMessage(message: Any, source: EngineSession?): Any? {
            val to = way(source); val url = (message as? JSONObject)?.optString("url").orEmpty()
            if (to != null && url.startsWith("http")) core.scope.launch { core.browser.load(to); core.sessions.loadUrl(url, to) }
            return to != null
        }
    }

    private companion object { const val NAME = "aside" }
}
