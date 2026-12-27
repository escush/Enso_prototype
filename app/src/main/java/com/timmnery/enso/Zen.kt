package com.timmnery.enso

import com.timmnery.enso.core.Pref
import com.timmnery.enso.core.PrefHost
import com.timmnery.enso.core.PrefState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * 젠의 설정. 이름과 기본값은 젠 1.28의 about:config와 같아요.
 *
 * 마지막 값이 true인 것은 젠이 계정으로 맞추는 설정이라 PC 젠과 함께 바뀌어요. 나머지는 젠도 기기마다 따로 둬요.
 */
object Zen {
    private val every = mutableListOf<Pref<*>>()
    private fun <T : Any> pref(name: String, usual: T, shared: Boolean = false): Pref<T> = Pref(name, usual, shared).also { every.add(it) }

    // ---- 일반 ----
    /** 3이면 전에 열어 둔 탭을 다시 열어요. */
    val start = pref("browser.startup.page", 3, true)
    /** 엔소가 기본 브라우저인지 켤 때마다 보기. */
    val check = pref("browser.shell.checkDefaultBrowser", true)

    // ---- 모양 ----
    val right = pref("zen.tabs.vertical.right-side", false)
    val plus = pref("zen.tabs.show-newtab-vertical", true, true)
    val plusTop = pref("zen.view.show-newtab-button-top", true, true)

    // ---- 탭 ----
    /** 새 탭으로 연 링크를 뒤에서 여는지. 젠의 설정 화면에서는 거꾸로 ‘바로 이동하기’로 보여요. */
    val behind = pref("browser.tabs.loadInBackground", true, true)
    /** 다른 앱에서 연 링크의 자리. [BESIDE]면 보던 탭 바로 옆이에요. */
    val outside = pref("browser.link.open_newwindow.override.external", -1)
    const val BESIDE = 7
    val recent = pref("browser.tabs.selectMRUOnClose", true)
    val backClose = pref("zen.tabs.close-on-back-with-no-history", true, true)
    val warn = pref("browser.tabs.warnOnClose", false, true)
    val rewind = pref("zen.pinned-tab-manager.restore-pinned-tabs-to-pinned-url", false)
    val apart = pref("zen.workspaces.separate-essentials", true, true)
    val closeKey = pref("zen.pinned-tab-manager.close-shortcut-behavior", "reset-unload-switch")
    val cycle = pref("browser.ctrlTab.sortByRecentlyUsed", false, true)
    val skipAsleep = pref("zen.tabs.ctrl-tab.ignore-pending-tabs", false, true)
    val skipEssentials = pref("zen.tabs.ctrl-tab.ignore-essential-tabs", false, true)

    // ---- 컨테이너 ----
    val follow = pref("zen.workspaces.force-container-workspace", false)
    val plain = pref("zen.workspaces.hide-default-container-indicator", true)

    // ---- 링크 ----
    val glance = pref("zen.glance.open-essential-external-links", true, true)
    val glanceKey = pref("zen.glance.activation-modifiers", "shift")

    // ---- 검색 ----
    val secretHints = pref("browser.search.suggest.enabled.private", false)
    val spaceKey = pref("zen.urlbar.site-search.space-key", false)

    // ---- 언어 ----
    /** 사이트에 알려 줄 언어. 비어 있으면 폰의 언어예요. */
    val tongues = pref("intl.accept_languages", "", true)
    val translate = pref("browser.translations.enable", true)
    val offer = pref("browser.translations.automaticallyPopup", true)

    // ---- 연동 ----
    val links = pref("zen.integrations.enabled", true, true)
    val gmail = pref("zen.integrations.gmail.enabled", true, true)
    val notion = pref("zen.integrations.notion.enabled", true, true)
    val figma = pref("zen.integrations.figma.enabled", true, true)

    // ---- 고급 ----
    val smooth = pref("general.smoothScroll", true)
    val caret = pref("accessibility.browsewithcaret", false, true)
    val seek = pref("accessibility.typeaheadfind", false, true)
    val drm = pref("media.eme.enabled", true, true)
    val pip = pref("media.videocontrols.picture-in-picture.video-toggle.enabled", true, true)
    val haptic = pref("zen.haptic-feedback.enabled", true)
    val flash = pref("zen.view.compact.toolbar-flash-popup", false)

    /** PC 젠과 맞추는 설정. */
    val shared: List<Pref<*>> = every.filter { it.shared }
}

operator fun <T : Any> Local.get(p: Pref<T>): T = p.of(zen)
fun <T : Any> Local.with(p: Pref<T>, value: T): Local = copy(zen = p.put(zen, value))
fun <T : Any> Browser.put(p: Pref<T>, value: T) = set { it.with(p, value) }

/** PC 젠과 마지막으로 맞춘 설정. [account]가 바뀌면 처음부터 다시 맞춰요. */
@Serializable data class Matched(val account: String? = null, val base: Map<String, JsonPrimitive> = emptyMap(), val at: String? = null)

/** 엔소에 먼저 있던, 젠과 이름만 다른 켜고 끄는 설정. */
private class Tie(val name: String, val usual: Boolean, val get: (Local) -> Boolean, val put: (Local, Boolean) -> Local)

private val TIES = listOf(
    Tie("browser.urlbar.suggest.searches", true, { it.suggest }, { l, on -> l.copy(suggest = on) }),
    Tie("browser.urlbar.suggest.history", true, { it.past }, { l, on -> l.copy(past = on) }),
)
private const val NORMAL = "zen.spaces-sync.normal-tabs"

/**
 * 설정을 PC 젠과 주고받을 때 엔소 쪽을 맡아요.
 *
 * 보안 설정(추적 방지, HTTPS, 비밀번호 저장)과 영상 자동 재생은 폰에서 따로 정해요. PC의 값으로 폰이 덜 안전해지면 안 돼요.
 */
class Settings(private val core: Core) : PrefHost {
    private val local get() = core.local.value
    private val account get() = core.side.value.account
    override val prefState: PrefState get() = local.matched?.takeIf { it.account == account }?.let { PrefState(it.base, it.at) } ?: PrefState()

    override fun mine(): Map<String, JsonPrimitive> = mine(local, core.side.value.syncsNormalTabs)
    fun mine(l: Local, normal: Boolean): Map<String, JsonPrimitive> = buildMap {
        for (p in Zen.shared) put(p.name, l.zen[p.name] ?: JsonNull)
        for (t in TIES) put(t.name, t.get(l).let { if (it == t.usual) JsonNull else JsonPrimitive(it) })
        put(NORMAL, if (normal) JsonPrimitive(true) else JsonNull)
    }

    override fun matched(take: Map<String, JsonPrimitive>, state: PrefState) {
        core.browser.set { l ->
            var out = l
            for ((name, v) in take) {
                val tie = TIES.firstOrNull { it.name == name }
                out = when {
                    tie != null -> tie.put(out, v.booleanOrNull ?: tie.usual)
                    name == NORMAL -> out
                    v is JsonNull -> out.copy(zen = out.zen - name)
                    else -> out.copy(zen = out.zen + (name to v))
                }
            }
            out.copy(matched = Matched(account, state.base.orEmpty(), state.at))
        }
        state.base?.get(NORMAL)?.let { v -> core.account.update { it.copy(normalTabs = v.booleanOrNull == true) } }
    }
}
