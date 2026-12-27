package com.timmnery.enso.ui

import kotlinx.coroutines.launch
import com.timmnery.enso.get
import com.timmnery.enso.L
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.timmnery.enso.Account
import com.timmnery.enso.Fill
import com.timmnery.enso.core.Library
import com.timmnery.enso.gecko
import com.timmnery.enso.search
import kotlin.math.roundToInt
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.EngineView
import mozilla.components.feature.session.SessionFeature
import mozilla.components.feature.session.SwipeRefreshFeature
import mozilla.components.ui.widgets.VerticalSwipeRefreshLayout
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.Keyboard

/** 페이지를 그리거나 내려놓을 때마다 알려 줘요. */
private class Watched(private val view: EngineView, private val then: () -> Unit) : EngineView by view {
    override fun render(session: EngineSession) { view.render(session); then() }
    override fun release() { view.release(); then() }
    override fun asView() = view.asView()
}

/**
 * 웹페이지 하나를 그리는 자리.
 *
 * @param bar 페이지 위에 겹쳐 놓인 아래 막대의 높이. 막대가 숨으면 페이지가 그만큼 더 보여요.
 * @param alone 자판이 올라올 때 이 페이지 하나만 줄어들면 true. 나눠 보기에서는 칸마다 줄어드는 만큼이 달라서 false예요.
 * @param floating 다른 페이지 위에 떠 있으면 true. 그래야 모서리가 둥글게 잘려요.
 */
