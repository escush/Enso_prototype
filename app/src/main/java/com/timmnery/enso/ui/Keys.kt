package com.timmnery.enso.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.input.TextFieldValue
import android.os.SystemClock
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.timmnery.enso.L
import com.timmnery.enso.Local
import com.timmnery.enso.MainActivity
import com.timmnery.enso.Zen
import com.timmnery.enso.get
import com.timmnery.enso.core.*
import com.timmnery.enso.host
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.concept.engine.EngineSession
import org.mozilla.geckoview.GeckoView

/**
 * 단축키로 하는 일 하나. 처음 키는 PC 젠(윈도우)과 같아요.
 *
 * @param page 열린 탭이 있어야 하면 true.
 * @param again 누르고 있으면 되풀이하는지.
 * @param stay 떠 있는 카드나 화면을 그대로 두고 하는지. 아니면 먼저 닫아요.
 */
class Shortcut(val id: String, val name: String, keys: String = "", val page: Boolean = false, val again: Boolean = false, val stay: Boolean = false, val run: Keys.(String) -> Unit) {
    val keys = keys.split(" ").mapNotNull(Combo::parse)
}
class Shortcuts(val name: String, val all: List<Shortcut>)

private fun tool(id: String, name: String, keys: String = ""): Shortcut { val t = BY_ID.getValue(id); return Shortcut(id, name, keys, t.page) { tab -> t.run(ui, tab, activity) } }

