package com.timmnery.enso.ui

import com.timmnery.enso.Zen
import com.timmnery.enso.get
import com.timmnery.enso.L
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Note
import com.timmnery.enso.on
import com.timmnery.enso.tube
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.Json
import mozilla.components.browser.state.state.SessionState

/** 비밀 탭은 늘 어두운 보라로 보여서 헷갈리지 않아요. */
private val SECRET = Json.parseToJsonElement("""{"type":"gradient","gradientColors":[{"c":[58,38,92],"isPrimary":true},{"c":[24,20,48]}],"opacity":0.8,"texture":0}""")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Root() {
    val ui = LocalUi.current; val b = ui.browser; val activity = LocalActivity.current
    val lib = library(); val local by b.local.collectAsState(); val secret by b.secret.collectAsState()
    val space = lib[local.space]?.takeIf { it.kind == com.timmnery.enso.core.Kind.SPACE } ?: lib.spaces.first()
    val dark = local.dark ?: isSystemInDarkTheme()
    val skin = rememberSkin(if (secret) SECRET else space.data["theme"], secret || dark, !secret && local.mine.tone == "phone")
    val px = LocalDensity.current
    SideEffect { ui.core.gloom.value = dark; ui.core.density.value = px.density }
    val gate by ui.core.guard.locked.collectAsState()
    // 잠긴 비밀 탭으로 가면 지문 창이 바로 떠요.
    val veil = secret && veiled()
    LaunchedEffect(veil, gate) { if (veil && !gate) ui.door { } }
    CompositionLocalProvider(LocalInk provides skin.ink, LocalMine provides local.mine.on(ui.wide), LocalZen provides local.zen) {
        val flex = flexed()
        Box(Modifier.fillMaxSize()) {
        if (flex != null) FlexPanel(Modifier.fillMaxSize().padding(top = with(px) { flex.bottom.toDp() }))
        // 반쯤 접으면 위쪽 절반만 써요. 아래쪽 끝의 시스템 막대는 조작판 자리라서 여기서는 비워 두지 않아요.
        BoxWithConstraints(if (flex != null) Modifier.fillMaxWidth().height(with(px) { flex.top.toDp() }).consumeWindowInsets(PaddingValues(bottom = 2000.dp)) else Modifier.fillMaxSize()) {
            val full = with(px) { Size(maxWidth.toPx(), maxHeight.toPx()) }
            val wide = maxWidth >= 600.dp
            SideEffect { ui.wide = wide }
            val id = currentId()
            val hidden = id != null && b.hidden(space.id) && lib[id]?.essential != true
            val shown = if (id == null || hidden) emptyList() else together(lib, id)
            val blank = blank()
            Backdrop(skin, Modifier.fillMaxSize())

            // 링크를 나란히 볼 때 자리가 좁으면 사이드바가 비켜서 두 칸을 좌우로 놓아요. 사이드바 버튼을 누르면 다시 나와요.
            val pair = if (shown.size == 2) lib.splitWith(id!!) else null
            val aside = pair?.id?.takeIf { wide && !local.compact && it in local.aside && it != ui.firm && pair.str("gridType") == "vsep" && maxWidth >= 520.dp && maxWidth - local.sidebarWidth.dp < 530.dp && maxHeight > maxWidth - local.sidebarWidth.dp }
            SideEffect { ui.tuck = aside }
            val docked = wide && !local.compact && aside == null && !ui.full
            // 사이드바가 없으면 시작 페이지의 배경을 시계 뒤까지 깔아요. 펼친 화면에서 사이드바를 접었을 때도 같아요.
            val dim = local.mine.home.dim().takeIf { !docked && blank && !b.hidden(space.id) }
            if (dim != null) Ground(local.mine.home)
            SideEffect { activity.bars(dim ?: skin.look.dark) }
            Follow(ui)
            // 접고 펼칠 때 페이지는 한 번에 제 크기로 바뀌고, 사이드바와 아래 막대만 미끄러져 들어와요. 페이지를 조금씩 늘리면 매번 다시 그려서 끊겨요.
            val side = remember { Animatable(if (docked) 1f else 0f) }
            LaunchedEffect(docked) { if (docked) ui.drawer = false; side.animateTo(if (docked) 1f else 0f, tween(300, easing = FastOutSlowInEasing)) }
            val typing by remember { derivedStateOf { ui.board.page > 0 } }
            val bar = if (docked || ui.full) 0.dp else local.mine.on(wide).height(id != null || blank)
            // 움직이는 중간값은 여기서 읽지 않아요. 읽으면 스크롤할 때마다 화면 전체를 다시 짜게 돼요. 그리는 쪽에서만 읽어요.
            LaunchedEffect(Unit) { snapshotFlow { ui.hidden }.collectLatest { off -> animate(ui.hide, if (off) 1f else 0f, animationSpec = tween(200)) { v, _ -> ui.hide = v } } }
            // 화면을 꽉 채우기로 했으면 페이지를 맨 위까지 그려요. 시계를 숨겼으면 카메라 구멍 자리도 써요.
            val m = local.mine; val tall = (m.clean || m.fill) && id != null && !hidden && !ui.full && !ui.low
            val around = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            // 쓸어서 움직이는 폰이면 맨 아래 얇은 줄까지 써요. 버튼이 있는 폰이면 버튼 자리는 비워 둬요.
            val deep = tall && m.clean && WindowInsets.tappableElement.getBottom(px) == 0
            val insets = if (ui.full) WindowInsets(0) else (if (!tall) around else if (deep) WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal) else if (m.clean) WindowInsets.navigationBars else around.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))

            SideEffect { ui.board.base = insets.getBottom(px) }
            Row(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                val right = local[Zen.right]
                @Composable fun Side() = Sidebar(Modifier.zIndex(1f).graphicsLayer { translationX = (side.value - 1f) * size.width * if (right) -1 else 1; alpha = side.value }.then(if (tall) Modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets(top = 10.dp))) else Modifier).width(local.sidebarWidth.dp).fillMaxHeight(), docked = true)
                if (docked && !right) Side()
                val drop by animateDpAsState(if (ui.low && id != null && !ui.full && !typing) this@BoxWithConstraints.maxHeight * .4f else 0.dp, label = "low")
                // 페이지의 하단 바 자리. 자판이 올라오면 이만큼은 자판 뒤에 두어서, 페이지는 막대가 그대로 있는 줄 알아요.
                val under = if (deep && bar > 0.dp) bar + with(px) { WindowInsets.navigationBars.getBottom(this).toDp() } else bar
                val lift = remember(under) { Lift(ui.board, if (under > 0.dp) under else 0.dp) }
                Box(Modifier.weight(1f).fillMaxHeight().padding(top = drop).windowInsetsPadding(lift)) {
                    when {
                        hidden -> Locked(space)
                        id != null -> Pages(id, shown, skin, full, under, if (ui.full || tall) 0.dp else local.mine.corner.dp, if (docked && !tall) local.mine.corner.dp else 0.dp,
                            Modifier.fillMaxSize().then(if (docked && !tall) Modifier.padding(start = if (right) 8.dp else 0.dp, top = 6.dp, end = if (right) 0.dp else 8.dp, bottom = 8.dp) else Modifier))
                        docked && veil -> Veiled()
                        blank || docked && !secret && local.mine.tab == "page" -> if (b.hidden(space.id)) Locked(space) else Start(space, docked, if (docked) 0.dp else bar)
                        docked -> Blank(space.str("name").orEmpty())
                        else -> Unit
                    }
                    if (docked) Grip(local.sidebarWidth, right) { w -> b.set { it.copy(sidebarWidth = w) } }
                }
                if (docked && right) Side()
            }
            if (tall && !m.clean) Veil(skin.look.dark)
            if (!docked && !ui.full) Box(Modifier.graphicsLayer { translationY = side.value * 96.dp.toPx() }) { Dock(skin, full, id, deep) }
            if (ui.low && id != null && !ui.full) Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(maxHeight * .4f).pointerInput(Unit) { detectTapGestures { ui.low = false } }, Alignment.Center) { Icon(Ic.up, skin.ink.faint, 26.dp, L("한 손 모드 끄기")) }
            Glance(wide)
            ui.player?.let { Film(it, flex != null) }
            MiniVideo(shown, if (docked) 16.dp else bar + 12.dp, if (docked) 0.dp else bar, ui.drawer && !docked)
            Logins()
            Screens(skin, wide)
            Sheets(wide)
            if (id != null && !ui.full) SpeakBar(if (docked) 12.dp else bar + 10.dp, if (docked) 0.dp else bar)
            if (!ui.full) TvBar(if (docked) 12.dp else bar + 10.dp, if (docked) 0.dp else bar)
            Notes(if (docked) 16.dp else bar + 12.dp)
            Shade(local.mine)
            if (gate) Gate(skin)
        }
        }
    }
    Back(b.glance.collectAsState().value != null)
}

