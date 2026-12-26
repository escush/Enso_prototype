package com.timmnery.enso.ui

import com.timmnery.enso.L
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.FeedItem
import com.timmnery.enso.core.*
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.concept.engine.mediasession.MediaSession

// ---- 목록 한 줄 ----

sealed interface Line { val key: String }
class NodeLine(val node: Node, val depth: Int, val folder: String?, val pinned: Boolean, val next: String?, val open: Boolean = false) : Line { override val key get() = node.id }
class FeedLine(val folder: String, val item: FeedItem, val depth: Int) : Line { override val key get() = "$folder|${item.url}" }
class NewLine(val count: Int) : Line { override val key get() = "new" }
data object HeadLine : Line { override val key get() = "head" }

fun lines(lib: Library, space: String, collapsed: Set<String>, feeds: Map<String, com.timmnery.enso.Feed>, now: String?): List<Line> = buildList {
    /** 접힌 폴더 안에 지금 보는 탭이 있으면 젠처럼 그 탭만 폴더 아래에 보여줘요. */
    fun seen(f: Node.Folder): Pair<Node, String>? = f.children.firstNotNullOfOrNull { n -> when (n) { is Node.Folder -> seen(n); is Node.Split -> if (n.tabs.any { it.id == now }) n to f.id else null; is Node.Tab -> if (n.id == now) n to f.id else null } }
    fun add(nodes: List<Node>, depth: Int, folder: String?, pinned: Boolean) {
        nodes.forEachIndexed { i, n ->
            val open = n is Node.Folder && n.id !in collapsed
            add(NodeLine(n, depth, folder, pinned, nodes.getOrNull(i + 1)?.id, open))
            if (n is Node.Folder && open) { feeds[n.id]?.items?.forEach { add(FeedLine(n.id, it, depth + 1)) }; add(n.children, depth + 1, n.id, true) }
            else if (n is Node.Folder && now != null) seen(n)?.let { (t, at) -> add(NodeLine(t, depth + 1, at, true, null, false)) }
        }
    }
    add(HeadLine)
    add(lib.pinned(space), 0, null, true)
    val open = lib.open(space)
    add(NewLine(open.size))
    add(open, 0, null, false)
}

// ---- 끌어서 옮기기 ----

sealed interface Target {
    data class At(val place: Place, val pinned: Boolean, val line: String, val below: Boolean, val depth: Int) : Target
    data class Into(val folder: String) : Target
    data class Space(val id: String) : Target
    data object Essential : Target
}

@Stable
class Drag {
    var id by mutableStateOf<String?>(null)
    var at by mutableStateOf(Offset.Zero)
    var target by mutableStateOf<Target?>(null)
    var origin by mutableStateOf(Offset.Zero)
    val rows = mutableMapOf<String, Rect>()
    val spaces = mutableMapOf<String, Rect>()
    var essentials: Rect? = null
    var list: Rect? = null

    fun aim(space: String, all: List<Line>, lib: Library) {
        val p = at; val rec = lib[id] ?: return
        spaces.entries.firstOrNull { it.value.inflate(6f).contains(p) }?.let { target = Target.Space(it.key); return }
        if (rec.isTab && essentials?.contains(p) == true) { target = Target.Essential; return }
        val line = all.firstOrNull { l -> rows[l.key]?.let { p.y >= it.top && p.y < it.bottom } == true }
        val r = line?.let { rows[it.key] }
        val f = if (r == null) 1f else (p.y - r.top) / r.height
        val openFirst = all.dropWhile { it !is NewLine }.filterIsInstance<NodeLine>().firstOrNull()
        val canOpen = rec.kind != Kind.FOLDER
        target = when {
            line is HeadLine -> all.filterIsInstance<NodeLine>().firstOrNull { it.pinned }.let { Target.At(Place(space, before = it?.node?.id), true, "head", true, 0) }
            line is NewLine -> if (f < .5f || !canOpen) Target.At(Place(space), true, "new", false, 0) else Target.At(Place(space, before = openFirst?.node?.id), false, "new", true, 0)
            line is FeedLine -> Target.Into(line.folder)
            line is NodeLine && !line.pinned && !canOpen -> Target.At(Place(space), true, "new", false, 0)
            line is NodeLine && line.node.id == id -> null
            line is NodeLine && line.node is Node.Folder && f > .28f && (f < .72f || line.open) -> Target.Into(line.node.id)
            line is NodeLine && f < .5f -> Target.At(Place(space, line.folder, line.node.id), line.pinned, line.key, false, line.depth)
            line is NodeLine -> Target.At(Place(space, line.folder, line.next.takeIf { it != id } ?: after(all, line)), line.pinned, line.key, true, line.depth)
            canOpen -> all.lastOrNull()?.let { Target.At(Place(space), false, it.key, true, 0) }
            else -> null
        }
    }