val SHORTCUTS = listOf(
    Shortcuts(L("젠"), listOf(
        Shortcut("compact", L("사이드바 축소 모드"), "Ctrl+S", stay = true) { ui.side() },
        Shortcut("list", L("탭 목록 잠깐 보기"), "Ctrl+Alt+S", stay = true) { if (!ui.covered) ui.drawer = !ui.drawer && !ui.docked },
        Shortcut("spaceNext", L("다음 스페이스"), "Ctrl+Alt+Right", again = true) { space(1) },
        Shortcut("spacePrev", L("이전 스페이스"), "Ctrl+Alt+Left", again = true) { space(-1) },
        Shortcut("splitV", L("좌우로 나눠 보기"), "Ctrl+Alt+V", page = true) { split(it, "vsep") },
        Shortcut("splitH", L("위아래로 나눠 보기"), "Ctrl+Alt+H", page = true) { split(it, "hsep") },
        Shortcut("splitG", L("격자로 나눠 보기"), "Ctrl+Alt+G", page = true) { split(it, "grid") },
        Shortcut("unsplit", L("분할 끝내기"), "Ctrl+Alt+U", page = true) { id -> b.edit { it.endSplit(id) } },
        Shortcut("split", L("함께 볼 탭 고르기"), "Ctrl+Shift+8", page = true) { BY_ID.getValue("split").run(ui, it, activity) },
        Shortcut("pin", L("탭 고정하고 풀기"), "Ctrl+Shift+D", page = true) { id -> if (b.lib[id]?.normal == false) { b.unpin(id); b.note(L("탭 고정을 풀었어요")) { b.pin(id) } } else BY_ID.getValue("pin").run(ui, id, activity) },
        Shortcut("clear", L("고정 안 한 탭 모두 닫기"), "Ctrl+Shift+K") { ui.clear(b.space) },
        tool("copy", L("주소 복사"), "Ctrl+Shift+C"),
        Shortcut("markdown", L("마크다운으로 주소 복사"), "Ctrl+Alt+Shift+C", page = true) { id -> b.live(id)?.content?.let { copy(ui, "[${it.title}](${it.url})") } },
        Shortcut("expand", L("글랜스를 탭으로 열기"), "Ctrl+O") { b.keepGlance() },
        Shortcut("library", L("라이브러리"), "Alt+Shift+L", stay = true) { open(Screen.Library()) },
    )),
    Shortcuts(L("탭"), listOf(
        Shortcut("plus", L("새 탭"), "Ctrl+T Ctrl+Shift+A") { ui.newTab() },
        tool("secret", L("새 비밀 탭"), "Ctrl+Shift+P"),
        Shortcut("close", L("탭 닫기"), "Ctrl+W Ctrl+F4", stay = true) { close(it) },
        tool("reopen", L("닫은 탭 다시 열기"), "Ctrl+Shift+T"),
        tool("twin", L("탭 복제")),
        Shortcut("tabNext", L("다음 탭"), "Ctrl+Tab Ctrl+PageDown", again = true) { walk(1) },
        Shortcut("tabPrev", L("이전 탭"), "Ctrl+Shift+Tab Ctrl+PageUp", again = true) { walk(-1) },
    )),
    Shortcuts(L("페이지"), listOf(
        Shortcut("address", L("주소 입력"), "Ctrl+L Alt+D F6") { ui.address() },
        Shortcut("search", L("검색"), "Ctrl+K Ctrl+E") { ui.sheet = Sheet.Command("", newTab = b.current == null) },
        tool("back", L("뒤로"), "Alt+Left"),
        tool("forward", L("앞으로"), "Alt+Right"),
        tool("reload", L("새로고침"), "Ctrl+R F5"),
        Shortcut("fresh", L("저장된 것 없이 새로고침"), "Ctrl+Shift+R Ctrl+F5", page = true) { ui.core.sessions.reload(it, EngineSession.LoadUrlFlags.select(EngineSession.LoadUrlFlags.BYPASS_CACHE)) },
        Shortcut("home", L("스페이스 첫 화면"), "Alt+Home") { b.closeGlance(); b.fresh.value = false; b.home.value = true },
        Shortcut("find", L("페이지에서 찾기"), "Ctrl+F", page = true) { ui.sheet = Sheet.Find },
        Shortcut("findNext", L("다음 찾기"), "Ctrl+G F3", page = true, again = true, stay = true) { seek(it, true) },
        Shortcut("findPrev", L("이전 찾기"), "Ctrl+Shift+G Shift+F3", page = true, again = true, stay = true) { seek(it, false) },
        Shortcut("zoomIn", L("크게 보기"), "Ctrl+= Ctrl+Shift+=", page = true, again = true) { zoom(it, 1) },
        Shortcut("zoomOut", L("작게 보기"), "Ctrl+-", page = true, again = true) { zoom(it, -1) },
        Shortcut("zoomReset", L("원래 크기로 보기"), "Ctrl+0", page = true) { zoom(it, 0) },
        Shortcut("reader", L("읽기 모드"), "F9", page = true) { id -> val t = b.live(id); if (t?.readerState?.active == true) ui.reader?.hideReaderView(t) else BY_ID.getValue("reader").run(ui, id, activity) },
        Shortcut("mute", L("소리 끄고 켜기"), "Ctrl+M", page = true) { mute(it) },
        tool("bookmark", L("북마크 추가"), "Ctrl+D"),
        tool("scrap", L("스크랩"), "Ctrl+Shift+L"),
        tool("capture", L("전체 캡처"), "Ctrl+Shift+S"),
        tool("keep", L("페이지 저장"), "Ctrl+Alt+Shift+S"),
        tool("print", L("인쇄"), "Ctrl+P"),
        tool("source", L("페이지 소스"), "Ctrl+U"),
        tool("site", L("사이트 정보"), "Ctrl+I"),
        tool("clean", L("화면 꽉 채우기"), "F11"),
    )),
    Shortcuts(L("열기"), listOf(
        Shortcut("bookmarks", L("북마크"), "Ctrl+B Ctrl+Shift+O", stay = true) { open(Screen.Library(1)) },
        Shortcut("links", "Link Library", "Ctrl+Alt+L", stay = true) { open(Screen.Library(LINKS)) },
        Shortcut("history", L("방문 기록"), "Ctrl+H Ctrl+Shift+H", stay = true) { open(Screen.Library()) },
        Shortcut("downloads", L("다운로드"), "Ctrl+J", stay = true) { open(Screen.Library(2)) },
        tool("addons", L("확장 프로그램"), "Ctrl+Shift+F"),
        Shortcut("wipe", L("기록 지우기"), "Ctrl+Shift+Delete") { ui.sheet = Sheet.Wipe },
        Shortcut("settings", L("설정"), "Ctrl+,", stay = true) { open(Screen.Settings) },
    )),
)
private val BY_KEY = SHORTCUTS.flatMap { it.all }.associateBy { it.id }
private val USUAL = BY_KEY.mapValues { it.value.keys }
private fun shortcut(id: String): Shortcut? = BY_KEY[id] ?: BY_ID[id]?.let { tool(id, it.name) }
fun keymap(l: Local) = Keymap(USUAL, l.mine.shortcuts)

