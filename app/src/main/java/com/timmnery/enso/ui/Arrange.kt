package com.timmnery.enso.ui

import com.timmnery.enso.L
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.MENU
import com.timmnery.enso.Mine
import com.timmnery.enso.edit
import com.timmnery.enso.on
import kotlin.math.roundToInt

// ---- 끌어서 놓기 ----

/** 남은 도구가 모여 있는 아래쪽 칸. */
private const val OFF = "off"

/** 지금 끌고 있는 것과 칸들의 자리. */
@Stable
private class Carry {
    var id by mutableStateOf<String?>(null)
    var at by mutableStateOf(Offset.Zero)
    var origin = Offset.Zero
    val zones = mutableMapOf<String, Rect>()
    val cells = mutableMapOf<Pair<String, String>, Rect>()

    /** 손가락이 있는 구역과 그 안에서의 순서. */
    fun target(lists: Map<String, List<String>>): Pair<String, Int>? {
        val zone = zones.entries.firstOrNull { it.key != OFF && it.value.contains(at) }?.key ?: return null
        // 다른 칸 위에 있으면 그 칸 자리를 차지하고, 빈 곳이면 앞에 있는 칸을 세요.
        val over = lists[zone].orEmpty().indexOfFirst { cells[zone to it]?.contains(at) == true }; if (over >= 0) return zone to over
        val n = lists[zone].orEmpty().filter { it != id }.count { other -> cells[zone to other]?.let { r -> r.bottom < at.y || (r.top <= at.y && r.center.x < at.x) } == true }
        return zone to n
    }
}

private fun Modifier.cell(c: Carry, zone: String, id: String, label: String, tap: () -> Unit) = composed {
    DisposableEffect(zone, id) { onDispose { c.cells.remove(zone to id) } }
    onGloballyPositioned { c.cells[zone to id] = it.boundsInRoot() }.alpha(if (c.id == id) .2f else 1f).semantics { contentDescription = label; onClick { tap(); true } }
}

/**
 * 도구를 끌어서 옮기는 화면. 위쪽 구역들에 놓으면 들어가고, 밖에 놓으면 빠져요.
 *
 * @param limit 구역 전체에 둘 수 있는 개수.
 */
@Composable
private fun Arrange(lists: Map<String, List<String>>, limit: Int, change: (Map<String, List<String>>) -> Unit, tap: (String, String) -> Unit, content: @Composable ColumnScope.(Carry) -> Unit) {
    val c = remember { Carry() }; val haptic = LocalHapticFeedback.current; val ui = LocalUi.current; val ink = LocalInk.current
    val now by rememberUpdatedState(lists); val set by rememberUpdatedState(change); val touch by rememberUpdatedState(tap)
    Box(Modifier.fillMaxSize().onGloballyPositioned { c.origin = it.boundsInRoot().topLeft }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false); val from = c.origin + down.position
            val hit = c.cells.entries.firstOrNull { it.value.contains(from) }?.key ?: return@awaitEachGesture
            // 위쪽 구역은 바로 끌고, 아래쪽 목록은 쓸어 넘길 수 있게 잠깐 누르고 있어야 끌려요.
            var start: Boolean? = null
            withTimeoutOrNull(320) {
                while (start == null) {
                    val e = awaitPointerEvent(); val p = e.changes.firstOrNull { it.id == down.id }
                    if (p == null || p.isConsumed && p.pressed) { start = false; break }
                    if (!p.pressed) { p.consume(); start = false; touch(hit.first, hit.second); break }
                    if ((p.position - down.position).getDistance() > viewConfiguration.touchSlop) { start = hit.first != OFF; if (start == true) p.consume() }
                }
            }
            if (start == false) return@awaitEachGesture
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            c.at = from; c.id = hit.second
            val full = now.values.sumOf { it.size } >= limit && hit.first == OFF; var told = false
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial); val p = e.changes.firstOrNull { it.id == down.id } ?: break
                p.consume(); if (!p.pressed) break
                c.at = c.origin + p.position
                val to = c.target(now); val old = now.entries.firstOrNull { hit.second in it.value }
                if (to != null && full) { if (!told) { told = true; ui.browser.note(L("{0}개까지 둘 수 있어요. 먼저 하나를 빼 주세요", limit)) }; continue }
                if (to == null) { if (old != null && c.zones[OFF]?.contains(c.at) == true) set(now + (old.key to old.value - hit.second)); continue }
                val rest = now.mapValues { (_, v) -> v - hit.second }; val next = rest + (to.first to rest[to.first].orEmpty().toMutableList().apply { add(to.second.coerceAtMost(size), hit.second) })
                if (next != now) set(next)
            }
            c.id = null
        }
    }) {
        Column(Modifier.fillMaxSize()) { content(c) }
        c.id?.let(BY_ID::get)?.let { t ->
            Box(Modifier.offset { val p = c.at - c.origin; IntOffset((p.x - 28.dp.toPx()).roundToInt(), (p.y - 44.dp.toPx()).roundToInt()) }.size(56.dp).shadow(14.dp, RoundedCornerShape(18.dp)).background(ink.card, RoundedCornerShape(18.dp)), Alignment.Center) { Icon(t.glyph, ink.accentOnCard, 26.dp) }
        }
    }
}