    /** 바로 다음이 끌고 있는 것 자신이면 그다음 것 앞에 놓아요. */
    private fun after(all: List<Line>, line: NodeLine): String? = if (line.next == null) null else all.filterIsInstance<NodeLine>().firstOrNull { it.node.id == line.next }?.next
}

/** 누르기, 길게 누르기(메뉴), 길게 눌러 끌기를 한 번에 처리해요. */
fun Modifier.hold(key: Any?, label: String, color: Color, onTap: () -> Unit, onMenu: () -> Unit, drag: Drag? = null, onStart: () -> Unit = {}, onMove: () -> Unit = {}, onDrop: () -> Unit = {}): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    val tap by rememberUpdatedState(onTap); val menu by rememberUpdatedState(onMenu)
    val start by rememberUpdatedState(onStart); val move by rememberUpdatedState(onMove); val drop by rememberUpdatedState(onDrop)
    var top by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { top = it.boundsInRoot().topLeft }
        .indication(source, ripple(color = color))
        .semantics { contentDescription = label; onClick { tap(); true }; onLongClick { menu(); true } }
        .pointerInput(key) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val press = PressInteraction.Press(down.position)
                scope.launch { source.emit(press) }
                var cancelled = false
                val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation().also { if (it == null) cancelled = true } }
                scope.launch { source.emit(if (up != null) PressInteraction.Release(press) else PressInteraction.Cancel(press)) }
                if (up != null) { up.consume(); tap(); return@awaitEachGesture }
                if (cancelled) return@awaitEachGesture
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                var far = false; var sum = Offset.Zero
                val done = drag(down.id) { c ->
                    sum += c.position - c.previousPosition; c.consume()
                    if (drag != null) {
                        if (!far && sum.getDistance() > viewConfiguration.touchSlop) { far = true; start() }
                        if (far) { drag.at = top + c.position; move() }
                    }
                }
                if (far) { if (done) drop() else drag?.id = null } else if (done || drag == null) menu()
            }
        }
}

// ---- 사이드바 ----

@Composable
fun Sidebar(modifier: Modifier = Modifier, docked: Boolean) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser
    val lib = library(); val local by b.local.collectAsState(); val secret by b.secret.collectAsState()
    val spaces = lib.spaces
    val now = if (secret) spaces.size else spaces.indexOfFirst { it.id == b.space }.coerceAtLeast(0)
    val pager = rememberPagerState(now) { spaces.size + 1 }
    val drag = remember { Drag() }
    // 비밀 탭 화면은 직접 넘겼을 때만 들어가요. 다른 기기에서 스페이스가 지워져 화면이 밀렸을 때 저절로 들어가지 않게 해요.
    var hand by remember { mutableIntStateOf(-1) }; val count by rememberUpdatedState(spaces.size)
    LaunchedEffect(pager) { pager.interactionSource.interactions.collect { if (it is androidx.compose.foundation.interaction.DragInteraction.Start) hand = count } }
    // 고른 스페이스와 넘긴 화면을 서로 맞춰요.
    LaunchedEffect(now) { if (pager.currentPage != now) pager.animateScrollToPage(now) }
    LaunchedEffect(pager.settledPage) {
        val p = pager.settledPage
        if (p == spaces.size) { if (!b.secret.value) { if (hand == spaces.size) b.hide() else pager.scrollToPage(now) } } else spaces.getOrNull(p)?.let { if (it.id != b.space || b.secret.value) { if (!docked) ui.drawer = true; b.goSpace(it.id) } }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.onGloballyPositioned { origin = it.boundsInRoot().topLeft; drag.origin = origin }) {
        Column(Modifier.fillMaxSize()) {
            if (docked) TopRow()
            HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 0, userScrollEnabled = drag.id == null, key = { spaces.getOrNull(it)?.id ?: "secret" }) { page ->
                val space = spaces.getOrNull(page)
                if (space == null) SecretPage(docked) else SpacePage(lib, space, drag)
            }
            MediaBar(docked)
            BottomRow(spaces, now, drag, docked)
        }
        DragGhost(lib, drag)
    }
}

