package com.timmnery.enso.ui

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.timmnery.enso.L
import com.timmnery.enso.SLOW
import com.timmnery.enso.Seen
import com.timmnery.enso.gecko
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.concept.engine.mediasession.MediaSession
import org.mozilla.geckoview.ExperimentalGeckoViewApi
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/** 다른 탭을 보는 동안 작은 창으로 이어 보는 영상. [pane]은 원래 탭이 그려지던 크기예요. 그대로 두어야 페이지의 모양이 바뀌지 않아요. */
@Stable
class Mini(val tab: String, val pane: IntSize, val bar: Int, spot: Seen) {
    var spot by mutableStateOf(spot)
    /** 닫거나 원래 자리로 되돌렸어요. 그 탭으로 돌아가도 페이지 위에 다시 띄우지 않아요. */
    var done = false
}

/**
 * 화면에서 내려간 페이지를 깨어 있게 붙잡아요. 엔진은 탭이 화면에서 빠지면 페이지에 ‘숨겨졌다’고 알리고,
 * 유튜브 같은 사이트는 그 소식을 들으면 영상을 스스로 멈춰요. 그러면 작은 창으로 옮길 영상이 없어져요.
 */
@androidx.annotation.OptIn(ExperimentalGeckoViewApi::class)
class Stay {
    private val faces = mutableMapOf<String, WeakReference<GeckoSession>>()

    /** 이 탭을 그리는 엔진 화면을 기억해요. */
    fun face(id: String, session: GeckoSession?) { if (session != null) faces[id] = WeakReference(session) }
    fun face(id: String): GeckoSession? = faces[id]?.get()

    /** 켜 두면 화면에서 빠져도 쉬지 않아요. 끌 때 true가 나오면, 그동안 미뤄 둔 쉬기가 있다는 뜻이에요. */
    fun keep(id: String, on: Boolean): Boolean = face(id)?.sessionPictureInPicture?.setKeepActive(on) == true

    /** 그만 붙잡아요. 이미 화면에서 빠진 페이지면 이제 쉬게 해요. */
    fun rest(id: String) { val s = face(id); if (s == null) faces -= id else if (keep(id, false) && s.isOpen) s.setActive(false) }
    fun calm() = faces.keys.toList().forEach(::rest)
}

private fun going(t: TabSessionState?) = t?.mediaSessionState?.playbackState == MediaSession.PlaybackState.PLAYING

/** 보던 탭을 떠날 때, 소리 내며 재생하는 영상이 있으면 작은 창으로 옮겨요. */
private fun Ui.leave(id: String) {
    val b = browser; val t = b.live(id); val seat = panes[id]?.takeIf { it.first.width > 0 && it.first.height > 0 }
    if (t == null || seat == null) { stay.rest(id); return }
    val (pane, bar) = seat
    if (!going(t) || t.mediaSessionState?.muted == true || t.content.private && (!b.secret.value || b.veiled) || b.lib.spaceOf(id)?.let(b::hidden) == true) { stay.rest(id); return }
    core.scope.launch {
        // 새로 여는 탭이 바쁘면 답이 늦을 수 있어서 한 번 더 물어요.
        fun url() = b.live(id)?.content?.url ?: t.content.url
        val spot = core.page.film(url = url(), first = true) ?: if (going(b.live(id))) core.page.film(url = url(), first = true) else null
        if (spot == null || id in showing || b.live(id) == null || full) {
            // 답이 너무 늦었어도 페이지는 이미 영상을 내려놓았을 수 있어요. 페이지 위의 작은 창을 되살려 둬요.
            core.page.tell("mini", if (spot != null) "tab" to spot.tab else "url" to url(), "off" to true)
            if (id !in showing) stay.rest(id); return@launch
        }
        mini?.let { if (it.tab != id) drop(it, true) }
        // 영상 옆 버튼으로 페이지 위에 띄워 뒀으면 같은 구석에서 이어받아요.
        spot.at?.let { (x, y) -> corner = Offset(x, y) }
        mini = Mini(id, pane, bar, spot.copy(at = null))
    }
}

/** 작은 창을 치워요. [stop]이면 영상도 멈춰요. */
private fun Ui.drop(m: Mini, stop: Boolean) {
    if (stop) browser.live(m.tab)?.mediaSessionState?.controller?.pause()
    core.page.tell("mini", "tab" to m.spot.tab, "off" to true, "done" to (stop || m.done), "at" to org.json.JSONArray(listOf(corner.x.toDouble(), corner.y.toDouble())))
    if (mini === m) mini = null
    if (m.tab !in showing) stay.rest(m.tab)
}