/** 뒤로 가기는 가장 위에 뜬 것부터 차례로 닫아요. 페이지에서 더 갈 곳이 없으면 이 탭을 연 탭으로 돌아가요.
 *  닫을 것도 돌아갈 곳도 없으면 안드로이드에 맡겨서, 홈 화면이 살짝 보이는 원래 동작이 나와요. */
@Composable
private fun Back(glance: Boolean) {
    val ui = LocalUi.current; val b = ui.browser; val activity = LocalActivity.current; val focus = LocalFocusManager.current
    val gate by ui.core.guard.locked.collectAsState(); val zapping by ui.core.boosts.zapping.collectAsState(); val id = currentId(); val blank = blank()
    val page = watch(id) { s -> s.tab(id)?.let { t -> t.content.canGoBack || t.source is SessionState.Source.External || t.parentId?.let { p -> s.tab(p) } != null || tube(t.content.url) } == true }
    val any = !gate && (ui.sheet != null || ui.screens.any { it != Screen.Welcome } || ui.full || glance || ui.drawer || zapping != null || blank || ui.screens.isEmpty() && page)
    fun leave(id: String) {
        val tab = b.live(id)
        when {
            tab?.content?.canGoBack == true -> b.step(id)
            tab != null && tab.source is SessionState.Source.External -> { b.away(id); activity.moveTaskToBack(true) }
            tab?.parentId?.let(b::live) != null && b.local.value[Zen.backClose] && b.lib[id]?.normal != false -> b.away(id)
            else -> activity.moveTaskToBack(true)
        }
    }
    fun back() {
        val tab = b.current
        when {
            ui.sheet != null -> { val s = ui.sheet; ui.sheet = null; if (s is Sheet.Download) s.no(); if (s is Sheet.Permission) s.done(false) }
            ui.screens.isNotEmpty() -> if (ui.screens.last() != Screen.Welcome) ui.leaf() else activity.moveTaskToBack(true)
            ui.full -> activity.leaveFullscreen()
            glance -> {
                val g = b.glance.value?.let(b::live); val file = ui.file?.takeIf { g?.content?.url?.startsWith("content:") != false }
                if (file != null) activity.shut(file) else if (g == null) activity.unglance()
                else b.back(g.id) { if (b.live(g.id)?.content?.canGoBack == true) b.step(g.id) else activity.unglance() }
            }
            ui.drawer -> ui.drawer = false
            zapping != null -> ui.core.boosts.zap(zapping!!, false)
            blank -> b.unblank()
            tab != null -> { focus.clearFocus(); b.back(tab.id) { leave(tab.id) } }
            else -> activity.moveTaskToBack(true)
        }
    }
    // 예전 안드로이드는 뒤로 가기에서 앱을 아예 닫아 버려서 늘 직접 받아요.
    PredictiveBackHandler(any || android.os.Build.VERSION.SDK_INT < 31) { move ->
        try {
            move.collect { e -> ui.edge = if (e.swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1; ui.pull = e.progress }
            back(); delay(220)
        } finally { ui.pull = 0f }
    }
}

/** 페이지가 시계 뒤까지 올라왔을 때, 어떤 페이지에서도 시계와 배터리가 보이게 위쪽을 살짝 덮어요. */
@Composable
private fun BoxScope.Veil(dark: Boolean) {
    val c = if (dark) Color(0xFF17171A) else Color.White; val h = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(h * 1.35f).background(Brush.verticalGradient(0f to c.copy(alpha = .82f), .6f to c.copy(alpha = .6f), 1f to c.copy(alpha = 0f))))
}