@Composable
private fun TopRow() {
    val ui = LocalUi.current; val ink = LocalInk.current; val id = currentId()
    val back = watch(id) { it.tab(id)?.content?.canGoBack == true }; val fwd = watch(id) { it.tab(id)?.content?.canGoForward == true }; val loading = watch(id) { it.tab(id)?.content?.loading == true }
    Column(Modifier.padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.sidebar, L("사이드바 숨기기"), ink.text, box = 40.dp, size = 20.dp) { ui.browser.set { it.copy(compact = !it.compact) }; ui.drawer = false }
            Spacer(Modifier.weight(1f))
            IconButton(Ic.back, L("뒤로"), ink.text, box = 40.dp, size = 20.dp, enabled = back) { id?.let(ui.browser::back) }
            IconButton(Ic.forward, L("앞으로"), ink.text, box = 40.dp, size = 20.dp, enabled = fwd) { id?.let { ui.core.sessions.goForward(it) } }
            IconButton(if (loading) Ic.close else Ic.reload, if (loading) L("불러오기 멈추기") else L("새로고침"), ink.text, box = 40.dp, size = 20.dp, enabled = id != null) { id?.let { if (loading) ui.core.sessions.stopLoading(it) else ui.core.sessions.reload(it) } }
        }
        Pill(Modifier.fillMaxWidth().padding(vertical = 4.dp), id)
    }
}

/** 지금 주소를 보여주는 알약 모양 칸. 누르면 주소창이 열려요. */
@Composable
fun Pill(modifier: Modifier, id: String?, more: Boolean = true, onLong: (() -> Unit)? = null) {
    val ui = LocalUi.current; val ink = LocalInk.current; val mine by rememberUpdatedState(LocalMine.current); val activity = LocalActivity.current
    val url = watch(id) { it.tab(id)?.content?.url }; val progress = watch(id) { it.tab(id)?.content?.let { c -> if (c.loading) c.progress else 100 } ?: 100 }
    // 아직 접속하기 전이라 모르는 것은 위험하다고 하지 않아요.
    val risky = watch(id) { it.tab(id)?.content?.let { c -> !c.securityInfo.isSecure && (c.url.startsWith("http://") || c.securityInfo is mozilla.components.browser.state.state.SecurityInfo.Insecure) } == true }
    val shown by animateFloatAsState(progress / 100f, label = "progress")
    Row(modifier.height(42.dp).clip(round(13)).background(ink.soft).hold("pill", L("주소창"), ink.text, { ui.address() }, { onLong?.invoke() ?: ui.chosen(mine.hold, id, activity) { ui.address() } }), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.fillMaxSize()) {
            if (progress < 100) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(shown.coerceIn(.04f, 1f)).height(2.dp).background(ink.accent))
            Row(Modifier.fillMaxSize().padding(start = 13.dp, end = if (more && id != null) 2.dp else 13.dp), verticalAlignment = Alignment.CenterVertically) {
                if (url != null && url.startsWith("http") && risky && progress == 100) Label(L("안전하지 않음"), ink.danger, Modifier.tap(ink.text, label = L("사이트 정보")) { id?.let { ui.sheet = Sheet.Site(it) } }.padding(vertical = 8.dp).padding(end = 7.dp), size = 12.sp)
                else if (id == null) { Icon(Ic.search, ink.faint, 17.dp); Spacer(Modifier.width(9.dp)) }
                val title = watch(id) { it.tab(id)?.content?.title }
                Label(url?.let { when (LocalMine.current.label) { "title" -> title?.ifBlank { null } ?: it; "url" -> it.removePrefix("https://"); else -> com.timmnery.enso.host(it).ifEmpty { it } } } ?: L("검색 또는 주소 입력"), if (id == null) ink.faint else ink.text, Modifier.weight(1f), size = 14.sp)
                if (id != null && foreign(id)) { val done = watch(id) { it.tab(id)?.translationsState?.isTranslated == true }; IconButton(Ic.translate, L("번역"), if (done) ink.accent else ink.faint, box = 38.dp, size = 18.dp) { ui.sheet = Sheet.Translate } }
                if (more && id != null) IconButton(Ic.more, L("페이지 메뉴"), ink.faint, box = 38.dp, size = 19.dp) { ui.sheet = Sheet.PageMenu }
            }
        }
    }
}