/** 사이트에도 같은 단축키가 있을 때 누가 먼저인지: ask(한 번은 사이트, 두 번은 엔소), zen(엔소), website(사이트). 처음 값은 젠과 같아요. */
fun clash(l: Local, id: String, c: Combo?): String = l.mine.clash[id] ?: if (c?.polite == true) "ask" else "zen"
/** 탭을 여닫는 키처럼 사이트에 넘기면 안 되는 것. */
val RESERVED = setOf("plus", "close", "reopen", "secret", "address", "tabNext", "tabPrev", "settings")

/** 숫자로 바로 가는 키. 자리가 정해져 있어서 바꾸지 않아요. */
private fun number(c: Combo): Shortcut? {
    val n = c.key.singleOrNull()?.digitToIntOrNull() ?: return null
    return when (c.copy(key = "")) {
        Combo("", alt = true) -> Shortcut("space", L("스페이스 1~10으로 가기")) { b.lib.spaces.getOrNull((n + 9) % 10)?.let { s -> b.goSpace(s.id) } }
        Combo("", ctrl = true) -> if (n == 0) null else Shortcut("tab", L("탭 1~8로 가기")) { val all = row(); (if (n == 9) all.lastOrNull() else all.getOrNull(n - 1))?.let(b::select) }
        else -> null
    }
}

private val CODES: Map<Int, String> = buildMap {
    for (i in 0..25) put(KeyEvent.KEYCODE_A + i, "${'A' + i}")
    for (i in 0..9) { put(KeyEvent.KEYCODE_0 + i, "$i"); put(KeyEvent.KEYCODE_NUMPAD_0 + i, "$i") }
    for (i in 0..11) put(KeyEvent.KEYCODE_F1 + i, "F${i + 1}")
    putAll(listOf(KeyEvent.KEYCODE_TAB to "Tab", KeyEvent.KEYCODE_DPAD_LEFT to "Left", KeyEvent.KEYCODE_DPAD_RIGHT to "Right", KeyEvent.KEYCODE_DPAD_UP to "Up", KeyEvent.KEYCODE_DPAD_DOWN to "Down",
        KeyEvent.KEYCODE_PAGE_UP to "PageUp", KeyEvent.KEYCODE_PAGE_DOWN to "PageDown", KeyEvent.KEYCODE_MOVE_HOME to "Home", KeyEvent.KEYCODE_MOVE_END to "End", KeyEvent.KEYCODE_FORWARD_DEL to "Delete",
        KeyEvent.KEYCODE_INSERT to "Insert", KeyEvent.KEYCODE_SPACE to "Space", KeyEvent.KEYCODE_ENTER to "Enter", KeyEvent.KEYCODE_NUMPAD_ENTER to "Enter", KeyEvent.KEYCODE_ESCAPE to "Esc",
        KeyEvent.KEYCODE_EQUALS to "=", KeyEvent.KEYCODE_NUMPAD_ADD to "=", KeyEvent.KEYCODE_MINUS to "-", KeyEvent.KEYCODE_NUMPAD_SUBTRACT to "-", KeyEvent.KEYCODE_COMMA to ",", KeyEvent.KEYCODE_PERIOD to ".",
        KeyEvent.KEYCODE_SLASH to "/", KeyEvent.KEYCODE_SEMICOLON to ";", KeyEvent.KEYCODE_APOSTROPHE to "'", KeyEvent.KEYCODE_LEFT_BRACKET to "[", KeyEvent.KEYCODE_RIGHT_BRACKET to "]", KeyEvent.KEYCODE_BACKSLASH to "\\", KeyEvent.KEYCODE_GRAVE to "`"))
}

/** 단축키를 받아서 알맞은 일을 해요. 폰에 연결한 키보드, 덱스, 원핸드 오퍼레이션 같은 제스처 앱이 보낸 키를 모두 받아요. */
class Keys(val ui: Ui, val activity: MainActivity) {
    val b get() = ui.browser
    private var seen = 0L to 0
    private val held = mutableSetOf<Int>()
    /** 제스처 앱이 따로 누른 Ctrl, Alt, Shift와 누른 때. 진짜 키보드는 키마다 함께 눌린 키를 알려 줘요. */
    private val mods = mutableMapOf<Int, Long>()
    /** 방금 누른 키가 진짜 키보드의 것인지. */
    private var firm = false
    /** 페이지가 쓰는지 기다리는 일. */
    private var ready: Shortcut? = null
    /** 사이트가 방금 가져간 단축키와 그때. 곧바로 한 번 더 누르면 엔소가 해요. */
    private var taken = "" to 0L
    private var wait: Job? = null

