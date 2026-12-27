package com.timmnery.enso.ui

import androidx.compose.foundation.lazy.itemsIndexed
import com.timmnery.enso.L
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.FeedItem
import com.timmnery.enso.Zen
import com.timmnery.enso.get
import kotlinx.serialization.json.JsonPrimitive
import androidx.compose.ui.draw.drawBehind
import com.timmnery.enso.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.concept.engine.mediasession.MediaSession

// ---- 목록 한 줄 ----

sealed interface Line { val key: String }
class NodeLine(val node: Node, val depth: Int, val folder: String?, val pinned: Boolean, val next: String?, val open: Boolean = false) : Line { override val key get() = node.id }
class FeedLine(val folder: String, val item: FeedItem, val depth: Int) : Line { override val key get() = "$folder|${item.url}" }
/** 고정한 탭과 열린 탭 사이. [plus]면 새 탭 버튼도 함께 보여요. */
class NewLine(val count: Int, val plus: Boolean) : Line { override val key get() = "new" }
/** 새 탭 버튼을 아래에 두기로 했을 때, 열린 탭 다음에 오는 버튼. */
data object PlusLine : Line { override val key get() = "plus" }
data object HeadLine : Line { override val key get() = "head" }
/** 끌고 있는 것을 놓을 빈자리. 다른 줄이 비켜서 만들어요. */
class GapLine(val depth: Int) : Line { override val key get() = "gap" }
/** 모바일 스페이스에 고정한 것. 폰의 홈 화면처럼 아이콘으로 모아 보여줘요. */
class TileLine(val nodes: List<Node>) : Line { override val key get() = "tiles" }

fun lines(lib: Library, space: String, collapsed: Set<String>, feeds: Map<String, com.timmnery.enso.Feed>, now: String?, zen: Map<String, JsonPrimitive> = emptyMap()): List<Line> = buildList {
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
    if (Library.isMobile(space)) lib.pinned(space).let { if (it.isNotEmpty()) add(TileLine(it)) } else add(lib.pinned(space), 0, null, true)
    val open = lib.open(space)
    val plus = Zen.plus.of(zen); val top = Zen.plusTop.of(zen)
    add(NewLine(open.size, plus && top))
    add(open, 0, null, false)
    if (plus && !top) add(PlusLine)
}

// ---- 끌어서 옮기기 ----

sealed interface Target {
    data class At(val place: Place, val pinned: Boolean, val line: String, val below: Boolean, val depth: Int) : Target
    /** 모바일 스페이스의 아이콘 사이. */
    data class Beside(val place: Place) : Target
    data class Into(val folder: String) : Target
    data class Space(val id: String) : Target
    /** 에센셜의 [before] 앞. null이면 맨 뒤예요. */
    data class Essential(val before: String?) : Target
}

/** 화면에 늘어놓은 아이콘 칸. 지금 보이는 순서대로예요. */
class Cells(val at: Offset, val size: IntSize, val per: Int, val ids: List<String>) {
    private val rows = (ids.size + per - 1) / per
    fun has(p: Offset) = p.x >= at.x && p.x < at.x + size.width && p.y >= at.y && p.y < at.y + size.height
    /** 손가락이 가리키는 칸의 번호와, 그 칸의 왼쪽 끝에서 얼마나 갔는지(0~1). */
    fun spot(p: Offset): Pair<Int, Float> {
        val x = (p.x - at.x) / size.width * per; val col = x.toInt().coerceIn(0, per - 1)
        return ((p.y - at.y) / size.height * rows).toInt().coerceIn(0, rows - 1) * per + col to (x - col).coerceIn(0f, 1f)
    }
    /** [id]를 놓으면 어느 것 앞에 오는지. 지금 자리보다 뒤쪽 칸에 대면 그 칸의 뒤로 가요. */
    fun before(p: Offset, id: String): String? {
        val (i, f) = spot(p); val n = ids.getOrNull(i) ?: return null; val me = ids.indexOf(id)
        val after = n == id || if (me < 0) f >= .5f else if (me < i) f > .35f else f > .65f
        return if (after) ids.drop(i + 1).firstOrNull { it != id } else n
    }
}
/** 끌고 있는 것을 [before] 앞으로 옮긴 순서. */
private fun List<String>.with(id: String, before: String?): List<String> { val rest = this - id; val i = if (before == null) rest.size else rest.indexOf(before).takeIf { it >= 0 } ?: rest.size; return rest.take(i) + id + rest.drop(i) }