@Composable
private fun SpacePage(lib: Library, space: Rec, drag: Drag) {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current
    val local by b.local.collectAsState(); val unlocked by b.unlocked.collectAsState()
    if (space.id in local.locked && space.id !in unlocked) { LockedPage(space); return }
    val now = currentId(); val all = remember(lib, space.id, local.collapsed, local.feeds, now) { lines(lib, space.id, local.collapsed, local.feeds, now) }
    val essentials = remember(lib, space.id) { lib.essentials(space.id) }
    val list = rememberLazyListState()
    val here = space.id == b.space
    val moves by rememberUpdatedState(all)
    // 위나 아래 끝에서 끌고 있으면 목록을 움직여요.
    LaunchedEffect(drag.id != null, here) {
        while (drag.id != null && here) {
            val r = drag.list; if (r != null) { val y = drag.at.y; val step = when { y < r.top + 70 -> -14f; y > r.bottom - 70 -> 14f; else -> 0f }; if (step != 0f) { list.dispatchRawDelta(step); drag.aim(b.space, moves, b.lib) } }
            delay(16)
        }
    }
    // 스페이스 단추 위에 잠깐 머물면 그 스페이스로 넘어가요.
    LaunchedEffect(drag.target) { (drag.target as? Target.Space)?.let { if (it.id != b.space) { delay(650); b.goSpace(it.id) } } }
    val start = { id: String -> drag.id = id }
    val move = { drag.aim(b.space, moves, b.lib) }
    val drop = { drop(ui, drag) }
    LazyColumn(Modifier.fillMaxSize().onGloballyPositioned { if (here) drag.list = it.boundsInRoot() }, list, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp)) {
        if (essentials.isNotEmpty()) item("essentials") { Essentials(essentials, here, drag, start, move, drop) }
        items(all, key = { it.key }) { line ->
            DisposableEffect(line.key) { onDispose { drag.rows.remove(line.key) } }
            Box(Modifier.fillMaxWidth().onGloballyPositioned { if (here) drag.rows[line.key] = it.boundsInRoot() }.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                when (line) {
                    HeadLine -> SpaceHead(space)
                    is NewLine -> NewRow(line, space.id)
                    is FeedLine -> FeedRow(line)
                    is NodeLine -> when (val n = line.node) {
                        is Node.Folder -> FolderRow(n, line, drag, { start(n.id) }, move, drop)
                        is Node.Split -> SplitRow(n, line, drag, { start(n.id) }, move, drop)
                        is Node.Tab -> TabRow(n.rec, line.depth, drag, { start(n.id) }, move, drop)
                    }
                }
            }
        }
    }
}

private fun drop(ui: Ui, drag: Drag) {
    val id = drag.id; val target = drag.target; val b = ui.browser
    drag.id = null; drag.target = null
    if (id == null || target == null) return
    val rec = b.lib[id] ?: return
    when (target) {
        is Target.At -> { if (rec.normal && target.pinned) b.pin(id); b.edit { it.move(id, target.place, target.pinned) } }
        is Target.Into -> { if (rec.normal) b.pin(id); b.edit { it.move(id, Place(it.spaceOf(target.folder) ?: b.space, target.folder)) } }
        is Target.Space -> if (b.lib.spaceOf(id) != target.id || rec.essential) b.moveTo(id, target.id)
        Target.Essential -> b.essential(id)
    }
}