@Composable
fun Pane(tabId: String, modifier: Modifier = Modifier, bar: Dp = 0.dp, floating: Boolean = false, refresh: Boolean = true, alone: Boolean = true) {
    val ui = LocalUi.current; val core = ui.core; val context = LocalContext.current
    val engine: EngineView = remember { core.page(context).also { v -> gecko(v.asView())?.let { if (floating) it.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW); Keyboard.quiet(it) } } }
    val pull = remember { VerticalSwipeRefreshLayout(context).apply { addView(engine.asView(), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) } }
    val fill = remember { Fill(context, core.fills).apply { addView(pull, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) } }
    val height = with(LocalDensity.current) { bar.toPx() }
    val crashed = watch(tabId) { it.page(tabId)?.engineState?.crashed == true }
    Box(modifier.onSizeChanged { if (com.timmnery.enso.BuildConfig.TEST) android.util.Log.i("ensoB", "size $it"); ui.panes[tabId] = it to height.roundToInt() }) {
        AndroidView({ fill }, Modifier.fillMaxSize())
        // 당겨서 새로고침은 설정에서 끌 수 있어요. 따로 두어서, 켜고 꺼도 페이지를 다시 그리지 않아요.
        val tug = refresh && LocalMine.current.tug
        DisposableEffect(tabId, tug) {
            val swipe = if (tug) SwipeRefreshFeature(core.store, core.sessions.reload, pull, tabId = tabId) else null
            if (tug) swipe?.start() else { pull.isRefreshing = false; pull.isEnabled = false }
            onDispose { swipe?.stop() }
        }
        DisposableEffect(tabId) {
            val page = SessionFeature(core.store, core.sessions.goBack, core.sessions.goForward, Watched(engine) { fill.attach(); ui.stay.face(tabId, gecko(engine.asView())?.session) }, tabId)
            engine.selectionActionDelegate = Picked(ui)
            page.start()
            onDispose { page.stop() }
        }
        // 뒤로 가서 나오는 페이지도 예전 폭일 수 있어서, 이 탭에서는 주소가 바뀔 때도 해요.
        val stale by core.stale.collectAsState(); val turn = stale[tabId]; val where = if (turn != null) watch(tabId) { it.page(tabId)?.content?.url } else null
        LaunchedEffect(tabId, turn, where) { if (turn != null) try { pull.setPadding(0, 0, 0, 1); kotlinx.coroutines.delay(1_500) } finally { pull.setPadding(0, 0, 0, 0) } }
        // 카드나 메뉴를 닫은 뒤에도 화살표와 스페이스로 바로 읽을 수 있게, 키보드가 있으면 보는 페이지에 커서를 돌려줘요.
        if (keyboard()) {
            val glance by ui.browser.glance.collectAsState(); val now = currentId(); val ask by ui.browser.ask.collectAsState()
            val here = !ui.covered && !ui.drawer && ask == null && tabId == (glance ?: now)
            LaunchedEffect(here, tabId) { if (here) gecko(engine.asView())?.requestFocus() }
        }
        SideEffect { ui.panes[tabId]?.let { (size, _) -> ui.panes[tabId] = size to height.roundToInt() } }
        LaunchedEffect(height) { engine.setDynamicToolbarMaxHeight(height.roundToInt()) }
        LaunchedEffect(height) { snapshotFlow { -(height * ui.hide).roundToInt() }.collect { engine.setVerticalClipping(it) } }
        // 자판이 올라와도 페이지의 글은 다시 짜지 않고 보이는 자리만 줄어요. 그래서 닫을 때도 출렁이지 않아요.
        val density = LocalDensity.current; val nav = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        LaunchedEffect(tabId, alone, height) {
            snapshotFlow { if (alone) (ui.board.page - height.roundToInt() - if (floating) nav.getBottom(density) else ui.board.base).coerceAtLeast(0) else 0 }.collect { n -> if (com.timmnery.enso.BuildConfig.TEST) android.util.Log.i("ensoB", "lost $n"); gecko(engine.asView())?.session?.let { Keyboard.lost(it, n) } }
        }
        if (bar > 0.dp) LaunchedEffect(tabId) {
            val was = ui.hidden; ui.hidden = false
            var sum = 0f
            // 숨어 있던 하단 바를 잠깐만 보여 주기로 했으면 다시 숨겨요.
            if (was && ui.browser.local.value.let { it[com.timmnery.enso.Zen.flash] && it.mine.hideBar }) launch { kotlinx.coroutines.delay(1_300); if (sum == 0f && ui.board.page == 0) ui.hidden = true }
            engine.verticalScrollDelta.collect { d ->
                if (d == 0f) return@collect
                sum = if (sum * d < 0) d else sum + d
                if (sum > 60) ui.hidden = ui.browser.local.value.mine.hideBar && ui.board.page == 0 else if (sum < -40) ui.hidden = false
            }
        }
        if (crashed) Box(Modifier.fillMaxSize().background(LocalInk.current.card), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label(L("이 탭이 멈췄어요"), LocalInk.current.cardText, size = 17.sp, weight = FontWeight.SemiBold); Spacer(Modifier.height(16.dp))
                Button(L("다시 열기")) { core.sessions.crashRecovery.invoke(listOf(tabId)) }
            }
        }
    }
}