/** [scope]은 사이드바 것이에요. 끌다가 스페이스가 바뀌면 처음 집은 화면은 사라지니까, 놓은 뒤의 일은 여기서 해요. */
@Stable
class Drag(val scope: kotlinx.coroutines.CoroutineScope) {
    var id by mutableStateOf<String?>(null)
    var at by mutableStateOf(Offset.Zero)
    var target by mutableStateOf<Target?>(null)
    /** 비켜 둔 자리. 폴더나 스페이스 위에 있는 동안에도 자리가 닫히지 않아서 목록이 흔들리지 않아요. */
    var gap by mutableStateOf<Target?>(null)
    var origin by mutableStateOf(Offset.Zero)
    /** 집었을 때 그 줄의 자리와, 손가락이 그 줄의 어디를 집었는지. */
    var from by mutableStateOf(Rect.Zero)
    var grab = Offset.Zero
    val spaces = mutableMapOf<String, Rect>()
    var essentials: Cells? = null
    var tiles: Cells? = null
    var list: Rect? = null
    /** 지금 보이는 줄들의 자리. 움직이는 중간값이 아니라 멈출 자리로 재요. */
    var measure: () -> Map<String, Rect> = { emptyMap() }

    fun aim(space: String, all: List<Line>, lib: Library) { look(space, all, lib); target.let { if (it is Target.At || it is Target.Beside || it is Target.Essential) gap = it } }
    fun end() { id = null; target = null; gap = null }

    private fun look(space: String, all: List<Line>, lib: Library) {
        val p = at; val rec = lib[id] ?: return
        spaces.entries.firstOrNull { it.value.inflate(6f).contains(p) }?.let { target = Target.Space(it.key); return }
        essentials?.takeIf { rec.isTab && !Library.isMobile(space) && it.has(p) }?.let { target = Target.Essential(it.before(p, rec.id)); return }
        val rows = measure()
        val line = all.firstOrNull { l -> rows[l.key]?.let { p.y >= it.top && p.y < it.bottom } == true }
        if (line is GapLine) { target = gap; return }
        val r = line?.let { rows[it.key] }
        val f = if (r == null) 1f else (p.y - r.top) / r.height
        val openFirst = all.dropWhile { it !is NewLine }.filterIsInstance<NodeLine>().firstOrNull()
        val canOpen = rec.kind != Kind.FOLDER
        target = when {
            line is TileLine -> tile(space, line.nodes, p, rec)
            line is HeadLine -> all.filterIsInstance<NodeLine>().firstOrNull { it.pinned }.let { Target.At(Place(space, before = it?.node?.id), true, "head", true, 0) }
            line is NewLine -> if (f < .5f || !canOpen) Target.At(Place(space), true, "new", false, 0) else Target.At(Place(space, before = openFirst?.node?.id), false, "new", true, 0)
            line is PlusLine -> if (canOpen) Target.At(Place(space), false, "plus", false, 0) else null
            line is FeedLine -> Target.Into(line.folder)
            line is NodeLine && !line.pinned && !canOpen -> Target.At(Place(space), true, "new", false, 0)
            line is NodeLine && line.node.id == id -> null
            line is NodeLine && line.node is Node.Folder && f > .28f && (f < .72f || line.open) -> Target.Into(line.node.id)
            line is NodeLine && f < .5f -> Target.At(Place(space, line.folder, line.node.id), line.pinned, line.key, false, line.depth)
            line is NodeLine -> Target.At(Place(space, line.folder, line.next.takeIf { it != id } ?: after(all, line)), line.pinned, line.key, true, line.depth)
            canOpen -> all.lastOrNull()?.let { Target.At(Place(space), false, it.key, it !is PlusLine, 0) }
            else -> null
        }
    }