/** 에센셜을 한 줄에 몇 개씩 놓을지. */
private fun perRow(n: Int, width: Dp, want: Int): Int {
    if (want > 0) return minOf(want, n.coerceAtLeast(1))
    val fit = ((width + 6.dp) / 58.dp).toInt().coerceAtLeast(3)
    return when { n <= 3 -> n.coerceAtLeast(1); n <= fit -> n; n % fit in 1..(fit / 2) && fit > 3 && n <= (fit - 1) * 2 -> fit - 1; else -> fit }
}

/** 하단 바에서 올라온 목록이 다 보이려면 필요한 높이. */
@Composable
fun sidebarHeight(width: Dp): Dp {
    val ui = LocalUi.current; val b = ui.browser
    val lib = library(); val local by b.local.collectAsState(); val secret by b.secret.collectAsState(); val unlocked by b.unlocked.collectAsState()
    val hidden = watch { s -> s.tabs.count { it.content.private && !it.id.startsWith(com.timmnery.enso.Browser.GLANCE) } }
    val sync by ui.core.account.view.collectAsState(); val sound = playing(); val now = currentId(); val veil = veiled()
    val list = remember(lib, local.space, local.collapsed, local.feeds, local.locked, local.mine, unlocked, secret, veil, hidden, width, now) {
        if (secret && veil) 220.dp
        else if (secret) (44 + 42 + hidden * 43 + if (hidden > 0) 42 else 0).dp
        else if (local.space in local.locked && local.space !in unlocked) 220.dp
        else {
            val space = local.space?.takeIf { lib[it] != null } ?: lib.spaces.first().id
            val ess = lib.essentials(space).size
            val per = perRow(ess, width - 16.dp, local.mine.perRow)
            (if (ess > 0) ((ess + per - 1) / per * 54 + 4).dp else 0.dp) + lines(lib, space, local.collapsed, local.feeds, now).sumOf { l -> when (l) { HeadLine -> 44; is NewLine -> 72; else -> local.mine.row + 2 } }.dp
        }
    }
    return list + 82.dp + (if (sync.needsLogin) 40.dp else 0.dp) + (if (sound != null && sound != now) 58.dp else 0.dp)
}

@Composable
private fun Essentials(all: List<Rec>, here: Boolean, drag: Drag, start: (String) -> Unit, move: () -> Unit, drop: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val now = currentId()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 4.dp).onGloballyPositioned { if (here) drag.essentials = it.boundsInRoot() }) {
        val per = perRow(all.size, maxWidth, LocalMine.current.perRow)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            all.chunked(per).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { rec ->
                        val on = rec.id == now; val live = watch(rec.id) { it.tab(rec.id) != null }
                        Box(Modifier.weight(1f).height(48.dp).then(if (on) Modifier.lift(rounded(13)) else Modifier).clip(round(13)).background(if (on) ink.lifted else ink.soft)
                            .hold(rec.id, ui.browser.title(rec), ink.text, { ui.browser.select(rec.id); ui.picked() }, { ui.sheet = Sheet.TabMenu(rec.id) }, drag, { start(rec.id) }, move, drop).alpha(if (drag.id == rec.id) .3f else if (live) 1f else .72f), Alignment.Center) { RecIcon(rec, 21.dp) }
                    }
                    repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun SpaceHead(space: Rec) {
    val ui = LocalUi.current; val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().height(44.dp).clip(round(10)).hold(space.id, L("스페이스 메뉴"), ink.text, { ui.sheet = Sheet.SpaceMenu(space.id) }, { ui.sheet = Sheet.SpaceMenu(space.id) }).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        SpaceIcon(space.str("icon"), ink.text, 18.dp); Spacer(Modifier.width(11.dp))
        Label(space.str("name").orEmpty(), ink.text, Modifier.weight(1f), size = 14.sp, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun NewRow(line: NewLine, space: String) {
    val ui = LocalUi.current; val ink = LocalInk.current
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(ink.line))
            if (line.count >= 4) Label(L("탭 정리"), ink.faint, Modifier.clip(CircleShape).clickable { ui.browser.clearOpen(space) }.padding(horizontal = 8.dp, vertical = 2.dp), size = 12.sp)
        }
        Row(Modifier.fillMaxWidth().height(42.dp).tap(ink.text, label = L("새 탭")) { ui.newTab() }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.plus, ink.faint, 18.dp); Spacer(Modifier.width(11.dp)); Label(L("새 탭"), ink.faint, size = 14.sp)
        }
    }
}