    /**
     * 여기서 처리했으면 true. 자판 앱보다 먼저 한 번, 화면에 가기 전에 또 한 번 불러도 한 번만 일해요.
     * 사이트에도 단축키가 있는 키는 페이지에 먼저 보내고, 페이지가 쓰지 않았다는 답이 오면 그때 해요.
     */
    fun take(e: KeyEvent): Boolean {
        val code = e.keyCode
        MODS[code]?.let { bit -> if (e.action == KeyEvent.ACTION_DOWN) mods[bit] = SystemClock.uptimeMillis() else if (e.action == KeyEvent.ACTION_UP) { mods -= bit; if (bit == KeyEvent.META_CTRL_ON) trail = emptyList() }; return false }
        // 제스처 앱이 보낸 키는 누른 때가 늘 같을 수 있어서, 손을 떼면 잊어요.
        if (e.action == KeyEvent.ACTION_UP) { seen = 0L to 0; return held.remove(code) }
        if (e.action != KeyEvent.ACTION_DOWN) return false
        if (seen == e.eventTime to code) return code in held
        seen = e.eventTime to code
        if (e.repeatCount == 0) held.remove(code)
        if (e.isMetaPressed || ui.core.guard.locked.value) return false
        firm = e.deviceId > 0
        val meta = if (firm) e.metaState else mods.filterValues { SystemClock.uptimeMillis() - it < 1_500 }.keys.fold(e.metaState) { a, x -> a or x }
        val c = Combo(CODES[code] ?: return false, meta and KeyEvent.META_CTRL_ON != 0, meta and KeyEvent.META_ALT_ON != 0, meta and KeyEvent.META_SHIFT_ON != 0)
        fun eat(): Boolean { held += code; return true }

        if (ui.sheet is Sheet.Key) return if (catch(c)) eat() else false
        if (c == Combo("Esc")) return if (escape()) eat() else false
        if (ui.screens.lastOrNull() == Screen.Welcome || ui.browser.ask.value != null || ui.sheet.let { it is Sheet.Ask || it is Sheet.Confirm || it is Sheet.Download || it is Sheet.Permission }) return false
        val s = keymap(b.local.value).find(c)?.let(::shortcut) ?: number(c) ?: return false
        if (e.repeatCount > 0 && !s.again) return code in held
        val how = clash(b.local.value, s.id, c)
        if (how == "ask" && taken.first == s.id && SystemClock.uptimeMillis() - taken.second < 2_000) { taken = "" to 0L; go(s); return eat() }
        if (how != "zen" && !ui.covered && !ui.drawer && activity.currentFocus is GeckoView && target()?.let { b.live(it)?.content?.url?.startsWith("http") } == true) {
            ready = s; wait?.cancel(); wait = activity.lifecycleScope.launch { delay(400); answer(false) }
            return false
        }
        go(s); return eat()
    }

    /** 페이지의 답. 페이지가 그 키를 썼으면 아무 일도 하지 않아요. 답할 수 없는 페이지면 잠깐 기다렸다가 해요. */
    fun answer(used: Boolean) {
        val s = ready ?: return; ready = null; wait?.cancel()
        if (!used) go(s) else if (clash(b.local.value, s.id, keymap(b.local.value).of(s.id).firstOrNull()) == "ask") { taken = s.id to SystemClock.uptimeMillis(); b.note(L("사이트의 단축키예요. 한 번 더 누르면 ‘{0}’", s.name)) }
    }

    private fun go(s: Shortcut) {
        if (!s.stay) { ui.sheet = null; ui.screens.clear(); ui.drawer = false }
        if (ui.full && s.id != "mute") activity.leaveFullscreen()
        val tab = target()
        if (s.page && tab == null) return
        s.run(this, tab.orEmpty())
    }

    /** 지금 보는 탭. 글랜스가 떠 있으면 글랜스, 잠긴 스페이스면 없어요. */
    private fun target(): String? = b.glance.value ?: b.current?.id?.takeUnless { b.lib[it]?.essential == false && b.hidden(b.space) }