    /** 아이콘을 비켜서 자리를 만들어요. 폴더 가운데에 대면 폴더 안으로 들어가요. */
    private fun tile(space: String, all: List<Node>, p: Offset, rec: Rec): Target? {
        val c = tiles ?: return null; val (i, f) = c.spot(p); val n = c.ids.getOrNull(i)
        if (n != null && n != id && rec.kind != Kind.FOLDER && f > .22f && f < .78f && all.any { it.id == n && it is Node.Folder }) return Target.Into(n)
        return Target.Beside(Place(space, before = c.before(p, rec.id)))
    }

    /** 바로 다음이 끌고 있는 것 자신이면 그다음 것 앞에 놓아요. */
    private fun after(all: List<Line>, line: NodeLine): String? = if (line.next == null) null else all.filterIsInstance<NodeLine>().firstOrNull { it.node.id == line.next }?.next
}

/** 끌고 있는 동안 보여 줄 목록: 폴더는 접어서 들고, 놓을 자리에는 빈자리를 넣어요. 원래 자리면 그대로 둬요. */
private fun List<Line>.spread(id: String?, gap: Target?): List<Line> {
    if (id == null) return this
    val me = indexOfFirst { it.key == id }; val mine = getOrNull(me) as? NodeLine
    val rest = if (mine?.node is Node.Folder && mine.open) take(me + 1) + drop(me + 1).dropWhile { it is NodeLine && it.depth > mine.depth || it is FeedLine && it.depth > mine.depth } else this
    val t = gap as? Target.At ?: return rest
    val i = rest.indexOfFirst { it.key == t.line }.takeIf { it >= 0 } ?: return rest; val at = if (t.below) i + 1 else i
    if (mine != null && (at == me || at == me + 1) && mine.depth == t.depth) return rest
    return rest.take(at) + GapLine(t.depth) + rest.drop(at)
}