@Composable
private fun RowBox(id: String, label: String, depth: Int, on: Boolean, into: Boolean, drag: Drag, tap: () -> Unit, menu: () -> Unit, start: () -> Unit, move: () -> Unit, drop: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val ink = LocalInk.current; val shape = round(11)
    Row(
        Modifier.fillMaxWidth().padding(start = (depth * 14).dp, top = 1.dp, bottom = 1.dp).then(if (on) Modifier.lift(rounded(11)) else Modifier).clip(shape)
            .background(if (on) ink.lifted else Color.Transparent).then(if (into) Modifier.border(1.5.dp, ink.accent, shape) else Modifier)
            .hold(id, label, ink.text, tap, menu, drag, start, move, drop).alpha(if (drag.id == id) .3f else 1f).height(LocalMine.current.row.dp).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

@Composable
private fun TabRow(rec: Rec, depth: Int, drag: Drag, start: () -> Unit, move: () -> Unit, drop: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser; val on = currentId() == rec.id
    val live = watch(rec.id) { it.tab(rec.id)?.let { t -> t.content.title to (t.mediaSessionState?.playbackState == MediaSession.PlaybackState.PLAYING) } }
    val title = remember(rec, live) { b.title(rec) }
    RowBox(rec.id, title, depth, on, false, drag, { b.select(rec.id); ui.picked() }, { ui.sheet = Sheet.TabMenu(rec.id) }, start, move, drop) {
        RecIcon(rec); Spacer(Modifier.width(11.dp))
        Label(title, ink.text.copy(alpha = ink.text.alpha * if (rec.normal || live != null) 1f else .74f), Modifier.weight(1f), size = 14.sp)
        if (live?.second == true) Icon(Ic.sound, ink.faint, 17.dp)
        if (on) IconButton(if (rec.normal) Ic.close else Ic.minus, L("탭 닫기"), ink.faint, box = 40.dp, size = 16.dp) { b.close(rec.id) } else Spacer(Modifier.width(12.dp))
    }
}

@Composable
private fun SplitRow(n: Node.Split, line: NodeLine, drag: Drag, start: () -> Unit, move: () -> Unit, drop: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val now = currentId(); val on = n.tabs.any { it.id == now }
    Row(Modifier.fillMaxWidth().padding(start = (line.depth * 14).dp, top = 1.dp, bottom = 1.dp).clip(round(11)).background(if (on) ink.soft else Color.Transparent).border(1.dp, ink.line, round(11)).alpha(if (drag.id == n.id) .3f else 1f).padding(2.dp)) {
        n.tabs.forEach { t ->
            val sel = t.id == now
            Row(Modifier.weight(1f).height(37.dp).clip(round(9)).background(if (sel) ink.lifted else Color.Transparent)
                .hold(t.id, ui.browser.title(t), ink.text, { ui.browser.select(t.id); ui.picked() }, { ui.sheet = Sheet.TabMenu(t.id) }, drag, start, move, drop).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                RecIcon(t, 17.dp); if (n.tabs.size <= 3) { Spacer(Modifier.width(8.dp)); Label(ui.browser.title(t), ink.text, size = 13.sp) }
            }
        }
    }
}

@Composable
private fun FolderRow(n: Node.Folder, line: NodeLine, drag: Drag, start: () -> Unit, move: () -> Unit, drop: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser
    val toggle = { b.set { it.copy(collapsed = if (n.id in it.collapsed) it.collapsed - n.id else it.collapsed + n.id) } }
    RowBox(n.id, n.rec.str("name").orEmpty(), line.depth, false, (drag.target as? Target.Into)?.folder == n.id, drag, toggle, { ui.sheet = Sheet.FolderMenu(n.id) }, start, move, drop) {
        val turn by animateFloatAsState(if (line.open) 0f else -90f, label = "turn")
        SpaceIcon(n.rec.str("icon"), ink.text, 18.dp, if (ui.core.feeds.isLive(n.rec)) Ic.rss else Ic.folder); Spacer(Modifier.width(11.dp))
        Label(n.rec.str("name").orEmpty(), ink.text, Modifier.weight(1f), size = 14.sp, weight = FontWeight.Medium)
        Icon(Ic.down, ink.faint, 16.dp, modifier = Modifier.rotate(turn)); Spacer(Modifier.width(13.dp))
    }
}

@Composable
private fun FeedRow(line: FeedLine) {
    val ui = LocalUi.current; val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(start = (line.depth * 14).dp).height(LocalMine.current.row.dp).tap(ink.text) { ui.browser.open(line.item.url); ui.picked() }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Favicon(line.item.url, null, null); Spacer(Modifier.width(11.dp)); Label(line.item.title, ink.text.copy(alpha = .8f), size = 14.sp)
    }
}

@Composable
private fun LockedPage(space: Rec) {
    val ui = LocalUi.current; val ink = LocalInk.current; val activity = LocalActivity.current
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Ic.lock, ink.faint, 34.dp); Spacer(Modifier.height(14.dp)); Label(space.str("name").orEmpty(), ink.text, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(16.dp))
        Box(Modifier.clip(CircleShape).background(ink.lifted).tap(ink.text, CircleShape) { activity.unlock { ui.browser.unlocked.value += space.id } }.padding(horizontal = 20.dp, vertical = 11.dp)) { Label(L("잠금 해제"), ink.text, size = 14.sp, weight = FontWeight.Medium) }
    }
}