    private fun escape(): Boolean {
        when {
            b.ask.value != null -> b.ask.value = null
            ui.sheet != null || ui.screens.isNotEmpty() && ui.screens.last() != Screen.Welcome || ui.full -> activity.onBackPressedDispatcher.onBackPressed()
            b.glance.value != null -> activity.unglance()
            ui.drawer || ui.core.boosts.zapping.value != null -> activity.onBackPressedDispatcher.onBackPressed()
            else -> return false
        }
        return true
    }

    // ---- 일 ----

    fun open(s: Screen) { val same = ui.screens.lastOrNull() == s; ui.screens.clear(); if (same) ui.sheet = null else ui.show(s) }

    fun close(id: String) = when {
        ui.sheet != null && ui.sheet != Sheet.Find || ui.screens.isNotEmpty() -> activity.onBackPressedDispatcher.onBackPressed()
        id.isEmpty() -> Unit
        id == b.glance.value -> activity.unglance()
        b.lib.splitWith(id) != null -> b.closePane(id)
        else -> b.close(id)
    }

    /** 사이드바에 보이는 순서대로의 탭. 접어 둔 폴더의 탭은 빼요. */
    fun row(): List<String> = when {
        b.secret.value -> if (b.veiled) emptyList() else b.secrets()
        b.hidden(b.space) -> b.essentials(b.space).map { it.id }
        else -> b.essentials(b.space).map { it.id } + lines(b.lib, b.space, b.local.value.collapsed, emptyMap(), b.current?.id).flatMap { l -> when (l) { is NodeLine -> if (l.node is Node.Folder) emptyList() else b.tabsIn(l.node); is TileLine -> l.nodes.filter { it !is Node.Folder }.flatMap(b::tabsIn); else -> emptyList() } }.map { it.id }
    }
    /** Ctrl+Tab으로 넘기는 동안의 차례와 지금 자리. 최근에 본 순서로 넘길 때, Ctrl을 떼기 전까지는 순서가 바뀌지 않아야 해요. */
    private var trail = emptyList<String>(); private var spot = 0; private var turned = 0L
    fun walk(by: Int) {
        val l = b.local.value; val now = b.current?.id; val time = SystemClock.uptimeMillis()
        // 젠처럼, 건너뛰기로 한 탭은 빼요.
        fun mine() = this@Keys.row().filter { it == now || !(l[Zen.skipEssentials] && b.lib[it]?.essential == true) && !(l[Zen.skipAsleep] && b.live(it)?.engineState?.engineSession == null) }
        val again = trail.isNotEmpty() && time - turned < if (mods.isEmpty() && !firm) 1_500 else 30_000
        if (!again || !l[Zen.cycle]) { trail = mine().let { all -> if (l[Zen.cycle]) all.sortedByDescending { b.live(it)?.lastAccess ?: 0 } else all }; spot = trail.indexOf(now) }
        turned = time; if (trail.isEmpty()) return
        b.closeGlance(); spot = if (spot < 0) (if (by > 0) 0 else trail.lastIndex) else (spot + by).mod(trail.size)
        val to = trail[spot]; if (b.lib[to] != null || b.live(to) != null) b.select(to) else trail = emptyList()
    }
    fun space(by: Int) { val all = b.lib.spaces; b.goSpace(all[(all.indexOfFirst { it.id == b.space } + by).mod(all.size)].id) }

    /** 젠처럼, 나눠 보는 중이면 모양만 바꾸고 아니면 다음 탭과 나눠 봐요. */
    fun split(id: String, grid: String) {
        val now = b.lib.splitWith(id)
        if (now != null) { b.edit { it.edit(now.id, "gridType" to grid.json()) }; return }
        if (b.lib[id] == null) { b.note(L("비밀 탭은 나눠 볼 수 없어요")); return }
        val all = row(); val at = all.indexOf(id)
        val next = (1 until all.size).map { all[(at + it).mod(all.size)] }.firstOrNull { it != id && b.lib.splitWith(it) == null }
        if (next != null) b.split(id, next, grid) else b.note(L("이 스페이스에 다른 탭이 없어요"))
    }

    fun seek(id: String, on: Boolean) { if (ui.sheet == Sheet.Find) b.live(id)?.engineState?.engineSession?.findNext(on) else if (!ui.covered) ui.sheet = Sheet.Find }

