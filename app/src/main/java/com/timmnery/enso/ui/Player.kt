package com.timmnery.enso.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.L
import com.timmnery.enso.Playing
import com.timmnery.enso.SLOW
import com.timmnery.enso.host
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 플레이어로 보는 영상이 있는 탭과 영상의 가로세로 비율. */
class Player(val tab: String, val ratio: Float)

private val glow = Color(0xFFFFC38F)

/**
 * 플레이어의 조작 화면. 영상은 페이지가 화면 가득 띄워 두었고, 여기서는 그 위에 버튼만 그려요.
 * 재생은 페이지의 영상이 그대로 해서, 로그인한 사이트나 보호된 영상도 똑같이 나와요.
 *
 * @param flex 반쯤 접어서 아래에 조작판이 따로 있으면 true. 그때는 위에 버튼을 겹치지 않아요.
 */
@Composable
fun Film(p: Player, flex: Boolean) {
    val ui = LocalUi.current; val page = ui.core.page; val scope = rememberCoroutineScope(); val activity = LocalStage.current; val white = Color.White; val soft = white.copy(alpha = .72f)
    var now by remember(p.tab) { mutableStateOf<Playing?>(null) }; var pull by remember { mutableStateOf<Float?>(null) }
    var show by remember { mutableStateOf(true) }; var touch by remember { mutableIntStateOf(0) }; var cover by remember { mutableStateOf(false) }; var before by remember { mutableFloatStateOf(1f) }
    fun ask(op: String, value: Any? = null) { touch++; scope.launch { now = page.media(op, value, true) ?: now } }
    val c = remember { Cinema(ui, activity, { on -> if (on) before = now?.rate ?: 1f; ask("rate", if (on) 2f else before) }) { ask("by", it) } }
    // 페이지가 다른 곳으로 가거나 탭이 바뀌면 끝내요.
    val here = watch(p.tab) { s -> s.page(p.tab)?.let { it.engineState.engineSession != null && !it.engineState.crashed } == true }
    val glance by ui.browser.glance.collectAsState(); val id = currentId()
    LaunchedEffect(here, glance, id) { if (!here || p.tab != glance && p.tab != id && p.tab !in ui.showing) activity.unplay() }
    LaunchedEffect(p.tab) { var miss = 0; while (true) { val m = page.media(player = true); if (m != null) { miss = 0; now = m } else if (++miss >= 8) { activity.unplay(); break }; delay(400) } }
    LaunchedEffect(c.tools) { if (c.tools > 0) { show = !show; touch++ } }
    LaunchedEffect(show, touch, now?.playing, pull != null, ui.covered) { if (show && now?.playing == true && pull == null && !ui.covered) { delay(3_600L * SLOW); show = false } }
    LaunchedEffect(c.word) { if (c.word?.endsWith(L("초")) == true) { delay(700); c.word = null } }
    DisposableEffect(Unit) { onDispose { c.light(-1f) } }

    val alpha by animateFloatAsState(if (show && !flex) 1f else 0f, label = "player")
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().cinema(c, false))
        c.word?.let { Label(it, white, Modifier.align(Alignment.Center).background(Color(0xCC1B1B1E), RoundedCornerShape(16.dp)).padding(horizontal = 22.dp, vertical = 12.dp), size = 18.sp, weight = FontWeight.SemiBold) }
        if (alpha > 0f && c.locked) IconButton(Ic.lock, L("터치 잠금 풀기"), glow, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(top = 14.dp).graphicsLayer { this.alpha = alpha }.background(Color(0xCC1B1B1E), CircleShape)) { c.locked = false; touch++ }
        else if (alpha > 0f) CompositionLocalProvider(LocalInk provides Ink(true, white, white)) {
            val m = now; val long = m?.length?.takeIf { it > 0 } ?: 0.0; val title = watch(p.tab) { it.page(p.tab)?.content?.title }.orEmpty(); val url = watch(p.tab) { it.page(p.tab)?.content?.url }.orEmpty()
            Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
                Box(Modifier.fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .62f), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f)))))
                Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(Ic.back, L("플레이어 끝내기"), white) { activity.unplay() }
                    Label(title.ifBlank { host(url) }, white, Modifier.weight(1f).padding(horizontal = 6.dp), size = 15.sp, weight = FontWeight.Medium)
                    if (!m?.texts.isNullOrEmpty()) IconButton(Ic.captions, L("자막"), if (m!!.texts.any { it.second }) glow else white) {
                        touch++; val all = m.texts
                        if (all.size == 1) ask("text", if (all[0].second) -1 else 0)
                        else ui.sheet = Sheet.Pick(L("자막"), listOf(Choice(L("끄기"), on = all.none { it.second }) { ask("text", -1) }) + all.mapIndexed { i, t -> Choice(t.first.ifBlank { L("자막 {0}", i + 1) }, on = t.second) { ask("text", i) } })
                    }
                    IconButton(Ic.cast, L("TV로 보기"), white) { touch++; ui.sheet = Sheet.Tv(null) }
                    IconButton(Ic.download, L("저장"), white, size = 21.dp) { touch++; ui.sheet = Sheet.Films }
                    IconButton(Ic.pip, L("작은 창으로 보기"), white) { activity.unplay(pip = true) }
                }
                Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(34.dp), Alignment.CenterVertically) {
                    if (m?.live != true) Skip(false) { ask("by", -10) }
                    Box(Modifier.size(72.dp).clip(CircleShape).background(Color.Black.copy(alpha = .34f)).tap(white, CircleShape, label = if (m?.playing == true) L("멈추기") else L("재생")) { ask("toggle") }, Alignment.Center) {
                        if (m?.wait == true) Wait(Modifier.size(34.dp)) else Icon(if (m?.playing == true) Ic.pause else Ic.play, white, 34.dp)
                    }
                    if (m?.live != true) Skip(true) { ask("by", 10) }
                }
                Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 1000.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) {
                    if (m?.live == true) Label(L("실시간"), glow, Modifier.padding(vertical = 10.dp), size = 13.sp, weight = FontWeight.SemiBold)
                    else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val at = pull?.let { it * long } ?: m?.at ?: 0.0
                        Label(if (m == null) "" else time(at), white, Modifier.width(56.dp), size = 13.sp)
                        Slider((if (long > 0) at / long else 0.0).toFloat().coerceIn(0f, 1f), { pull = it }, Modifier.weight(1f)) { pull?.let { ask("to", it * long); now = now?.let { n -> Playing(n.playing, n.rate, n.loop, it * long, n.length, n.live, n.wait, n.src, n.texts) } }; pull = null }
                        Label(if (m == null) "" else time(long), soft, Modifier.width(56.dp), size = 13.sp, align = TextAlign.End)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(Ic.lock, L("터치 잠금"), white, size = 20.dp) { c.locked = true; touch++ }
                        if (m?.live != true) { val r = m?.rate ?: 1f
                            Label(rate(r), if (r != 1f) glow else white, Modifier.tap(white, CircleShape, label = L("빠르기")) { ask("rate", RATES[(RATES.indexOf(r) + 1).coerceAtLeast(0) % RATES.size]) }.padding(horizontal = 12.dp, vertical = 12.dp), size = 14.sp, weight = FontWeight.SemiBold)
                            IconButton(Ic.repeat, L("반복"), if (m?.loop == true) glow else white, size = 20.dp) { ask("loop", m?.loop != true) }
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(Ic.cover, L("화면 채우기"), if (cover) glow else white, size = 21.dp) { cover = !cover; touch++; page.tell("player", "fit" to if (cover) "cover" else "contain") }
                        if (activity.turns) IconButton(Ic.rotate, L("화면 돌리기"), white, size = 21.dp) { touch++; activity.turn() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Skip(ahead: Boolean, go: () -> Unit) = Box(Modifier.size(56.dp).tap(Color.White, CircleShape, label = if (ahead) L("10초 앞으로") else L("10초 뒤로"), onClick = go), Alignment.Center) {
    Label(if (ahead) "+10" else "−10", Color.White, size = 18.sp, weight = FontWeight.SemiBold)
}