@Composable
private fun SecretPage(docked: Boolean) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser; val now = currentId()
    // 넓은 화면에서는 페이지 자리에 같은 안내가 나와요.
    if (veiled()) { if (!docked) Veiled(); return }
    val tabs = watch { s -> s.tabs.filter { it.content.private && !it.id.startsWith(com.timmnery.enso.Browser.GLANCE) }.map { Triple(it.id, it.content.title.ifBlank { it.content.url }, it.content.icon) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        item { Row(Modifier.height(44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.mask, ink.text, 19.dp); Spacer(Modifier.width(10.dp)); Label(L("비밀 탭"), ink.text, size = 14.sp, weight = FontWeight.SemiBold) } }
        item { Row(Modifier.fillMaxWidth().height(42.dp).tap(ink.text) { ui.newTab() }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.plus, ink.faint, 18.dp); Spacer(Modifier.width(11.dp)); Label(L("새 비밀 탭"), ink.faint, size = 14.sp) } }
        items(tabs, key = { it.first }) { (id, title, icon) ->
            val on = id == now
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(round(11)).background(if (on) ink.lifted else Color.Transparent).tap(ink.text) { b.select(id); ui.picked() }.height(LocalMine.current.row.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(18.dp)) else Icon(Ic.globe, ink.faint, 18.dp)
                Spacer(Modifier.width(11.dp)); Label(title, ink.text, Modifier.weight(1f), size = 14.sp)
                IconButton(Ic.close, L("탭 닫기"), ink.faint, box = 40.dp, size = 16.dp) { b.close(id) }
            }
        }
        if (tabs.isNotEmpty()) item { Row(Modifier.fillMaxWidth().height(42.dp).tap(ink.text) { b.hushed() }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Label(L("비밀 탭 모두 닫기"), ink.faint, size = 13.sp) } }
    }
}

@Composable
private fun BottomRow(spaces: List<Rec>, now: Int, drag: Drag, docked: Boolean) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser
    val sync by ui.core.account.view.collectAsState()
    Column {
        if (sync.needsLogin) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(40.dp).tap(ink.text) { ui.show(Screen.Connect) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.sync, ink.danger, 17.dp); Spacer(Modifier.width(10.dp)); Label(L("다시 연결해 주세요"), ink.text, size = 13.sp) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.clock, L("라이브러리"), ink.text, size = 21.dp) { ui.show(Screen.Library()) }
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                items(spaces, key = { it.id }) { s ->
                    val on = spaces.getOrNull(now)?.id == s.id; val hit = (drag.target as? Target.Space)?.id == s.id
                    Box(Modifier.size(36.dp, 44.dp).onGloballyPositioned { drag.spaces[s.id] = it.boundsInRoot() }.clip(CircleShape).background(if (hit) ink.lifted else Color.Transparent)
                        .hold(s.id, s.str("name").orEmpty(), ink.text, { if (!docked) ui.drawer = true; b.goSpace(s.id) }, { ui.sheet = Sheet.SpaceMenu(s.id) }).alpha(if (on) 1f else .42f), Alignment.Center) { SpaceIcon(s.str("icon"), ink.text, 18.dp, name = s.str("name").orEmpty()) }
                }
                item("secret") { Box(Modifier.size(36.dp, 44.dp).tap(ink.text, CircleShape, label = L("비밀 탭")) { if (!docked) ui.drawer = true; b.hide() }.alpha(if (now == spaces.size) 1f else .42f), Alignment.Center) { Icon(Ic.mask, ink.text, 18.dp) } }
            }
            IconButton(Ic.plus, L("새로 만들기"), ink.text, size = 21.dp) { ui.sheet = Sheet.New }
        }
    }
}