    fun zoom(id: String, step: Int) {
        val c = b.live(id)?.content ?: return; val site = host(c.url); if (!c.url.startsWith("http") || site.isEmpty()) return
        val now = ui.core.boosts.zoom(site, c.private)
        val next = when { step > 0 -> ZOOMS.firstOrNull { it > now } ?: now; step < 0 -> ZOOMS.lastOrNull { it < now } ?: now; else -> null }
        ui.core.boosts.zoom(site, next, c.private); b.note("${next ?: ui.core.local.value.mine.page}%")
    }

    fun mute(id: String) { val m = b.live(id)?.mediaSessionState; if (m == null) b.note(L("소리 나는 영상이 없어요")) else m.controller.muteAudio(!m.muted) }

    // ---- 키 바꾸기 ----

    private fun catch(c: Combo): Boolean {
        when {
            c == Combo("Esc") -> ui.sheet = null
            c == Combo("Enter") -> save()
            c.ctrl || c.alt || c.usable -> choose(c)
            else -> return false
        }
        return true
    }
    /** 이 키를 쓸지 물어봐요. 글을 쓰거나 번호로 옮겨 다닐 때 필요한 키는 쓸 수 없어요. */
    fun choose(c: Combo) { ui.caught = c; ui.refused = !c.usable || number(c) != null }
    fun save() { val s = ui.sheet as? Sheet.Key ?: return; val c = ui.caught?.takeIf { !ui.refused } ?: return; keep(s.id) { it.change(s.id, c) }; ui.sheet = null }
    fun keep(id: String, change: (Keymap) -> Map<String, String>) = b.set { it.copy(mine = it.mine.copy(shortcuts = change(keymap(it)))) }

    /** 안드로이드의 단축키 목록(윈도우 키 + /)에 보여 줄 것. */
    fun list(): List<KeyboardShortcutGroup> {
        val map = keymap(b.local.value); val codes = CODES.entries.reversed().associate { it.value to it.key }
        return SHORTCUTS.map { g -> KeyboardShortcutGroup(g.name, g.all.mapNotNull { s -> map.of(s.id).firstOrNull()?.let { c ->
            KeyboardShortcutInfo(s.name, codes[c.key] ?: return@let null, (if (c.ctrl) KeyEvent.META_CTRL_ON else 0) or (if (c.alt) KeyEvent.META_ALT_ON else 0) or (if (c.shift) KeyEvent.META_SHIFT_ON else 0))
        } }) }
    }

    private companion object {
        val MODS = mapOf(KeyEvent.KEYCODE_CTRL_LEFT to KeyEvent.META_CTRL_ON, KeyEvent.KEYCODE_CTRL_RIGHT to KeyEvent.META_CTRL_ON, KeyEvent.KEYCODE_ALT_LEFT to KeyEvent.META_ALT_ON, KeyEvent.KEYCODE_ALT_RIGHT to KeyEvent.META_ALT_ON, KeyEvent.KEYCODE_SHIFT_LEFT to KeyEvent.META_SHIFT_ON, KeyEvent.KEYCODE_SHIFT_RIGHT to KeyEvent.META_SHIFT_ON)
        val ZOOMS = listOf(30, 50, 67, 80, 90, 100, 110, 120, 133, 150, 170, 200, 240, 300)
    }
}

// ---- 설정 ----

/** 진짜 키보드가 연결되어 있는지. */
@Composable fun keyboard(): Boolean = LocalConfiguration.current.let { it.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY && it.hardKeyboardHidden != android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES }

fun Ui.key(id: String) { caught = null; refused = false; sheet = Sheet.Key(id) }

