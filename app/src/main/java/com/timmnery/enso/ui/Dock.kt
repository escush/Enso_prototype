package com.timmnery.enso.ui

import com.timmnery.enso.L
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.timmnery.enso.Mine
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 작은 하단 바의 높이. 두 줄로 쓰면 [BAR2]예요. */
val BAR = 52.dp
val BAR2 = 98.dp
fun Mine.height(page: Boolean) = if (page && bar == "two") BAR2 else BAR
val PANEL = 560.dp

/** 하단 바에서 목록이 얼마나 올라와 있는지. 0이면 바만 보여요. */
@Stable
private class Rise(private val scope: CoroutineScope) {
    var now by mutableFloatStateOf(-1f); private set
    var small = 0f; var tall = 0f
    /** 끝까지 끌어 올렸는지. */
    var full by mutableStateOf(false)
    private var job: Job? = null
    fun drag(dy: Float, floor: Float = 0f): Float { job?.cancel(); val to = (now - dy).coerceIn(floor, max(tall, floor)); val used = now - to; now = to; return used }
    fun jump(to: Float) { job?.cancel(); now = to }
    fun go(to: Float, speed: Float = 0f) { job?.cancel(); if (now == to) return; job = scope.launch { animate(now, to, -speed, spring(Spring.DampingRatioNoBouncy, 520f, 1f)) { v, _ -> now = v } } }
}

/** 화면 아래의 작은 바. 누르거나 쓸어 올리면 탭 목록이 이어서 올라와요. [deep]이면 숨을 때 화면 끝까지 비켜 줘요. */
@Composable
fun Dock(skin: Skin, full: Size, id: String?, deep: Boolean) {
    val ui = LocalUi.current; val ink = LocalInk.current; val px = LocalDensity.current; val scope = rememberCoroutineScope()
    val under = WindowInsets.navigationBars.getBottom(px); val over = WindowInsets.systemBars.union(WindowInsets.displayCutout).getTop(px)
    val mine = LocalMine.current; val blank = blank(); val page = id != null || blank; val bar = with(px) { mine.height(page).toPx() }; val width = with(px) { min(full.width, PANEL.toPx()) }
    val home = !page; val open = home || ui.drawer
    val room = full.height - over - under - bar
    val wish = with(px) { sidebarHeight(width.toDp()).toPx() }
    val rise = remember { Rise(scope) }
    rise.tall = min(wish, room * .95f); rise.small = if (home) rise.tall else min(rise.tall, room * .6f)
    val target = when { !open -> 0f; rise.full -> rise.tall; else -> rise.small }
    LaunchedEffect(open) { if (!open) rise.full = false }
    LaunchedEffect(target) { if (rise.now < 0) rise.jump(target) else rise.go(target) }

    fun settle(speed: Float) {
        val fling = with(px) { 320.dp.toPx() }
        val to = when {
            speed < -fling -> if (rise.now >= rise.small * .98f) rise.tall else rise.small
            speed > fling -> if (rise.now > rise.small * 1.02f) rise.small else 0f
            rise.now > (rise.small + rise.tall) / 2 && rise.tall > rise.small -> rise.tall
            rise.now > rise.small * .55f -> rise.small
            else -> 0f
        }.let { if (home && it == 0f) rise.small else it }
        rise.full = to > rise.small; if (!home) ui.drawer = to > 0
        rise.go(to, speed)
    }
    val pull = Modifier.draggable(rememberDraggableState { rise.drag(it) }, Orientation.Vertical, onDragStopped = { settle(it) })
    // 위로 쓸 때 할 일을 따로 골랐으면 목록을 끌어올리는 대신 그 일을 해요.
    val activity = LocalActivity.current; var lift by remember { mutableFloatStateOf(0f) }
    val throwUp = Modifier.draggable(rememberDraggableState { lift += it }, Orientation.Vertical, onDragStopped = { v -> if (lift < with(px) { -26.dp.toPx() } || v < with(px) { -500.dp.toPx() }) ui.chosen(mine.up, id, activity) { ui.drawer = true }; lift = 0f })
    // 목록이 맨 위일 때 더 내리면 바로 돌아가고, 다 안 보일 때 올리면 먼저 커져요.
    val nest = remember(home) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y < 0 && rise.now < rise.tall - .5f) Offset(0f, rise.drag(available.y)) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y > 0 && !home) Offset(0f, rise.drag(available.y)) else Offset.Zero
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (rise.now == rise.small || rise.now == rise.tall) return Velocity.Zero
                settle(available.y); return available
            }
        }
    }
    val up = rise.now.coerceAtLeast(0f); val part = if (rise.small > 0) (up / rise.small).coerceIn(0f, 1f) else 0f

    val still = id == null || up > 0; val far = bar + if (deep) under else 0
    fun gone() = if (still) 0f else ui.hide * far
    Box(Modifier.fillMaxSize()) {
        if (!home && up > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = part * if (ink.dark) .5f else .26f)).pointerInput(Unit) { detectTapGestures { ui.drawer = false } })
        if (up > 0) {
            val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp); val tall = max(up, rise.small)
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = with(px) { (bar + under).toDp() }).width(with(px) { width.toDp() }).height(with(px) { tall.toDp() })
                    .graphicsLayer { translationY = tall - up }
                    .then(if (home) Modifier else Modifier.shadow(22.dp, shape)).then(pull).nestedScroll(nest).pointerInput(Unit) { detectTapGestures { } },
            ) {
                if (!home) Canvas(Modifier.matchParentSize().clipToBounds()) { paintSkin(skin, full, (full.width - size.width) / 2, full.height - under - bar - up) }
                Column(Modifier.fillMaxSize()) {
                    if (!home || rise.tall < wish) Handle(ink, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 7.dp)) else Spacer(Modifier.height(18.dp))
                    Sidebar(Modifier.weight(1f).fillMaxWidth(), docked = false)
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(px) { (bar + under).toDp() }).graphicsLayer { translationY = gone() }.then(if (mine.up.isNotEmpty() && !open) throwUp else pull)) {
            Canvas(Modifier.matchParentSize().clipToBounds()) { paintSkin(skin, full, 0f, full.height - size.height + gone()) }
            Column(Modifier.align(Alignment.TopCenter).widthIn(max = PANEL).fillMaxWidth().padding(horizontal = 6.dp)) {
                val two = page && mine.bar == "two"
                Row(Modifier.fillMaxWidth().height(BAR), verticalAlignment = Alignment.CenterVertically) {
                    // 펼친 화면에서 사이드바를 접어 두면 다시 펴는 버튼이 저절로 나와요. 하단 바에 직접 놓아 두었으면 그것만 보여요.
                    if (ui.wide && (!page || "sidebar" !in if (two) mine.second else mine.left + mine.right)) ToolButton("sidebar", id)
                    if (page && !two) mine.left.forEach { ToolButton(it, id) }
                    Pill(Modifier.weight(1f).padding(horizontal = 4.dp).then(if (id != null && mine.swipe != "none") side(mine.swipe) else Modifier), id, more = !two && "menu" !in mine.left + mine.right || two && "menu" !in mine.second)
                    if (!page) ToolButton("menu", null) else if (!two) mine.right.forEach { ToolButton(it, id) }
                }
                if (two) Row(Modifier.fillMaxWidth().height(BAR2 - BAR), Arrangement.SpaceEvenly, Alignment.Top) { mine.second.forEach { ToolButton(it, id) } }
            }
        }
    }
}