/** 가장 최근에 소리를 낸 탭. */
@Composable
private fun playing(): String? { val veil = veiled(); return watch(veil) { s -> s.tabs.filter { !(veil && it.content.private) && it.mediaSessionState != null && it.mediaSessionState?.playbackState != MediaSession.PlaybackState.STOPPED && it.mediaSessionState?.playbackState != MediaSession.PlaybackState.UNKNOWN }.maxByOrNull { it.lastMediaAccessState.lastMediaAccess }?.id } }

/** 다른 탭에서 소리가 나면 여기서 멈추고 넘겨요. */
@Composable
private fun MediaBar(docked: Boolean) {
    val ui = LocalUi.current; val ink = LocalInk.current; val now = currentId()
    val id = playing() ?: return
    if (id == now || docked && id == ui.mini?.tab) return
    val media = watch(id) { it.tab(id)?.mediaSessionState } ?: return
    val title = watch(id) { it.tab(id)?.content?.title }.orEmpty()
    val playing = media.playbackState == MediaSession.PlaybackState.PLAYING
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clip(round(13)).background(ink.soft).tap(ink.text, round(13)) { ui.browser.select(id); ui.picked() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(media.metadata?.title?.ifBlank { null } ?: title, ink.text, size = 13.sp, weight = FontWeight.Medium)
            media.metadata?.artist?.ifBlank { null }?.let { Label(it, ink.faint, size = 12.sp) }
        }
        IconButton(if (playing) Ic.pause else Ic.play, if (playing) L("멈추기") else L("재생"), ink.text, box = 38.dp, size = 19.dp) { if (playing) media.controller.pause() else media.controller.play() }
        if (media.features.contains(MediaSession.Feature.NEXT_TRACK)) IconButton(Ic.next, L("다음 곡"), ink.text, box = 38.dp, size = 19.dp) { media.controller.nextTrack() }
        IconButton(if (media.muted) Ic.mute else Ic.sound, if (media.muted) L("소리 켜기") else L("소리 끄기"), ink.text, box = 38.dp, size = 19.dp) { media.controller.muteAudio(!media.muted) }
    }
}

@Composable
private fun DragGhost(lib: Library, drag: Drag) {
    val ui = LocalUi.current; val ink = LocalInk.current; val rec = lib[drag.id] ?: return; val px = LocalDensity.current
    (drag.target as? Target.At)?.let { t ->
        val r = drag.rows[t.line] ?: return@let
        val y = (if (t.below) r.bottom else r.top) - drag.origin.y
        Box(Modifier.offset { IntOffset((r.left - drag.origin.x + with(px) { (8 + t.depth * 14).dp.toPx() }).roundToInt(), y.roundToInt() - 2) }.width(with(px) { r.width.toDp() } - (16 + t.depth * 14).dp).height(3.dp).background(ink.accent, CircleShape))
    }
    val p = drag.at - drag.origin
    Row(Modifier.offset { IntOffset(p.x.roundToInt() - 40, p.y.roundToInt() - 60) }.shadow(10.dp, RoundedCornerShape(12.dp)).background(ink.card, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 11.dp).widthIn(max = 200.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rec.isTab) { RecIcon(rec); Spacer(Modifier.width(9.dp)) }
        Label(if (rec.isTab) ui.browser.title(rec) else rec.str("name") ?: L("나눠 보기"), ink.cardText, size = 14.sp)
    }
}