/**
 * 영상 작은 창. 끌어서 네 구석으로 옮기고, 두 손가락이나 모서리 손잡이로 크기를 바꾸고, 누르면 버튼이 나와요.
 *
 * @param shown 지금 화면에 보이는 탭들. 이 탭들의 영상은 작은 창으로 띄우지 않아요.
 * @param up 아래에서 띄울 높이. @param slide 아래 막대가 숨을 때 따라 내려갈 높이. @param away 탭 목록이 열려 있어서 잠깐 비켜 있어야 하면 true.
 */
@Composable
fun MiniVideo(shown: List<String>, up: Dp, slide: Dp, away: Boolean) {
    val ui = LocalUi.current; val b = ui.browser; val on = LocalMine.current.mini; val secret by b.secret.collectAsState(); val open by b.unlocked.collectAsState(); val lib = library()
    val last = remember { arrayOf(shown) }
    LaunchedEffect(shown, on) {
        val gone = last[0] - shown.toSet(); last[0] = shown; ui.showing = shown
        ui.mini?.takeIf { it.tab in shown || !on }?.let { ui.drop(it, false) }
        gone.forEach { if (on && !ui.full) ui.leave(it) else ui.stay.rest(it) }
    }
    // 영상을 재생하는 동안은 미리 붙잡아 둬요. 탭을 바꾼 다음에 붙잡으면 페이지가 이미 영상을 멈춘 뒤예요.
    // 다른 앱으로 갈 때는 놓아서, 예전처럼 설정대로 멈추거나 이어져요.
    val live = watch(shown, on) { s -> if (on) shown.filter { s.tab(it).let { t -> going(t) && t?.mediaSessionState?.muted != true } } else emptyList() }
    val life = LocalLifecycleOwner.current; var front by remember { mutableStateOf(false) }
    DisposableEffect(life) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) front = true else if (e == Lifecycle.Event.ON_PAUSE) { front = false; ui.stay.calm() } }
        life.lifecycle.addObserver(o); onDispose { life.lifecycle.removeObserver(o); ui.stay.calm() }
    }
    LaunchedEffect(live, shown, front, ui.mini) { if (front) { (shown - live.toSet()).forEach { ui.stay.keep(it, false) }; (live + listOfNotNull(ui.mini?.tab)).forEach { ui.stay.keep(it, true) } } }
    // 다른 영상을 전체 화면으로 보면 작은 창은 멈추고 비켜요.
    LaunchedEffect(ui.full) { if (ui.full) ui.mini?.let { ui.drop(it, true) } }
    val m = ui.mini?.takeIf { it.tab !in shown } ?: return
    val veil = veiled()
    val here = watch(m.tab, secret, veil) { s -> s.tab(m.tab)?.let { t -> t.engineState.engineSession != null && !t.engineState.crashed && (secret && !veil || !t.content.private) } == true }
    val locked = remember(lib, open, m) { lib.spaceOf(m.tab)?.let(b::hidden) == true }
    if (!here || locked) { LaunchedEffect(m) { ui.drop(m, false) }; return }

    LaunchedEffect(m) {
        // 영상이 다음 영상으로 바뀌거나 페이지가 새로 열리면 자리도 달라져요.
        var miss = 0
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(700); val s = ui.core.page.film(tab = m.spot.tab, first = miss > 0)
                if (s != null) { miss = 0; if (s != m.spot) m.spot = s } else if (++miss > 6 && !going(b.live(m.tab))) { ui.drop(m, false); break }
            }
        }
    }
    val saved = LocalMine.current.scale; var scale by remember { mutableFloatStateOf(saved) }; var sizing by remember(m) { mutableStateOf(false) }
    LaunchedEffect(saved) { if (!sizing) scale = saved }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(clear()).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = if (ui.board.height > 0) 12.dp else up).graphicsLayer { alpha = if (away) 0f else 1f; translationY = ui.hide * slide.toPx() }) {
        val px = LocalDensity.current; val s = m.spot; val shape = RoundedCornerShape(16.dp)
        val size = with(px) { Size(maxWidth.toPx(), maxHeight.toPx()).let { all -> remember(all, s.w / s.h, this) { Sizes(all, (s.w / s.h).coerceIn(.4f, 3f), this) } } }
        val wide = size.of(scale); val room = size.room(wide); val w = with(px) { wide.toDp() }; val h = with(px) { (wide / size.ratio).toDp() }
        val scope = rememberCoroutineScope(); val at = remember(m) { Animatable(Offset(room.x * ui.corner.x, room.y * ui.corner.y), Offset.VectorConverter) }
        val now by rememberUpdatedState(size)
        /** 지금 크기에서 붙어 있는 구석의 자리. */
        fun snug() = now.room(now.of(scale)).let { Offset(it.x * ui.corner.x, it.y * ui.corner.y) }
        LaunchedEffect(size, m, saved) { if (!sizing) at.animateTo(snug()) }
        var tools by remember(m) { mutableStateOf(false) }; var touch by remember(m) { mutableIntStateOf(0) }
        LaunchedEffect(tools, touch, sizing) { if (tools && !sizing) { delay(3_000L * SLOW); tools = false } }
        /** 너비를 바꿔요. 붙어 있는 구석은 그대로예요. */
        fun fit(to: Float) { scale = to.coerceIn(now.low, now.high) / now.base }
        /** 크기를 다 바꿨어요. 다음에도 같은 크기로 띄우게 적어 둬요. */
        fun sized() { scope.launch { at.snapTo(snug()); sizing = false }; val n = scale; b.set { it.copy(mine = it.mine.copy(scale = n)) } }
        fun land() { val r = now.room(now.of(scale)); ui.corner = Offset(if (at.value.x > r.x / 2) 1f else 0f, if (at.value.y > r.y / 2) 1f else 0f); scope.launch { at.animateTo(snug()) } }
        Box(Modifier.offset { (if (sizing) snug() else at.value).round() }.size(w, h).shadow(18.dp, shape).clip(shape).background(Color.Black)) {
            key(m) { Film(m, (wide + SPILL * 2) / (s.w * m.pane.width / s.wide), Offset(SPILL, SPILL / size.ratio)) }
            // 이 막이 손가락을 받아요. 아래의 페이지는 눌리지 않아요. 한 손가락으로 끌면 옮기고, 두 손가락으로 벌리거나 오므리면 크기가 바뀌어요.
            if (!away) Box(Modifier.fillMaxSize().pointerInput(m) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false); var far = Offset.Zero; var move = false; var gap = 0f; var from = 0f
                    try {
                        while (true) {
                            val e = awaitPointerEvent(); val on = e.changes.filter { it.pressed }; if (on.isEmpty() || on.any { it.isConsumed && it.previousPressed }) break
                            if (on.size > 1) {
                                val d = (on[0].position - on[1].position).getDistance().coerceAtLeast(1f)
                                if (gap == 0f) { gap = d; from = now.of(scale); move = false; sizing = true } else fit(from * d / gap)
                            } else if (gap == 0f) {
                                val d = on[0].positionChange(); far += d; if (far.getDistance() > viewConfiguration.touchSlop) move = true
                                if (move) scope.launch { val r = now.room(now.of(scale)); at.snapTo(Offset((at.value.x + d.x).coerceIn(0f, r.x), (at.value.y + d.y).coerceIn(0f, r.y))) }
                            }
                            if (move || gap > 0) e.changes.forEach { it.consume() }
                        }
                    } finally { if (gap > 0) sized() else if (move) land() }
                }
            }.pointerInput(m) { detectTapGestures { tools = !tools; touch++ } }) {
                androidx.compose.animation.AnimatedVisibility(tools, enter = fadeIn(), exit = fadeOut()) {
                    val media = watch(m.tab) { it.tab(m.tab)?.mediaSessionState }; val play = if (media != null) media.playbackState == MediaSession.PlaybackState.PLAYING else m.spot.playing
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .46f))) {
                        IconButton(Ic.expand, L("원래 탭으로 돌아가기"), Color.White, Modifier.align(Alignment.TopStart), size = 19.dp) { m.done = true; b.select(m.tab); ui.picked() }
                        IconButton(Ic.close, L("작은 창 닫기"), Color.White, Modifier.align(Alignment.TopEnd), size = 19.dp) { ui.drop(m, true) }
                        // 앱을 나갔다 와서 멈춰 있으면 엔진의 조종 버튼이 없어요. 그때는 페이지에 직접 시켜요.
                        IconButton(if (play) Ic.pause else Ic.play, if (play) L("멈추기") else L("재생"), Color.White, Modifier.align(Alignment.Center), box = 52.dp, size = 28.dp) { touch++; if (media == null) ui.core.page.tell("mini", "tab" to m.spot.tab, "flip" to true) else if (play) media.controller.pause() else media.controller.play() }
                        Grip(m, ui.corner, { now.of(scale) }, { now.ratio }, { sizing = true }, ::fit, ::sized)
                    }
                }
            }
        }
    }
}