/** 페이지에서 글을 길게 눌러 골랐을 때 나오는 메뉴에 더하는 것. */
private class Picked(private val ui: Ui) : mozilla.components.concept.engine.selection.SelectionActionDelegate {
    private val names = linkedMapOf("enso.search" to L("검색"), "enso.translate" to L("번역"), "enso.memo" to L("메모에 담기")).apply { if (ui.solo != null) keys.retainAll(setOf("enso.search")) }
    override fun getAllActions() = names.keys.toTypedArray()
    override fun isActionAvailable(id: String, selectedText: String) = id in names && selectedText.isNotBlank()
    override fun getActionTitle(id: String): CharSequence? = names[id]
    /** 우리 것을 다른 앱의 것보다 앞에 둬요. 엔진이 주는 순서대로 두면 다른 앱이 많을 때 맨 뒤로 밀려요. */
    override fun sortedActions(actions: Array<String>): Array<String> {
        val (mine, theirs) = actions.partition { it in names }; val at = theirs.indexOfFirst { it == android.content.Intent.ACTION_PROCESS_TEXT || it.endsWith("SELECT_ALL") || it.endsWith("PASTE_AS_PLAIN_TEXT") }.let { if (it < 0) theirs.size else it }
        val (others, own) = theirs.drop(at).partition { it == android.content.Intent.ACTION_PROCESS_TEXT }
        return (theirs.take(at) + mine + own + others).toTypedArray()
    }
    override fun performAction(id: String, selectedText: String): Boolean {
        val b = ui.browser; val text = selectedText.trim()
        ui.solo?.let { it.browse(b.local.value.search.url.replace("%s", java.net.URLEncoder.encode(text, "UTF-8"))); return true }
        when (id) {
            "enso.search" -> b.open(b.local.value.search.url.replace("%s", java.net.URLEncoder.encode(text, "UTF-8")), parent = b.current?.id)
            "enso.translate" -> ui.sheet = Sheet.Words(text.take(5_000))
            "enso.memo" -> { val url = b.current?.content?.takeIf { !it.private }?.url; b.set { it.copy(memos = listOf(com.timmnery.enso.Memo(Library.newFolderId(), text, System.currentTimeMillis(), url)) + it.memos) }; b.notes.tryEmit(com.timmnery.enso.Note(L("메모에 담았어요"), { ui.sheet = Sheet.Memos }, L("보기"))) }
            else -> return false
        }
        return true
    }
}

/** 보이는 탭들의 자리. 나눠 보기는 최대 네 칸이에요. */
private fun seats(n: Int, grid: String, w: Dp, h: Dp, gap: Dp, x: Float, y: Float): List<DpRect> {
    fun cut(total: Dp, at: Float) = (total - gap) * at
    val kind = if (grid == "vsep" && w < 520.dp && h > w) "hsep" else grid
    return when {
        n <= 1 -> listOf(DpRect(0.dp, 0.dp, w, h))
        n == 2 -> if (kind == "hsep") { val c = cut(h, y); listOf(DpRect(0.dp, 0.dp, w, c), DpRect(0.dp, c + gap, w, h)) } else { val c = cut(w, x); listOf(DpRect(0.dp, 0.dp, c, h), DpRect(c + gap, 0.dp, w, h)) }
        kind == "vsep" -> { val c = (w - gap * (n - 1)) / n; List(n) { DpRect((c + gap) * it, 0.dp, (c + gap) * it + c, h) } }
        kind == "hsep" -> { val c = (h - gap * (n - 1)) / n; List(n) { DpRect(0.dp, (c + gap) * it, w, (c + gap) * it + c) } }
        else -> { val cx = cut(w, x); val cy = cut(h, y); listOf(DpRect(0.dp, 0.dp, cx, cy), DpRect(cx + gap, 0.dp, w, if (n == 3) h else cy), DpRect(0.dp, cy + gap, cx, h), DpRect(cx + gap, cy + gap, w, h)).take(n) }
    }
}

/**
 * 탭마다 쓰던 화면을 기억해요. 칸을 닫거나 자리를 바꿔도 남은 페이지는 쓰던 화면에 그대로 있어서 깜빡이지 않고,
 * 한 페이지가 두 화면에 동시에 붙는 일도 없어요.
 */
private class Slots {
    private var now = emptyMap<String, Int>()
    fun of(tabs: List<String>): Map<String, Int> {
        if (now.keys == tabs.toSet()) return now
        val keep = now.filterKeys(tabs::contains)
        val free = ((now.values - keep.values.toSet()).sorted() + (0..Library.MAX_SPLIT * 2)).distinct().filter { it !in keep.values }.iterator()
        now = keep + tabs.filter { it !in keep }.associateWith { free.next() }
        return now
    }
}

/** 이 탭과 함께 보이는 탭들. 나눠 보는 중이면 칸마다 하나씩이에요. */
fun together(lib: Library, id: String): List<String> = lib.splitWith(id)?.list("tabs")?.filter { lib[it]?.isTab == true }?.take(Library.MAX_SPLIT)?.takeIf { id in it } ?: listOf(id)