/** 앱 잠금 화면. 풀 때까지 아무것도 보이거나 눌리지 않아요. */
@Composable
internal fun Gate(skin: Skin) {
    val ink = LocalInk.current; val activity = LocalStage.current; val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus(); activity.enter() }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }) { Backdrop(skin, Modifier.fillMaxSize()) }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Ic.lock, ink.faint, 38.dp); Spacer(Modifier.height(14.dp)); Label(L("엔소가 잠겨 있어요"), ink.text, weight = FontWeight.Medium); Spacer(Modifier.height(18.dp))
        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(ink.lifted).tap(ink.text) { activity.enter() }.padding(horizontal = 22.dp, vertical = 13.dp)) { Label(L("잠금 해제"), ink.text, weight = FontWeight.Medium) }
    }
}

/** 아무 탭도 고르지 않은 넓은 화면. */
@Composable
private fun Blank(name: String) = Box(Modifier.fillMaxSize(), Alignment.Center) { Title(name) }

/** 스페이스 이름과 검색 칸. 하단 바가 없는 넓은 화면에서 써요. */
@Composable
fun Title(name: String) {
    val ui = LocalUi.current; val ink = LocalInk.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Label(name, ink.text, size = 22.sp, weight = FontWeight.SemiBold); Spacer(Modifier.height(18.dp))
        Row(Modifier.width(360.dp).height(50.dp).clip(RoundedCornerShape(16.dp)).background(ink.soft).tap(ink.text, RoundedCornerShape(16.dp)) { ui.address() }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.search, ink.faint, 19.dp); Spacer(Modifier.width(12.dp)); Label(L("검색 또는 주소 입력"), ink.faint)
        }
    }
}