/** 누르기, 길게 누르기(메뉴), 길게 눌러 끌기를 한 번에 처리해요. */
fun Modifier.hold(key: Any?, label: String, color: Color, onTap: () -> Unit, onMenu: () -> Unit, drag: Drag? = null, onStart: () -> Unit = {}, onMove: () -> Unit = {}, onDrop: () -> Unit = {}): Modifier = composed {
    val haptic = LocalHapticFeedback.current; val buzz by rememberUpdatedState(Zen.haptic.now())
    val source = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    val tap by rememberUpdatedState(onTap); val menu by rememberUpdatedState(onMenu)
    val start by rememberUpdatedState(onStart); val move by rememberUpdatedState(onMove); val drop by rememberUpdatedState(onDrop)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { place[0] = it }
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
                var far = false; var sum = Offset.Zero; var done: Boolean? = null
                try { done = drag(down.id) { c ->
                    sum += c.position - c.previousPosition; c.consume()
                    if (drag != null) {
                        if (!far && sum.getDistance() > viewConfiguration.touchSlop) { far = true; place[0]?.let { drag.from = Rect(it.positionInRoot(), it.size.toSize()) }; drag.grab = down.position; start() }
                        // 놓을 자리가 바뀔 때마다 손끝으로 알려 줘요.
                        if (far) { val was = drag.target; place[0]?.takeIf { it.isAttached }?.let { drag.at = it.localToRoot(c.position) }; move(); if (buzz && drag.target != null && drag.target != was) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    }
                } } finally { if (far && done != true) drag?.end() }
                if (far) { if (done == true) drop() } else if (done == true || drag == null) menu()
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
    val scope = rememberCoroutineScope(); val drag = remember { Drag(scope) }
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
    Column(Modifier.padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.sidebar, L("사이드바 숨기기"), ink.text, box = 40.dp, size = 20.dp) { ui.side() }
            Spacer(Modifier.weight(1f))
            LocalMine.current.top.forEach { ToolButton(it, id, 40.dp, 20.dp) }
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
    val risky = watch(id) { it.tab(id)?.content?.let { c -> !c.securityInfo.isSecure && (c.url.startsWith("http://") || c.securityInfo is mozilla.components.browser.state.state.SecurityInfo.Insecure) } == true && !ui.browser.cut(id) }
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
    val now = currentId(); val all = remember(lib, space.id, local.collapsed, local.feeds, now, local.zen) { lines(lib, space.id, local.collapsed, local.feeds, now, local.zen) }
    val essentials = remember(lib, space.id, local.zen) { lib.essentials(space.id, local[Zen.apart]) }
    val list = rememberLazyListState()
    val here = space.id == b.space
    val lines = if (here) all.spread(drag.id, drag.gap) else all
    val moves by rememberUpdatedState(lines)
    // 위나 아래 끝에서 끌고 있으면 목록을 움직여요.
    LaunchedEffect(drag.id != null, here) {
        while (drag.id != null && here) {
            val r = drag.list; if (r != null) { val y = drag.at.y; val step = when { y < r.top + 70 -> -14f; y > r.bottom - 70 -> 14f; else -> 0f }; if (step != 0f) { list.dispatchRawDelta(step); drag.aim(b.space, moves, b.lib) } }
            delay(16)
        }
    }
    // 스페이스 단추 위에 잠깐 머물면 그 스페이스로 넘어가요.
    LaunchedEffect(drag.target) { (drag.target as? Target.Space)?.let { if (it.id != b.space) { delay(650); b.goSpace(it.id) } } }
    val low = LocalDensity.current
    val start = { id: String -> drag.gap = null; drag.id = id }
    val move = { drag.aim(b.space, moves, b.lib) }
    val drop: () -> Unit = { drag.scope.launch { with(low) { drag.land(14.dp.toPx(), 1.dp.toPx()) }; drop(ui, drag) } }
    // 놓을 자리가 다른 곳에 생기면, 원래 줄은 자리를 내주고 접혀요.
    val away = here && drag.id != null && (lines.any { it is GapLine } || drag.gap is Target.Beside || drag.gap is Target.Essential)
    if (here) SideEffect {
        drag.measure = { val r = drag.list; val i = list.layoutInfo; if (r == null) emptyMap() else i.visibleItemsInfo.associate { val y = r.top + it.offset - i.viewportStartOffset; it.key.toString() to Rect(r.left, y, r.right, y + it.size) } }
    }
    LazyColumn(Modifier.fillMaxSize().onGloballyPositioned { if (here) drag.list = it.boundsInRoot() }, list, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp)) {
        if (essentials.isNotEmpty()) item("essentials") { Held(essentials.any { it.id == drag.id }); Essentials(essentials, here, drag, start, move, drop) }
        items(lines, key = { it.key }) { line ->
            val mine = drag.id == line.key; Held(mine || line is TileLine && line.nodes.any { it.id == drag.id })
            Box(Modifier.animateItem(fadeInSpec = null, placementSpec = if (mine) null else spring(stiffness = 520f, visibilityThreshold = IntOffset.VisibilityThreshold), fadeOutSpec = null).fillMaxWidth().then(if (mine && away) Modifier.height(0.dp).alpha(0f) else Modifier)) {
                when (line) {
                    HeadLine -> SpaceHead(space)
                    is GapLine -> Box(Modifier.fillMaxWidth().padding(start = (line.depth * 14).dp, top = 1.dp, bottom = 1.dp).height(LocalMine.current.row.dp).background(if (drag.target is Target.At) ink.soft else Color.Transparent, round(11)))
                    is TileLine -> Tiles(line.nodes, here, drag, start, move, drop)
                    is NewLine -> NewRow(line, space.id)
                    PlusLine -> PlusRow()
                    is FeedLine -> FeedRow(line)
                    is NodeLine -> when (val n = line.node) {
                        is Node.Folder -> FolderRow(n, line, drag, { start(n.id) }, move, drop)
                        is Node.Split -> SplitRow(n, line, drag, { start(n.id) }, move, drop)
                        is Node.Tab -> TabRow(n.rec, line.depth, drag, { start(n.id) }, move, drop, x = space.mobile)
                    }
                }
            }
        }
    }
}

/** 끌고 있는 줄은 목록이 움직여 화면 밖으로 나가도 손에서 놓치지 않게 붙잡아 둬요. */
@Composable
private fun Held(on: Boolean) { val pin = LocalPinnableContainer.current; DisposableEffect(on, pin) { val h = if (on) pin?.pin() else null; onDispose { h?.release() } } }