@Composable
fun Pages(id: String, tabs: List<String>, skin: Skin, full: Size, bar: Dp, top: Dp, bottom: Dp, modifier: Modifier = Modifier) {
    val ui = LocalUi.current; val lib = library(); val ink = LocalInk.current
    val split = lib.splitWith(id)
    LaunchedEffect(tabs) { if (tabs.size > 1) tabs.forEach(ui.browser::load) }
    val site = watch { s -> s.tabs.firstOrNull { it.content.fullScreen }?.id }; val screen = site ?: ui.player?.tab
    val part = split?.id?.let { ui.ratios[it] } ?: Offset(.5f, .5f); val x = part.x; val y = part.y
    val slots = remember { Slots() }.of(tabs)
    val gap = 6.dp; val density = LocalDensity.current
    // 나눠 보기에서는 하단 바가 늘 보이니 그만큼 비워 둬요.
    LaunchedEffect(tabs.size) { if (tabs.size > 1) ui.hidden = false }
    val activity = LocalActivity.current; val film = if (site != null) remember(site) { Cinema(ui, activity) } else null
    val own = watch(screen) { s -> s.tab(screen)?.content?.url.orEmpty() }.let { "youtube.com" in it }
    BoxWithConstraints((if (tabs.size > 1 && screen == null) modifier.padding(bottom = bar) else modifier).then(if (film != null) Modifier.cinema(film, own) else Modifier)) {
        val tall = maxWidth < 520.dp && maxHeight > maxWidth
        LaunchedEffect(tall) { ui.tall = tall }
        val kind = (split?.str("gridType") ?: "vsep").let { if (it == "vsep" && tall) "hsep" else it }
        val rects = seats(tabs.size, kind, maxWidth, maxHeight, gap, x, y)
        tabs.withIndex().sortedBy { slots[it.value] }.forEach { (i, tab) ->
            key(slots[tab]) {
                val whole = screen == tab; val gone = screen != null && screen in tabs && !whole
                val r = if (whole) DpRect(0.dp, 0.dp, maxWidth, maxHeight) else if (gone) DpRect(0.dp, 0.dp, 1.dp, 1.dp) else rects[i]
                var at by remember { mutableStateOf(Offset.Zero) }
                Box(Modifier.offset(r.left, r.top).size(r.right - r.left, r.bottom - r.top).onGloballyPositioned { at = it.positionInRoot() }
                    .then(if (tabs.size > 1) Modifier.pointerInput(tab) { awaitEachGesture { awaitFirstDown(false, PointerEventPass.Initial); if (ui.browser.current?.id != tab) ui.browser.select(tab) } } else Modifier)) {
                    if (tabs.size == 1 || lib[tab] != null) Pane(tab, Modifier.fillMaxSize(), bar = if (tabs.size == 1 && screen == null) bar else 0.dp, alone = tabs.size == 1)
                    if (screen == null) {
                        val t = if (tabs.size > 1) maxOf(top, 10.dp) else top; val b = if (tabs.size > 1) maxOf(bottom, 10.dp) else bottom
                        if (t > 0.dp || b > 0.dp) Corners(skin, full, { at }, t, b)
                        if (tabs.size > 1 && tab != id) Coming(tab)
                        if (tabs.size > 1 && tab == id) Box(Modifier.fillMaxSize().border(2.dp, ink.accent, RoundedCornerShape(topStart = t, topEnd = t, bottomStart = b, bottomEnd = b)))
                    }
                }
            }
        }
        if (film != null) CinemaTools(film)
        // 칸 사이의 선: 끌면 크기가 바뀌고, 누르면 분할 화면 메뉴가 나와요.
        if (split != null && tabs.size > 1 && screen == null) {
            val w = maxWidth; val h = maxHeight; val menu = { ui.sheet = Sheet.SplitMenu(id) }
            val cross = tabs.size > 2 && kind == "grid"; val sizable = tabs.size == 2 || cross
            val drag = if (!sizable) Modifier else Modifier.pointerInput(split.id, kind, w, h) {
                detectDragGestures { c, d ->
                    c.consume()
                    val now = ui.ratios[split.id] ?: Offset(.5f, .5f); val down = kind == "hsep"
                    ui.ratios[split.id] = with(density) { Offset(if (down) now.x else (now.x + d.x / w.toPx()).coerceIn(.2f, .8f), if (down || cross) (now.y + d.y / h.toPx()).coerceIn(.2f, .8f) else now.y) }
                }
            }
            @Composable fun Line(left: Dp, top: Dp, wide: Dp, high: Dp) = Box(Modifier.offset(left, top).size(wide, high).then(drag).pointerInput(id) { detectTapGestures { menu() } })
            @Composable fun Grip(cx: Dp, cy: Dp, wide: Dp, high: Dp, pill: Modifier) =
                Box(Modifier.offset(cx - wide / 2, cy - high / 2).size(wide, high).then(drag).tap(ink.accent, CircleShape, label = L("분할 화면 메뉴"), onClick = menu), Alignment.Center) { Box(pill.background(ink.accent, CircleShape)) }
            if (cross) {
                val cx = rects[0].right + gap / 2; val cy = rects[0].bottom + gap / 2
                Line(cx - gap / 2, 0.dp, gap, h); Line(0.dp, cy - gap / 2, w, gap)
                Grip(cx, cy, 44.dp, 44.dp, Modifier.size(14.dp))
            } else rects.dropLast(1).forEach { r ->
                if (kind == "hsep") { Line(0.dp, r.bottom, w, gap); Grip(w / 2, r.bottom + gap / 2, 84.dp, 40.dp, Modifier.size(44.dp, 5.dp)) }
                else { Line(r.right, 0.dp, gap, h); Grip(r.right + gap / 2, h / 2, 40.dp, 84.dp, Modifier.size(5.dp, 44.dp)) }
                // 나란히 열기를 쓰는 동안만 화살표가 보여요. 화살표가 가리키는 칸에 링크가 열려요.
                val local by ui.browser.local.collectAsState(); val to = local.aside[split.id]?.takeIf { tabs.size == 2 }
                if (to != null) { val down = kind == "hsep"
                    Way(tabs.indexOf(to), down, if (down) Modifier.offset(w / 2 + 34.dp, r.bottom + gap / 2 - 21.dp) else Modifier.offset(r.right + gap / 2 - 21.dp, h / 2 + 34.dp)) {
                        val next = when (tabs.indexOf(to)) { 1 -> 0; 0 -> -1; else -> 1 }; ui.browser.aside(id, tabs.getOrNull(next).orEmpty())
                        ui.browser.note(when { next < 0 -> L("누른 칸에서 링크를 열어요"); down -> if (next == 1) L("누른 링크를 아래 칸에 열어요") else L("누른 링크를 위 칸에 열어요"); else -> if (next == 1) L("누른 링크를 오른쪽 칸에 열어요") else L("누른 링크를 왼쪽 칸에 열어요") })
                    } }
            }
        }
    }
}