/** 주소창을 옆으로 쓸면 옆 탭이나 옆 스페이스로 넘어가요. */
@Composable
private fun side(kind: String): Modifier {
    val b = LocalUi.current.browser; val px = LocalDensity.current; val scope = rememberCoroutineScope()
    var x by remember { mutableFloatStateOf(0f) }
    val far = with(px) { 64.dp.toPx() }
    return Modifier.graphicsLayer { translationX = x * .45f; alpha = 1f - (kotlin.math.abs(x) / far * .35f).coerceAtMost(.5f) }
        .draggable(rememberDraggableState { x += it }, Orientation.Horizontal, onDragStopped = { v ->
            val by = if (kotlin.math.abs(x) > far || kotlin.math.abs(v) > far * 14) (if (x < 0) 1 else -1) else 0
            if (by != 0) if (kind == "tab") b.stepTab(by) else b.stepSpace(by)
            scope.launch { animate(x, 0f, 0f, spring(Spring.DampingRatioNoBouncy, 700f)) { now, _ -> x = now } }
        })
}

@Composable
private fun Handle(ink: Ink, modifier: Modifier) = Box(modifier.size(34.dp, 4.dp).background(ink.text.copy(alpha = .2f), CircleShape))

/** 탭 목록 버튼의 그림. 지금 스페이스를 보여줘요. */
@Composable
fun SpaceMark(open: Boolean) {
    val ink = LocalInk.current; val b = LocalUi.current.browser
    val lib = library(); val secret by b.secret.collectAsState(); val local by b.local.collectAsState()
    val icon = lib[local.space]?.str("icon")
    Box(Modifier.semantics { contentDescription = if (open) L("목록 닫기") else L("탭 목록") }) {
        when { open -> Icon(Ic.down, ink.text, 20.dp); secret -> Icon(Ic.mask, ink.text, 20.dp); icon.isNullOrEmpty() -> Icon(Ic.up, ink.text, 20.dp); else -> SpaceIcon(icon, ink.text, 20.dp) }
    }
}