/** 놓으면 빈자리로 미끄러져 들어가요. */
private suspend fun Drag.land(step: Float, edge: Float) {
    val t = target as? Target.At ?: return; val to = measure()["gap"] ?: return; val a = at; val b = Offset(to.left + t.depth * step, to.top + edge) + grab
    animate(0f, 1f, animationSpec = tween(130)) { v, _ -> at = a + (b - a) * v }
}

private suspend fun drop(ui: Ui, drag: Drag) {
    val id = drag.id; val target = drag.target; val b = ui.browser; val rec = b.lib[id]
    if (id != null && rec != null) when (target) {
        is Target.At -> { if (rec.normal && target.pinned) b.pin(id); b.edit { it.move(id, target.place, target.pinned) } }
        is Target.Beside -> { if (rec.normal) b.pin(id); b.edit { it.move(id, target.place) } }
        is Target.Into -> { if (rec.normal) b.pin(id); b.edit { it.move(id, Place(it.spaceOf(target.folder) ?: b.space, target.folder)) } }
        is Target.Space -> if (b.lib.spaceOf(id) != target.id || rec.essential) b.moveTo(id, target.id)
        is Target.Essential -> b.essential(id, target.before)
        null -> Unit
    }
    // 새 순서가 그려진 다음에 손을 떼야, 줄이 되돌아갔다 오지 않아요.
    withFrameNanos { }; withFrameNanos { }
    if (drag.id == id) drag.end()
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
    val list = remember(lib, local.space, local.collapsed, local.feeds, local.locked, local.mine, local.zen, unlocked, secret, veil, hidden, width, now) {
        if (secret && veil) 220.dp
        else if (secret) (44 + 42 + hidden * 43 + if (hidden > 0) 42 else 0).dp
        else if (local.space in local.locked && local.space !in unlocked) 220.dp
        else {
            val space = local.space?.takeIf { lib[it] != null } ?: lib.spaces.first().id
            val ess = lib.essentials(space, local[Zen.apart]).size
            val per = perRow(ess, width - 16.dp, local.mine.perRow)
            (if (ess > 0) ((ess + per - 1) / per * 54 + 4).dp else 0.dp) + lines(lib, space, local.collapsed, local.feeds, now, local.zen).sumOf { l -> when (l) { HeadLine -> 44; is TileLine -> { val n = tilesPerRow(width - 16.dp); (l.nodes.size + n - 1) / n * TILE_ROW }; is NewLine -> if (l.plus) 72 else 30; PlusLine -> 42; else -> local.mine.row + 2 } }.dp
        }
    }
    return list + 82.dp + (if (sync.needsLogin) 40.dp else 0.dp) + (if (sound != null && sound != now) 58.dp else 0.dp)
}

/** 칸에 맞춰 늘어놓고, 순서가 바뀌면 미끄러지듯 옮겨요. */
@Composable
private fun Grid(ids: List<String>, per: Int, high: Dp, gap: Dp, set: (Cells) -> Unit, cell: @Composable (String) -> Unit) {
    val scope = rememberCoroutineScope(); val spots = remember { mutableMapOf<String, Animatable<Offset, AnimationVector2D>>() }; val at = remember { arrayOfNulls<LayoutCoordinates>(1) }; val wide = remember { intArrayOf(0) }
    fun tell() { at[0]?.takeIf { it.isAttached }?.let { set(Cells(it.positionInRoot(), it.size, per, ids)) } }
    SideEffect { tell() }
    Layout({ ids.forEach { id -> key(id) { Box(Modifier, Alignment.Center) { cell(id) } } } }, Modifier.fillMaxWidth().onGloballyPositioned { at[0] = it; tell() }) { all, c ->
        val g = gap.roundToPx(); val h = high.roundToPx(); val w = (c.maxWidth - g * (per - 1)) / per; val rows = (ids.size + per - 1) / per
        val got = all.map { it.measure(Constraints.fixed(w, h)) }
        if (wide[0] != w) { wide[0] = w; spots.clear() }
        spots.keys.retainAll(ids.toSet())
        layout(c.maxWidth, rows * h + (rows - 1).coerceAtLeast(0) * g) {
            got.forEachIndexed { i, p ->
                val to = Offset(i % per * (w + g).toFloat(), i / per * (h + g).toFloat()); val spot = spots.getOrPut(ids[i]) { Animatable(to, Offset.VectorConverter) }
                if (spot.targetValue != to) scope.launch { spot.animateTo(to, spring(stiffness = 520f)) }
                p.placeWithLayer(spot.value.round())
            }
        }
    }
}