/** 빼기 표시. */
@Composable
private fun Less(modifier: Modifier) = Box(modifier.size(17.dp).background(LocalInk.current.cardText.copy(alpha = .62f), CircleShape), Alignment.Center) { Icon(Ic.minus, LocalInk.current.card, 11.dp, weight = 3f) }

/** 아직 넣지 않은 도구들. */
@Composable
private fun ColumnScope.Rest(c: Carry, used: Collection<String>, title: String, tap: (String) -> Unit) {
    val ink = LocalInk.current
    Column(Modifier.weight(1f).fillMaxWidth().padding(top = 14.dp).background(ink.cardSoft, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).onGloballyPositioned { c.zones[OFF] = it.boundsInRoot() }) {
        Label(title, ink.cardFaint, Modifier.padding(start = 22.dp, top = 16.dp, bottom = 6.dp), size = 13.sp)
        LazyVerticalGrid(GridCells.Fixed(columns()), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 24.dp)) {
            items(TOOLS.filter { it.id !in used }, key = { it.id }) { t -> Tile(t.glyph, t.name, Modifier.cell(c, OFF, t.id, L("{0} 넣기", t.name)) { tap(t.id) }) }
        }
    }
}

// ---- 하단 바 ----

/** 폰 화면을 작게 그려요. */
private fun DrawScope.phone(ink: Ink, kind: String) {
    val w = size.width; val h = size.height; val r = CornerRadius(w * .09f); val line = ink.cardText.copy(alpha = .16f); val key = ink.accentOnCard; val g = w * .07f
    drawRoundRect(ink.card, cornerRadius = r); drawRoundRect(line, cornerRadius = r, style = Stroke(1.2.dp.toPx()))
    fun bar(x: Float, y: Float, ww: Float, hh: Float, c: Color) = drawRoundRect(c, Offset(x, y), Size(ww, hh), CornerRadius(hh / 2))
    val left = if (kind == "side") w * .36f else 0f
    listOf(.12f to .7f, .22f to .52f, .32f to .62f).forEach { (y, ww) -> bar(left + g, h * y, (w - left - 2 * g) * ww, h * .035f, line) }
    val dot = h * .032f
    when (kind) {
        "one" -> { val y = h * .89f; drawCircle(key, dot, Offset(g + dot, y)); bar(g + dot * 3.6f, y - dot * 1.25f, w - 2 * g - dot * 7.2f, dot * 2.5f, key.copy(alpha = .35f)); drawCircle(key, dot, Offset(w - g - dot, y)) }
        "two" -> { bar(g, h * .76f - dot * 1.25f, w - 2 * g, dot * 2.5f, key.copy(alpha = .35f)); repeat(5) { drawCircle(key, dot, Offset(g + dot + (w - 2 * g - 2 * dot) * it / 4, h * .9f)) } }
        else -> { drawLine(line, Offset(left, 0f), Offset(left, h), 1.2.dp.toPx()); bar(g, h * .1f, left - 2 * g, dot * 2.4f, key.copy(alpha = .35f)); repeat(4) { bar(g, h * (.24f + it * .1f), (left - 2 * g) * (.9f - it * .12f), h * .035f, if (it == 0) key else line) } }
    }
}

/** 화면을 나누는 모양. */
fun DrawScope.panes(ink: Ink, kind: String) {
    val g = 3.dp.toPx(); val r = CornerRadius(5.dp.toPx()); val w = size.width; val h = size.height; val x = (w - g) / 2; val y = (h - g) / 2
    val all = when (kind) { "vsep" -> listOf(Offset.Zero to Size(x, h), Offset(x + g, 0f) to Size(x, h)); "hsep" -> listOf(Offset.Zero to Size(w, y), Offset(0f, y + g) to Size(w, y)); else -> listOf(Offset.Zero to Size(x, y), Offset(x + g, 0f) to Size(x, y), Offset(0f, y + g) to Size(x, y), Offset(x + g, y + g) to Size(x, y)) }
    all.forEachIndexed { i, (o, s) -> drawRoundRect(if (i == 0) ink.accentOnCard else ink.cardText.copy(alpha = .2f), o, s, r) }
}