@Composable
fun KeysScreen() {
    val ui = LocalUi.current; val ink = LocalInk.current; val local by ui.browser.local.collectAsState(); val map = keymap(local)
    @Composable fun Line(name: String, keys: String?, onClick: (() -> Unit)? = null) =
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).then(if (onClick != null) Modifier.tap(ink.cardText, RoundedCornerShape(12.dp), onClick = onClick) else Modifier).heightIn(min = 46.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(name, ink.cardText, Modifier.weight(1f)); Spacer(Modifier.width(12.dp))
            if (keys == "") Icon(Ic.reload, ink.cardFaint, 18.dp) else if (keys == null) Label(L("없음"), ink.cardFaint, size = 13.sp) else Box(Modifier.background(ink.cardSoft, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 4.dp)) { Label(keys, ink.cardText, size = 13.sp) }
        }
    var find by remember { mutableStateOf(TextFieldValue()) }; val q = find.text.trim().lowercase().replace(" ", "")
    fun has(name: String, keys: String?) = q.isEmpty() || q in name.lowercase().replace(" ", "") || keys != null && q in keys.lowercase().replace(" ", "")
    Frame(L("단축키"), trailing = { IconButton(Ic.plus, L("다른 기능에 단축키 붙이기"), ink.cardText) { ui.sheet = Sheet.Tools(L("어떤 기능에 붙일까요?"), null, "", none = false) { t -> if (t != null) ui.key(t) } } }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Label(L("PC 젠과 같은 키예요. 연결한 키보드, 덱스, 원핸드 오퍼레이션 같은 제스처 앱에서 보낸 키를 모두 받아요. 누르면 바꿀 수 있어요"), ink.cardFaint, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), size = 13.sp, lines = 3) }
            item { Field(find, { find = it }, L("기능 이름이나 키로 찾기"), Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) }
            // 바꾼 것을 맨 위에 모아서 보여 줘요.
            val more = (local.mine.shortcuts.keys + local.mine.clash.keys).mapNotNull(::shortcut)
            val all = (if (more.isEmpty()) SHORTCUTS else listOf(Shortcuts(L("내 단축키"), more)) + SHORTCUTS).map { g -> g to g.all.filter { has(it.name, map.of(it.id).firstOrNull()?.label) } }
            all.forEachIndexed { i, (g, some) ->
                val fixed = (if (g === SHORTCUTS[0]) listOf(L("스페이스 1~10으로 가기") to "Alt + 1 ~ 0") else if (g === SHORTCUTS[1]) listOf(L("탭 1~8로 가기") to "Ctrl + 1 ~ 8", L("마지막 탭으로 가기") to "Ctrl + 9") else emptyList()).filter { has(it.first, it.second) }
                if (some.isNotEmpty() || fixed.isNotEmpty()) item("h$i") { Head(g.name) }
                items(fixed, key = { it.second }) { Line(it.first, it.second) }
                items(some, key = { "$i${it.id}" }) { s -> Line(s.name, map.of(s.id).firstOrNull()?.label) { ui.key(s.id) } }
            }
            if (all.all { it.second.isEmpty() }) item { Empty(L("찾는 단축키가 없어요")) }
            if (more.isNotEmpty() && q.isEmpty()) item { Spacer(Modifier.height(10.dp)); Line(L("모든 단축키를 처음으로 되돌리기"), "") { ui.sheet = Sheet.Confirm(L("모든 단축키를 처음으로 되돌릴까요?"), L("바꾸거나 붙인 단축키가 지워져요"), L("되돌리기")) { ui.browser.set { it.copy(mine = it.mine.copy(shortcuts = emptyMap(), clash = emptyMap())) } } } }
        }
    }
}

/** 화면에서 고르는 자판. 세 쪽이에요. */
private val PADS = listOf(
    L("글자") to listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM").map { r -> r.map(Char::toString) },
    L("숫자와 기호") to listOf("1234567890", "-=[]\\;'", ",./`").map { r -> r.map(Char::toString) },
    L("기능") to listOf((1..6).map { "F$it" }, (7..12).map { "F$it" }, listOf("Left", "Right", "Up", "Down", "Tab", "Space"), listOf("Home", "End", "PageUp", "PageDown", "Insert", "Delete")),
)