/** 끌고 있는 것을 놓을 아이콘 자리. */
@Composable
private fun Slot(size: Dp, corner: Int) = Box(Modifier.size(size).background(LocalInk.current.soft, round(corner)))

/** 안 보는 동안 새 소식이 생긴 탭의 점. */
@Composable
private fun Dot(modifier: Modifier = Modifier) = Box(modifier.size(7.dp).background(LocalInk.current.accent, CircleShape).semantics { contentDescription = L("새 소식") })

@Composable
private fun Essentials(all: List<Rec>, here: Boolean, drag: Drag, start: (String) -> Unit, move: () -> Unit, drop: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val now = currentId(); val news by ui.browser.news.collectAsState()
    val held = drag.id; val gap = drag.gap as? Target.Essential; val ids = all.map { it.id }.let { if (here && held != null && gap != null) it.with(held, gap.before) else it }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Grid(ids, perRow(ids.size, maxWidth, LocalMine.current.perRow), 48.dp, 6.dp, { if (here) drag.essentials = it }) { id ->
            val rec = all.firstOrNull { it.id == id }
            if (rec == null) { Box(Modifier.fillMaxSize().background(ink.soft, round(13))); return@Grid }
            val on = id == now; val live = watch(id) { it.tab(id) != null }; val mark = shade(rec)
            Box(Modifier.fillMaxSize().then(if (on) Modifier.lift(rounded(13)) else Modifier).clip(round(13)).background(if (on) ink.lifted else ink.soft)
                .hold(id, ui.browser.title(rec), ink.text, { ui.browser.select(id); ui.picked() }, { ui.sheet = Sheet.TabMenu(id) }, drag, { start(id) }, move, drop).alpha(if (held == id) .25f else if (live) 1f else .72f), Alignment.Center) {
                RecIcon(rec, 21.dp)
                if (mark != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(16.dp, 3.dp).background(mark, CircleShape))
                if (id in news && !on) Dot(Modifier.align(Alignment.TopEnd).padding(7.dp))
            }
        }
    }
}

/** 아이콘 한 줄의 높이와, 한 줄에 놓을 개수. */
private const val TILE_ROW = 88
private fun tilesPerRow(width: Dp) = (width / 74.dp).toInt().coerceIn(3, 8)

@Composable
private fun Tiles(all: List<Node>, here: Boolean, drag: Drag, start: (String) -> Unit, move: () -> Unit, drop: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val now = currentId(); val news by ui.browser.news.collectAsState()
    val held = drag.id; val gap = drag.gap as? Target.Beside; val ids = all.map { it.id }.let { if (here && held != null && gap != null) it.with(held, gap.place.before) else it }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Grid(ids, tilesPerRow(maxWidth), TILE_ROW.dp, 0.dp, { if (here) drag.tiles = it }) { id ->
            val n = all.firstOrNull { it.id == id }
            if (n == null) { Slot(50.dp, 15); return@Grid }
            val on = when (n) { is Node.Tab -> id == now; is Node.Split -> n.tabs.any { it.id == now }; is Node.Folder -> (drag.target as? Target.Into)?.folder == id }
            Box(Modifier.alpha(if (held == id) .25f else 1f)) {
                Pinned(n, 50.dp, if (on) ink.lifted else ink.soft, on, drag, { start(id) }, move, drop)
                if (id in news && !on) Dot(Modifier.align(Alignment.TopCenter).offset(x = 25.dp, y = 3.dp))
            }
        }
    }
}