/** 작은 창의 크기. 페이지 위의 작은 창(pip.js)과 같은 셈이에요. [base]는 처음 너비, [low]와 [high]는 손으로 바꿀 수 있는 끝이에요. */
private class Sizes(val all: Size, val ratio: Float, px: Density) {
    val base = with(px) { minOf(all.width * .56f, 320.dp.toPx()).let { if (it / ratio > all.height * .4f) all.height * .4f * ratio else it } }
    val high = maxOf(base, minOf(all.width, all.height * .75f * ratio)); val low = minOf(base, with(px) { (if (ratio < 1) 120.dp else 160.dp).toPx() })
    fun of(scale: Float) = (base * scale).coerceIn(low, high)
    fun room(w: Float) = Offset((all.width - w).coerceAtLeast(0f), (all.height - w / ratio).coerceAtLeast(0f))
}

/** 화면 안쪽 아래 구석의 손잡이. 끌면 창의 크기가 바뀌어요. */
@Composable
private fun BoxScope.Grip(m: Mini, corner: Offset, wide: () -> Float, ratio: () -> Float, start: () -> Unit, fit: (Float) -> Unit, done: () -> Unit) {
    val right = corner.x > .5f; val low = corner.y > .5f
    Box(Modifier.align(if (right) Alignment.BottomStart else Alignment.BottomEnd).size(44.dp).semantics { contentDescription = L("크기 바꾸기") }.pointerInput(m, right, low) {
        var from = 0f; var sum = Offset.Zero
        detectDragGestures({ from = wide(); sum = Offset.Zero; start() }, done, done) { c, d ->
            c.consume(); sum += d; val x = if (right) -sum.x else sum.x; val r = ratio()
            // 위쪽 구석에 붙어 있으면 손잡이가 아래로도 움직여요. 아래쪽에 붙어 있으면 옆으로 끈 만큼만 봐요.
            fit(from + if (low) x else (x + sum.y / r) / (1 + 1 / (r * r)))
        }
    }, Alignment.Center) { Icon(Ic.grip, Color.White, 19.dp, modifier = Modifier.graphicsLayer { scaleX = if (right) -1f else 1f }) }
}