/** 그림을 보고 고르는 카드들. */
@Composable
fun <T> Looks(all: List<Pair<T, String>>, on: T, modifier: Modifier = Modifier, wide: Boolean = false, draw: DrawScope.(T, Ink) -> Unit, pick: (T) -> Unit) {
    val ink = LocalInk.current
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        all.forEach { (v, name) ->
            val me = v == on
            Column(Modifier.weight(1f).widthIn(max = 150.dp).tap(ink.cardText, RoundedCornerShape(18.dp), label = name) { pick(v) }.border(if (me) 2.dp else 1.dp, if (me) ink.accentOnCard else ink.cardText.copy(alpha = .1f), RoundedCornerShape(18.dp)).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(if (wide) Modifier.size(84.dp, 54.dp) else Modifier.size(58.dp, 92.dp)) { draw(v, ink) }
                Spacer(Modifier.height(10.dp)); Label(name, if (me) ink.accentOnCard else ink.cardText, size = 13.sp, weight = if (me) FontWeight.SemiBold else FontWeight.Normal, align = TextAlign.Center)
            }
        }
    }
}

/** 펼치는 폰이면 true. 그런 폰에서만 화면마다 따로 배치하는 설정이 보여요. */
@Composable
fun folds(): Boolean { val c = androidx.compose.ui.platform.LocalContext.current; return remember { c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_HINGE_ANGLE) } }
/** 지금 고치는 배치가 펼친 화면의 것이면 true. */
val Ui.broad get() = desk ?: wide

/** 화면마다 따로 배치했을 때, 어느 화면을 고칠지 고르기. */
@Composable
fun Desks(modifier: Modifier = Modifier) {
    val ui = LocalUi.current; val local by ui.browser.local.collectAsState(); if (local.mine.open == null) return
    Row(modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { Chips(listOf(false to if (folds()) L("커버 화면") else L("좁은 화면"), true to if (folds()) L("펼친 화면") else L("넓은 화면")), ui.broad) { ui.desk = it } }
}

/** 하단 바 모양 고르기. */
@Composable
fun BarLooks() {
    val ui = LocalUi.current; val b = ui.browser; val local by b.local.collectAsState(); val wide = ui.broad
    val all = listOf("one" to L("한 줄"), "two" to L("두 줄")) + if (wide) listOf("side" to L("사이드바")) else emptyList()
    Looks(all, if (wide && !local.compact) "side" else local.mine.on(wide).bar, draw = { v, ink -> phone(ink, v) }) { v -> b.set { it.copy(compact = if (wide) v != "side" else it.compact, mine = if (v == "side") it.mine else it.mine.edit(wide) { m -> m.copy(bar = v) }) } }
}

/** 하단 바에 둘 버튼. 실제 바와 똑같이 보여주고, 끌어서 넣고 빼요. 펼친 화면에서 사이드바를 쓰면 사이드바 맨 위의 버튼을 골라요. */
@Composable
fun BarScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val wide = ui.broad; val m = local.mine.on(wide)
    val kind = if (wide && !local.compact) "top" else if (m.bar == "two") "second" else "one"; val most = when (kind) { "top" -> 4; "second" -> 6; else -> 4 }
    val skin = rememberSkin(library()[b.space]?.data?.get("theme"), ink.dark, LocalMine.current.tone == "phone")
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = it.mine.edit(wide, change)) }
    fun save(z: Map<String, List<String>>) = set { when (kind) { "top" -> it.copy(top = z["top"].orEmpty()); "second" -> it.copy(second = z["second"].orEmpty()); else -> it.copy(left = z["left"].orEmpty(), right = z["right"].orEmpty()) } }
    val zones = when (kind) { "top" -> mapOf("top" to m.top); "second" -> mapOf("second" to m.second); else -> mapOf("left" to m.left, "right" to m.right) }; val used = zones.values.flatten()
    fun drop(id: String) = save(zones.mapValues { it.value - id })
    fun put(id: String) { val to = if (kind == "one") "right" else kind; if (used.size >= most) b.note(L("{0}개까지 둘 수 있어요. 먼저 하나를 빼 주세요", most)) else save(zones + (to to zones[to].orEmpty() + id)) }
    Frame(L("버튼 배치"), trailing = { IconButton(Ic.reload, L("처음대로"), ink.cardText, size = 20.dp) { val d = Mine(); set { it.copy(left = d.left, right = d.right, second = d.second, top = d.top, holds = d.holds) } } }) {
        Arrange(zones, most, ::save, tap@{ zone, id ->
            if (zone == OFF) { put(id); return@tap }
            val hold = m.holds[id]
            ui.sheet = Sheet.Pick(BY_ID[id]?.name.orEmpty(), listOf(
                Choice(L("길게 누르면: ") + (hold?.let { BY_ID[it]?.name } ?: L("없음")), hold?.let { BY_ID[it]?.glyph } ?: Ic.eye) { ui.sheet = Sheet.Tools(L("길게 누를 때"), hold, id) { t -> set { it.copy(holds = if (t == null) it.holds - id else it.holds + (id to t)) } } },
                Choice(L("바에서 빼기"), Ic.minus) { drop(id) }))
        }) { c ->
            Desks()
            BarLooks()
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp).then(if (kind == "top") Modifier.width(local.sidebarWidth.dp).align(Alignment.CenterHorizontally) else Modifier.fillMaxWidth()).clip(RoundedCornerShape(20.dp))
                .onGloballyPositioned { val r = it.boundsInRoot().let { r -> Rect(r.left, r.top - 60f, r.right, r.bottom + 60f) }; (listOf("left", "right", "second", "top") - zones.keys).forEach(c.zones::remove)
                    if (kind != "one") c.zones[kind] = r else { c.zones["left"] = Rect(r.left, r.top, r.center.x, r.bottom); c.zones["right"] = Rect(r.center.x, r.top, r.right, r.bottom) } }) {
                Box {
                    Canvas(Modifier.matchParentSize()) { paintSkin(skin) }
                    Column(Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
                        @Composable fun One(zone: String, id: String) {
                            val t = BY_ID[id] ?: return
                            Box(Modifier.size(if (kind == "top") 42.dp else 46.dp).cell(c, zone, id, t.name) { drop(id) }, Alignment.Center) {
                                if (id == "list") SpaceMark(false) else Icon(t.glyph, skin.ink.text, 22.dp)
                                if (m.holds[id] != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(4.dp).background(skin.ink.accent, CircleShape))
                            }
                        }
                        @Composable fun Address(modifier: Modifier) = Box(modifier.padding(horizontal = 4.dp).height(42.dp).clip(round(13)).background(skin.ink.soft), Alignment.CenterStart) { Label("naver.com", skin.ink.text, Modifier.padding(start = 13.dp)) }
                        if (kind == "top") Row(Modifier.fillMaxWidth().height(BAR), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(42.dp), Alignment.Center) { Icon(Ic.sidebar, skin.ink.faint, 22.dp) }; Spacer(Modifier.weight(1f)); m.top.forEach { One("top", it) } }
                        Row(Modifier.fillMaxWidth().height(BAR), verticalAlignment = Alignment.CenterVertically) {
                            if (kind == "one") m.left.forEach { One("left", it) }
                            Address(Modifier.weight(1f))
                            if (kind == "one") m.right.forEach { One("right", it) }
                        }
                        if (kind == "second") Row(Modifier.fillMaxWidth().height(BAR), Arrangement.SpaceEvenly, Alignment.CenterVertically) { m.second.forEach { One("second", it) } }
                    }
                }
            }
            Label(L("끌어서 넣고 빼요. 바의 버튼을 누르면 길게 누를 때 할 일도 정할 수 있어요"), ink.cardFaint, Modifier.padding(horizontal = 24.dp, vertical = 10.dp).fillMaxWidth(), size = 12.5.sp, lines = 2, align = TextAlign.Center)
            Rest(c, used + if (kind == "top") listOf("sidebar") else emptyList(), L("넣을 수 있는 버튼")) { put(it) }
        }
    }
}