@Composable
private fun SpaceHead(space: Rec) {
    val ui = LocalUi.current; val ink = LocalInk.current; val lib = library(); val linked = ui.core.account.view.collectAsState().value.signedIn
    Row(Modifier.fillMaxWidth().height(44.dp).clip(round(10)).hold(space.id, L("스페이스 메뉴"), ink.text, { ui.sheet = Sheet.SpaceMenu(space.id) }, { ui.sheet = Sheet.SpaceMenu(space.id) }).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        SpaceIcon(space.str("icon"), ink.text, 18.dp); Spacer(Modifier.width(11.dp))
        Label(space.str("name").orEmpty(), ink.text, Modifier.weight(1f), size = 14.sp, weight = FontWeight.SemiBold)
        // 어느 쪽 스페이스인지 이름만으로 알기 어려울 때만 적어 줘요.
        val side = if (!space.mobile) L("PC 젠").takeIf { linked && lib.spaces.any { it.mobile } } else L("모바일").takeIf { it != space.str("name") }
        if (side != null) Label(side, ink.faint, Modifier.padding(start = 8.dp), size = 12.sp)
    }
}

@Composable
private fun NewRow(line: NewLine, space: String) {
    val ui = LocalUi.current; val ink = LocalInk.current
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(ink.line))
            if (line.count >= 4) Label(L("탭 정리"), ink.faint, Modifier.clip(CircleShape).clickable { ui.clear(space) }.padding(horizontal = 8.dp, vertical = 2.dp), size = 12.sp)
        }
        if (line.plus) PlusRow()
    }
}

@Composable
private fun PlusRow() {
    val ui = LocalUi.current; val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().height(42.dp).tap(ink.text, label = L("새 탭")) { ui.newTab() }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.plus, ink.faint, 18.dp); Spacer(Modifier.width(11.dp)); Label(L("새 탭"), ink.faint, size = 14.sp)
    }
}

/** 고정하지 않은 탭을 모두 닫아요. 여러 개를 닫기 전에 물어보기로 했으면 먼저 물어봐요. */
fun Ui.clear(space: String) = many(browser.loose(space).size) { browser.clearOpen(space) }
fun Ui.many(n: Int, close: () -> Unit) { if (n < 2 || !browser.local.value[Zen.warn]) close() else sheet = Sheet.Confirm(L("탭 {0}개를 닫을까요?", n), L("닫은 탭은 라이브러리의 ‘닫힌 탭’에서 다시 열 수 있어요."), L("닫기"), done = close) }

/** 이 탭이 어느 컨테이너의 것인지 알려 주는 색. 스페이스에 정해 둔 컨테이너와 같으면 젠처럼 보여 주지 않아요. */
@Composable
private fun shade(rec: Rec): Color? {
    val ui = LocalUi.current; val id = rec.str("containerGuid") ?: return null; val lib = ui.browser.lib
    if (Zen.plain.now() && lib[lib.spaceOf(rec.id) ?: ui.browser.space]?.str("containerGuid") == id) return null
    return lib[id]?.let(::tint)
}