/** 영상이 창의 양옆으로 넘치는 픽셀. 창의 크기는 반올림돼서, 꼭 맞추면 끝에 페이지의 배경이 한 줄 비쳐요. */
private const val SPILL = 2f

/** 원래 탭의 페이지를 원래 크기로 그리고, 영상이 있는 자리만 줄여서 창에 맞춰요. [k]는 줄이는 정도, [spill]은 왼쪽 위로 넘치는 만큼. */
@Composable
private fun Film(m: Mini, k: Float, spill: Offset) {
    val core = LocalUi.current.core; val stay = LocalUi.current.stay; val context = LocalContext.current; val px = LocalDensity.current
    val session = watch(m.tab) { it.tab(m.tab)?.engineState?.engineSession } ?: return
    val engine = remember { core.page(context).also { v ->
        gecko(v.asView())?.run { setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW); autofillEnabled = false; isFocusable = false }
        v.asView().importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    } }
    val f = m.pane.width / m.spot.wide
    AndroidView({ engine.asView() }, Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).size(with(px) { m.pane.width.toDp() }, with(px) { m.pane.height.toDp() }).graphicsLayer {
        transformOrigin = TransformOrigin(0f, 0f); scaleX = k; scaleY = k; translationX = -m.spot.x * f * k - spill.x; translationY = -m.spot.y * f * k - spill.y
    })
    DisposableEffect(session) {
        engine.setDynamicToolbarMaxHeight(m.bar); engine.render(session); stay.face(m.tab, gecko(engine.asView())?.session)
        onDispose { engine.release() }
    }
    // 이 창은 다른 앱으로 가도 스스로 내려가지 않아서, 보통 탭처럼 직접 쉬게 해요.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stay.face(m.tab)?.setActive(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { stay.face(m.tab)?.setActive(true) }
}