/** 옆 칸이 페이지를 받는 동안 그 칸의 위쪽에 보이는 얇은 선. 주소창에는 지금 칸만 나오니까요. */
@Composable
private fun Coming(tab: String) {
    val ink = LocalInk.current; val n = watch(tab) { it.tab(tab)?.content?.let { c -> if (c.loading) c.progress else 100 } ?: 100 }; if (n == 100) return
    val far by androidx.compose.animation.core.animateFloatAsState(n / 100f, label = "coming")
    Box(Modifier.fillMaxWidth(far.coerceAtLeast(.06f)).height(3.dp).background(ink.accent))
}

/** 누른 링크가 열리는 칸을 가리키는 화살표. [to]는 받는 칸의 차례이고, 음수면 누른 칸에서 열려요. */
@Composable
private fun Way(to: Int, down: Boolean, modifier: Modifier, tap: () -> Unit) {
    val ink = LocalInk.current; val on = to >= 0; val turn by androidx.compose.animation.core.animateFloatAsState((if (down) 90f else 0f) + if (to == 0) 180f else 0f, label = "way")
    Box(modifier.size(42.dp).tap(ink.accent, CircleShape, label = L("링크를 여는 칸 바꾸기"), onClick = tap), Alignment.Center) {
        Box(Modifier.size(26.dp).shadow(3.dp, CircleShape).background(if (on) ink.accent else ink.card, CircleShape), Alignment.Center) {
            if (on) Icon(Ic.forward, if (ink.accent.lum() > .55f) Color(0xFF1A1A1A) else Color.White, 15.dp, modifier = Modifier.rotate(turn), weight = 2.6f) else Box(Modifier.size(6.dp).background(ink.cardFaint, CircleShape))
        }
    }
}

