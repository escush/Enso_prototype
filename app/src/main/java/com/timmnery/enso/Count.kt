package com.timmnery.enso

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab

/**
 * 지금까지 막은 광고와 추적의 수. 보고 있는 페이지에서 새로 막은 만큼만 더해요. 어느 사이트였는지는 적지 않아요.
 * ‘꼼꼼하게’는 확장이 아이콘에 적는 수를, ‘가볍게’는 엔진이 막은 수를 봐요.
 */
class Count(private val core: Core) {
    private val book = core.app.getSharedPreferences("count", 0)
    val all = MutableStateFlow(book.getLong("all", 0))
    private var last = "" to 0

    fun start() = core.scope.launch {
        core.store.stateFlow.map { s -> s.selectedTab?.takeIf { it.content.url.startsWith("http") }?.let { t -> t.id to (t.trackingProtection.blockedTrackers.size + number(t.extensionState[Blocker.ID]?.browserAction?.badgeText)) } }.distinctUntilChanged().collect { now ->
            if (now == null) return@collect
            // 탭을 옮겨 왔을 때 이미 막아 둔 것은 다시 세지 않아요. 수가 줄었으면 새 페이지예요.
            val more = if (now.first != last.first) 0 else if (now.second >= last.second) now.second - last.second else now.second
            last = now; if (more > 0) { all.value += more; book.edit().putLong("all", all.value).apply() }
        }
    }

    /** 확장은 천이 넘으면 ‘1.2k’처럼 적어요. */
    private fun number(s: String?): Int { val t = s?.trim()?.lowercase().orEmpty(); return if (t.endsWith("k")) ((t.dropLast(1).toFloatOrNull() ?: 0f) * 1000).toInt() else t.toIntOrNull() ?: 0 }
}