@Composable
private fun Locked(space: com.timmnery.enso.core.Rec) {
    val ui = LocalUi.current; val ink = LocalInk.current; val activity = LocalActivity.current
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Ic.lock, ink.faint, 38.dp); Spacer(Modifier.height(14.dp)); Label(L("‘{0}’ 스페이스는 잠겨 있어요", space.str("name")), ink.text, weight = FontWeight.Medium); Spacer(Modifier.height(18.dp))
        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(ink.lifted).tap(ink.text) { activity.unlock { ui.browser.unlocked.value += space.id } }.padding(horizontal = 22.dp, vertical = 13.dp)) { Label(L("잠금 해제"), ink.text, weight = FontWeight.Medium) }
    }
}

/** 잠긴 비밀 탭. 다른 스페이스로 넘어가면 일반 탭은 그대로 볼 수 있어요. */
@Composable
fun Veiled() {
    val ui = LocalUi.current; val ink = LocalInk.current
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Ic.lock, ink.faint, 34.dp); Spacer(Modifier.height(14.dp)); Label(L("비밀 탭이 잠겨 있어요"), ink.text, weight = FontWeight.Medium)
        Spacer(Modifier.height(18.dp)); Box(Modifier.clip(RoundedCornerShape(14.dp)).background(ink.lifted).tap(ink.text) { ui.door { } }.padding(horizontal = 22.dp, vertical = 13.dp)) { Label(L("잠금 해제"), ink.text, weight = FontWeight.Medium) }
    }
}