// ---- 메뉴 ----

/** 메뉴 편집. 위는 지금 메뉴, 아래는 넣을 수 있는 것이에요. */
@Composable
fun MenuScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val wide = ui.broad; val menu = local.mine.on(wide).menu; val across = columns()
    fun save(all: List<String>) = b.set { it.copy(mine = it.mine.edit(wide) { m -> m.copy(menu = all) }) }
    Frame(L("메뉴 편집"), trailing = { IconButton(Ic.reload, L("처음대로"), ink.cardText, size = 20.dp) { save(MENU) } }) {
        Arrange(mapOf("menu" to menu), TOOLS.size, { save(it["menu"].orEmpty()) }, { zone, id -> if (zone == OFF) save(menu + id) else save(menu - id) }) { c ->
            Desks()
            Column(Modifier.weight(1.25f).padding(horizontal = 10.dp).onGloballyPositioned { c.zones["menu"] = it.boundsInRoot() }.verticalScroll(rememberScrollState())) {
                menu.mapNotNull(BY_ID::get).chunked(across).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { t -> key(t.id) { Tile(t.glyph, t.name, Modifier.weight(1f).cell(c, "menu", t.id, L("{0} 빼기", t.name)) { save(menu - t.id) }, badge = { Less(Modifier.align(Alignment.TopEnd).offset(6.dp, (-5).dp)) }) } }
                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (menu.isEmpty()) Empty(L("아래에서 끌어다 놓으세요"))
            }
            Rest(c, menu + "menu", L("누르거나 끌어서 넣어요")) { save(menu + it) }
        }
    }
}