@Composable
private fun RowBox(id: String, label: String, depth: Int, on: Boolean, into: Boolean, drag: Drag, tap: () -> Unit, menu: () -> Unit, start: () -> Unit, move: () -> Unit, drop: () -> Unit, mark: Color? = null, content: @Composable RowScope.() -> Unit) {
    val ink = LocalInk.current; val shape = round(11)
    Row(
        Modifier.fillMaxWidth().padding(start = (depth * 14).dp, top = 1.dp, bottom = 1.dp).then(if (on) Modifier.lift(rounded(11)) else Modifier).clip(shape)
            .background(if (on) ink.lifted else Color.Transparent).then(if (into) Modifier.border(1.5.dp, ink.accent, shape) else Modifier)
            .hold(id, label, ink.text, tap, menu, drag, start, move, drop).alpha(if (drag.id == id) .3f else 1f).height(LocalMine.current.row.dp).then(if (mark != null) Modifier.drawBehind { val w = 3.dp.toPx(); val h = size.height * .44f; drawRoundRect(mark, Offset(2.dp.toPx(), (size.height - h) / 2), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w)) } else Modifier).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

@Composable
private fun TabRow(rec: Rec, depth: Int, drag: Drag, start: () -> Unit, move: () -> Unit, drop: () -> Unit, x: Boolean = false) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser; val on = currentId() == rec.id
    val live = watch(rec.id) { it.tab(rec.id)?.let { t -> t.content.title to (t.mediaSessionState?.playbackState == MediaSession.PlaybackState.PLAYING) } }
    val title = remember(rec, live) { b.title(rec) }; val news by b.news.collectAsState()
    RowBox(rec.id, title, depth, on, false, drag, { b.select(rec.id); ui.picked() }, { ui.sheet = Sheet.TabMenu(rec.id) }, start, move, drop, shade(rec)) {
        RecIcon(rec); Spacer(Modifier.width(11.dp))
        Label(title, ink.text.copy(alpha = ink.text.alpha * if (rec.normal || live != null) 1f else .74f), Modifier.weight(1f), size = 14.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
        if (rec.id in news && !on) Dot(Modifier.padding(start = 8.dp))
        if (live?.second == true) Icon(Ic.sound, ink.faint, 17.dp)
        if (on || x) IconButton(if (rec.normal) Ic.close else Ic.minus, L("탭 닫기"), ink.faint, box = 40.dp, size = 16.dp) { b.close(rec.id) } else Spacer(Modifier.width(12.dp))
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
        if (tabs.isNotEmpty()) item { Row(Modifier.fillMaxWidth().height(42.dp).tap(ink.text) { ui.many(tabs.size) { b.hushed() } }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Label(L("비밀 탭 모두 닫기"), ink.faint, size = 13.sp) } }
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
                itemsIndexed(spaces, key = { _, s -> s.id }) { i, s ->
                    // PC 젠의 스페이스와 모바일 스페이스 사이를 나눠요.
                    if (s.mobile && i > 0 && !spaces[i - 1].mobile) Box(Modifier.padding(horizontal = 7.dp).size(1.dp, 18.dp).background(ink.line))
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

/** 손에 든 탭. 목록에 있던 모습 그대로 살짝 떠서 따라와요. */
@Composable
private fun DragGhost(lib: Library, drag: Drag) {
    val ui = LocalUi.current; val ink = LocalInk.current; val rec = lib[drag.id] ?: return; val px = LocalDensity.current; val b = ui.browser
    val up = remember(rec.id) { Animatable(0f) }; LaunchedEffect(rec.id) { up.animateTo(1f, tween(140)) }
    // 아이콘 칸이나 스페이스 위에서는 줄도 아이콘만 하게 작아져서, 놓을 자리를 가리지 않아요.
    val was = remember(rec.id) { booleanArrayOf(false) }
    was[0] = when (drag.target) { is Target.Beside, is Target.Essential, is Target.Space -> true; is Target.At -> false; else -> was[0] }
    val small = was[0] && drag.from.width > with(px) { 120.dp.toPx() }
    val size = if (small) DpSize(50.dp, 50.dp) else with(px) { drag.from.size.toDpSize() }; val tile = size.width < 120.dp; val inbox = drag.target is Target.Into || drag.target is Target.Space
    val place = Modifier.offset { (drag.at - (if (small) Offset(25.dp.toPx(), 34.dp.toPx()) else drag.grab) - drag.origin).round() }.size(size).graphicsLayer { val s = 1f + .03f * up.value; scaleX = s; scaleY = s; alpha = if (inbox) .8f else 1f }
    if (tile) Box(place, if (size.height > 60.dp) Alignment.TopCenter else Alignment.Center) {
        val side = if (size.height > 60.dp) Modifier.padding(top = 6.dp).size(50.dp) else Modifier.fillMaxSize()
        Box(side.shadow(12.dp, round(15)).background(ink.card, round(15)), Alignment.Center) { if (rec.isTab) RecIcon(rec, 24.dp) else SpaceIcon(rec.str("icon"), ink.cardText, 24.dp, if (rec.kind == Kind.SPLIT) Ic.split else Ic.folder) }
    } else Row(place.shadow(12.dp, round(11)).background(ink.card, round(11)).padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rec.isTab) RecIcon(rec) else SpaceIcon(rec.str("icon"), ink.cardText, 18.dp, if (rec.kind == Kind.SPLIT) Ic.split else Ic.folder)
        Spacer(Modifier.width(11.dp)); Label(if (rec.isTab) b.title(rec) else rec.str("name")?.ifBlank { null } ?: L("나눠 보기"), ink.cardText, size = 14.sp)
    }
}