/** 사이드바와 페이지 사이를 끌어서 폭을 바꿔요. */
@Composable
private fun BoxScope.Grip(width: Int, right: Boolean, change: (Int) -> Unit) {
    val now by rememberUpdatedState(width); val set by rememberUpdatedState(change)
    var sum by remember { mutableFloatStateOf(0f) }
    Box(Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).offset(x = if (right) 8.dp else (-8).dp).width(14.dp).fillMaxHeight().pointerInput(right) {
        detectHorizontalDragGestures(onDragStart = { sum = now.toFloat() }) { c, d -> c.consume(); sum += d.toDp().value * if (right) -1 else 1; set(sum.toInt().coerceIn(200, 380)) }
    })
}

/** 저장된 계정으로 로그인하기. 키보드 바로 위에 떠요. */
@Composable
internal fun Logins() {
    val ui = LocalUi.current; val ink = LocalInk.current; val activity = LocalStage.current
    if (ui.logins.isEmpty() && ui.cards.isEmpty() && ui.places.isEmpty()) return
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        Column(Modifier.over().padding(10.dp).widthIn(max = 460.dp).fillMaxWidth().shadow(18.dp, RoundedCornerShape(18.dp)).background(ink.card, RoundedCornerShape(18.dp)).padding(6.dp)) {
            ui.logins.take(4).forEach { l -> MenuRow(l.username.ifBlank { L("사용자 이름 없음") }, Ic.lock, hint = "••••••") { activity.pick(l) } }
            ui.cards.take(4).forEach { c -> MenuRow(brand(c.cardType) + " ···· " + c.number.takeLast(4), Ic.card, hint = "%02d/%02d".format(c.expiryMonth.toIntOrNull() ?: 0, (c.expiryYear.toIntOrNull() ?: 0) % 100)) { activity.pick(c) } }
            ui.places.take(4).forEach { a -> MenuRow(a.name.ifBlank { a.streetAddress.lineSequence().first() }, Ic.house, hint = if (a.name.isBlank()) null else a.streetAddress.lineSequence().first().let { if (it.length > 22) it.take(21) + "…" else it }) { activity.pick(a) } }
        }
    }
}

@Composable
internal fun Notes(up: androidx.compose.ui.unit.Dp) {
    val ui = LocalUi.current
    var note by remember { mutableStateOf<Note?>(null) }; var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ui.browser.notes.collect { if (com.timmnery.enso.Stage.front.let { f -> f == null || f === ui }) { note = it; show = true } } }
    LaunchedEffect(note) { if (note != null) { delay((note?.ms ?: 0) * com.timmnery.enso.SLOW); show = false } }
    Box(Modifier.fillMaxSize().over(low = up, gap = 12.dp).padding(horizontal = 14.dp), Alignment.BottomCenter) {
        AnimatedVisibility(show, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
            val n = note ?: return@AnimatedVisibility
            Row(Modifier.shadow(12.dp, RoundedCornerShape(14.dp)).background(Color(0xFF2A2A2E), RoundedCornerShape(14.dp)).heightIn(min = 46.dp).padding(start = 18.dp, end = if (n.undo != null) 6.dp else 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(n.text, Color.White, Modifier.weight(1f, fill = false).padding(vertical = 10.dp), size = 14.sp, lines = 2)
                n.undo?.let { undo -> Label(n.action, Color(0xFFFFC38F), Modifier.tap(Color.White) { undo(); show = false }.padding(horizontal = 14.dp, vertical = 10.dp), size = 14.sp, weight = FontWeight.SemiBold) }
            }
        }
    }
}