@Composable
fun ColumnScope.KeyCard(id: String) {
    val ui = LocalUi.current; val ink = LocalInk.current; val local by ui.browser.local.collectAsState(); val map = keymap(local); val keys = LocalActivity.current.keys
    val s = shortcut(id) ?: return; val now = map.of(id); val pick = ui.caught; val other = pick?.let(map::find)?.takeIf { it != id }?.let(::shortcut)
    // 고르기 전에는 지금 키와 같은 조합에서 시작해요. 연결한 키보드로 누르면 화면의 자판도 따라가요.
    var mods by remember(id) { mutableStateOf(now.firstOrNull()?.copy(key = "") ?: Combo("", ctrl = true)) }; val held = pick?.copy(key = "") ?: mods
    var pad by remember(id) { mutableIntStateOf(PADS.indexOfFirst { (_, rows) -> rows.any { now.firstOrNull()?.key in it } }.coerceAtLeast(0)) }
    LaunchedEffect(pick) { if (pick != null) { mods = pick.copy(key = ""); PADS.indexOfFirst { (_, rows) -> rows.any { pick.key in it } }.takeIf { it >= 0 }?.let { pad = it } } }
    fun hold(c: Combo) { mods = c; if (pick != null) keys.choose(c.copy(key = pick.key)) }
    CardTitle(s.name)
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).background(ink.cardSoft, RoundedCornerShape(16.dp)).padding(vertical = 16.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(pick?.label ?: now.joinToString("   ") { it.label }.ifEmpty { L("없음") }, if (pick == null || ui.refused) ink.cardFaint else ink.cardText, size = if (pick == null && now.size > 1) 15.sp else 20.sp, weight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Label(when {
            ui.refused -> L("글을 쓰거나 번호로 옮겨 다닐 때 필요한 키라서 쓸 수 없어요")
            other != null -> L("지금은 ‘{0}’의 키예요. 저장하면 여기로 옮겨 와요", other.name)
            pick != null -> L("저장을 누르면 바뀌어요")
            else -> L("아래에서 고르거나, 키보드나 제스처로 눌러 보세요")
        }, ink.cardFaint, size = 13.sp, lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
    @Composable fun Cap(text: String, on: Boolean, modifier: Modifier, small: Boolean = false, onClick: () -> Unit) =
        Box(modifier.height(42.dp).background(if (on) ink.accentOnCard else ink.cardSoft, RoundedCornerShape(10.dp)).tap(ink.cardText, RoundedCornerShape(10.dp), onClick = onClick), Alignment.Center) {
            Label(text, if (!on) ink.cardText else if (ink.accentOnCard.lum() > .55f) androidx.compose.ui.graphics.Color(0xFF1A1A1A) else androidx.compose.ui.graphics.Color.White, size = if (small) 12.sp else 15.sp, weight = FontWeight.Medium)
        }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            Cap("Ctrl", held.ctrl, Modifier.weight(1f)) { hold(held.copy(ctrl = !held.ctrl)) }; Cap("Alt", held.alt, Modifier.weight(1f)) { hold(held.copy(alt = !held.alt)) }; Cap("Shift", held.shift, Modifier.weight(1f)) { hold(held.copy(shift = !held.shift)) }
        }
        Row(Modifier.padding(top = 4.dp, bottom = 2.dp), Arrangement.spacedBy(8.dp)) { Chips(PADS.mapIndexed { i, p -> i to p.first }, pad) { pad = it } }
        val rows = PADS[pad].second; val most = rows.maxOf { it.size }
        // 쪽을 바꿔도 카드 높이가 그대로여야 버튼이 움직이지 않아요.
        Column(Modifier.height(42.dp * 4 + 5.dp * 3), Arrangement.spacedBy(5.dp)) {
            rows.forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
                val side = (most - row.size) / 2f; if (side > 0) Spacer(Modifier.weight(side))
                row.forEach { k -> Cap(Combo(k).label, pick?.key == k, Modifier.weight(1f), most <= 6) { keys.choose(held.copy(key = k)) } }
                if (side > 0) Spacer(Modifier.weight(side))
            } }
        }
    }
    // 젠처럼, 사이트에도 같은 단축키가 있을 때 누가 먼저인지 정해요.
    if (id !in RESERVED && (now.isNotEmpty() || pick != null)) {
        val how = clash(local, id, now.firstOrNull())
        Label(L("사이트에도 같은 단축키가 있으면"), ink.cardFaint, Modifier.padding(start = 20.dp, bottom = 6.dp), size = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
            Chips(listOf("ask" to L("한 번은 사이트, 두 번은 엔소"), "zen" to L("엔소 먼저"), "website" to L("사이트 먼저")), how) { v -> ui.browser.set { it.copy(mine = it.mine.copy(clash = it.mine.clash + (id to v))) } }
        }
    }
    if (id in local.mine.shortcuts && id in USUAL) MenuRow(L("처음 키로 되돌리기"), Ic.reload) { keys.keep(id) { m -> local.mine.shortcuts - id }; ui.sheet = null }
    if (now.isNotEmpty()) MenuRow(L("단축키 없애기"), Ic.close) { keys.keep(id) { it.change(id, null) }; ui.sheet = null }
    Buttons(L("취소"), L("저장"), enabled = pick != null && !ui.refused, no = { ui.sheet = null }) { keys.save() }
}