/** 페이지를 떠나지 않고 링크를 잠깐 띄워 보는 카드. */
@Composable
fun Glance(wide: Boolean) {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val activity = LocalActivity.current
    val id by b.glance.collectAsState()
    val open = remember { Animatable(0f) }
    val now = id ?: return
    LaunchedEffect(now) { open.snapTo(0f); open.animateTo(1f, tween(220)) }
    val title = watch(now) { it.tab(now)?.content?.title }.orEmpty(); val url = watch(now) { it.tab(now)?.content?.url }.orEmpty()
    // 폰에 있는 PDF는 카드가 아니라 화면 가득 보여줘요.
    val file = ui.file?.takeIf { url.startsWith("content:") }
    if (ui.player?.tab == now) { Pane(now, Modifier.fillMaxSize().background(Color.Black), floating = true, refresh = false); return }
    if (file != null) {
        Column(Modifier.fillMaxSize().background(ink.card).pointerInput(Unit) { detectTapGestures { } }.windowInsetsPadding(clear()).pulled(ui.sheet == null && ui.screens.isEmpty())) {
            FileBar(file) { activity.shut(file) }
            Pane(now, Modifier.fillMaxWidth().weight(1f), floating = true, refresh = false)
        }
        return
    }
    val parent = watch(now) { s -> s.tab(now)?.parentId?.takeIf { p -> s.tab(p)?.content?.private == false } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .42f * open.value)).pointerInput(Unit) { detectTapGestures { activity.unglance() } }) {
        Column(Modifier.align(Alignment.Center).windowInsetsPadding(clear()).padding(horizontal = if (wide) 56.dp else 10.dp, vertical = if (wide) 18.dp else 12.dp).fillMaxSize()
            .pulled(ui.sheet == null && ui.screens.isEmpty()).graphicsLayer { scaleX = .94f + .06f * open.value; scaleY = scaleX; alpha = open.value }
            .shadow(24.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(ink.card).pointerInput(Unit) { detectTapGestures { } }) {
            Row(Modifier.fillMaxWidth().height(50.dp).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Ic.close, L("글랜스 닫기"), ink.cardText, size = 20.dp) { activity.unglance() }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Label(title.ifBlank { com.timmnery.enso.host(url) }, ink.cardText, size = 14.sp, weight = FontWeight.Medium); if (title.isNotBlank()) Label(com.timmnery.enso.host(url), ink.cardFaint, size = 12.sp) }
                val web = url.startsWith("http")
                if (parent != null && web) IconButton(Ic.split, L("나란히 열기"), ink.cardText, size = 20.dp) { b.keepGlance(parent) }
                if (web) IconButton(Ic.expand, L("탭으로 열기"), ink.cardText, size = 20.dp) { b.keepGlance() }
            }
            Pane(now, Modifier.fillMaxWidth().weight(1f), floating = true, refresh = false)
        }
    }
}

/** 모질라 로그인 화면. */
@Composable
fun LoginPane(modifier: Modifier = Modifier) = Pane(Account.LOGIN, modifier, refresh = false)
