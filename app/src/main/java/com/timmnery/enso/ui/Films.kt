package com.timmnery.enso.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.*
import com.timmnery.enso.Film
import com.timmnery.enso.core.Refused
import com.timmnery.enso.core.Take
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.content.DownloadState

private fun tube(url: String) = host(url).let { it == "youtu.be" || it.endsWith("youtube.com") }

/** 기다리는 동안 도는 고리. */
@Composable
fun Wait(modifier: Modifier, color: Color = Color.White) {
    val turn by rememberInfiniteTransition(label = "wait").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "wait")
    androidx.compose.foundation.Canvas(modifier.graphicsLayer { rotationZ = turn }) { val w = size.minDimension * .1f; drawArc(color, 0f, 270f, false, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round)) }
}

/** 저장을 눌렀을 때. 화질이 여러 가지면 먼저 골라요. */
private fun Ui.keep(f: Film, tab: mozilla.components.browser.state.state.SessionState, activity: Stage, length: Double) {
    val c = tab.content; sheet = null; activity.notices()
    if (!f.stream && !f.dash) { core.menus.injectDownload(tab.id, DownloadState(f.url, contentType = f.type.ifBlank { null }, skipConfirmation = true, private = c.private, referrerUrl = c.url)); return }
    fun go(t: Take) { core.shelf.stream(t, f.url, c.title.ifBlank { host(c.url) }, c.url, c.private); browser.notes.tryEmit(Note(L("동영상을 받고 있어요"), { show(Screen.Library(2)) }, L("보기"))) }
    core.scope.launch {
        val all = try { core.shelf.takes(f, c.url, c.private) } catch (e: Refused) { browser.note(core.shelf.why(e)); return@launch } catch (e: Throwable) { Log.w(e); browser.note(L("동영상을 받지 못했어요")); return@launch }
        val long = f.length.takeIf { it > 0 } ?: all[0].video?.length ?: length
        if (all.size < 2) go(all[0]) else sheet = Sheet.Pick(L("화질"), all.map { t ->
            val size = (t.rate / 8 * long).toLong().takeIf { it > 0 }?.let { L("약 {0}", core.sizes.formatSizeInBytes(it)) }
            Choice(listOfNotNull(if (t.height > 0) "${t.height}p" else null, if (t.rate > 0) "%.1f Mbps".format(t.rate / 1e6) else null, size).joinToString(" · ")) { go(t) }
        })
    }
}

@Composable
fun ColumnScope.FilmsCard() {
    val ui = LocalUi.current; val ink = paper; val id = ui.browser.glance.collectAsState().value ?: currentId() ?: return; val core = ui.core; val scope = rememberCoroutineScope(); val activity = LocalStage.current
    val tab = watch(id) { it.page(id) } ?: return; val tube = tube(tab.content.url); val inside = ui.player != null
    var all by remember { mutableStateOf<List<Film>?>(null) }; var now by remember { mutableStateOf<Playing?>(null) }
    LaunchedEffect(Unit) {
        core.page.awake(); var f = emptyList<Film>()
        // 페이지가 무거우면 답이 늦을 수 있어서 한 번 더 물어봐요.
        for (n in 1..2) { now = core.page.media(player = inside) ?: now; f = core.page.films().ifEmpty { now?.src?.takeIf { it.startsWith("http") }?.let { listOf(Film(it, "", 0, now!!.length, false)) }.orEmpty() }; if (f.isNotEmpty()) break }
        all = f; if (f.count { it.stream } > 1 || f.size > 1 && f.any { it.dash }) all = core.shelf.tidy(f, tab.content.url, tab.content.private)
    }
    CardTitle(L("동영상"))
    now?.takeIf { !inside }?.let { p ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(if (p.playing) Ic.pause else Ic.play, if (p.playing) L("멈춤") else L("재생"), ink.cardText) { scope.launch { core.page.media("toggle"); delay(120); now = core.page.media() } }
            IconButton(Ic.repeat, L("반복"), if (p.loop) ink.accentOnCard else ink.cardText.copy(alpha = .5f)) { scope.launch { now = core.page.media("loop", !p.loop) } }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 6.dp), Arrangement.spacedBy(6.dp)) { Chips(RATES.map { it to rate(it) }, p.rate) { r -> scope.launch { now = core.page.media("rate", r) } } }
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            if (LocalMine.current.player && !tube) MenuRow(L("플레이어로 보기"), Ic.film) { ui.sheet = null; core.page.tell("player", "any" to !p.playing) }
            MenuRow(L("TV로 보기"), Ic.cast) { ui.sheet = Sheet.Tv(null) }
        }
        Gap()
    }
    val found = all; val flows = found?.count { it.stream || it.dash } ?: 0
    when {
        found == null -> Label(L("동영상을 찾고 있어요"), ink.cardFaint, Modifier.padding(22.dp))
        tube -> Label(L("유튜브 영상은 저장할 수 없어요"), ink.cardFaint, Modifier.padding(horizontal = 22.dp, vertical = 14.dp), size = 14.sp)
        found.isEmpty() -> Label(L("저장할 수 있는 동영상이 없어요. 한 번 재생한 뒤에 다시 열어 보세요"), ink.cardFaint, Modifier.padding(horizontal = 22.dp, vertical = 14.dp), size = 14.sp, lines = 2)
        else -> LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(found, key = { it.url }) { f -> val flow = f.stream || f.dash
                val name = java.net.URLDecoder.decode(f.url.substringBefore('?').substringAfterLast('/').ifBlank { L("동영상") }.replace("%(?![0-9a-fA-F]{2})".toRegex(), "%25"), "UTF-8")
                Item(if (flow) tab.content.title.ifBlank { name } else name, listOfNotNull(if (flow && flows > 1) name else if (flow) L("스트리밍 영상") else if (f.audio) L("소리") else null, f.length.takeIf { it > 0 }?.let(::time), f.size.takeIf { it > 0 && !flow }?.let { core.sizes.formatSizeInBytes(it) }).joinToString(" · ").ifEmpty { host(f.url) }, if (f.audio) Ic.sound else Ic.film) {
                    IconButton(Ic.more, L("더 보기"), ink.cardFaint, size = 19.dp) { ui.sheet = Sheet.Pick(if (flow) tab.content.title.ifBlank { name } else name, listOf(
                        Choice(L("TV로 보기"), Ic.cast) { ui.sheet = Sheet.Tv(f) },
                        Choice(L("다른 앱으로 재생"), Ic.out) { ui.sheet = null; activity.elsewhere(f.url, if (f.stream) "application/x-mpegURL" else if (f.dash) "application/dash+xml" else if (f.audio) "audio/*" else "video/*") })) }
                    IconButton(Ic.download, L("저장"), ink.cardText, size = 20.dp) { ui.keep(f, tab, activity, now?.length?.takeIf { flows == 1 } ?: 0.0) }
                }
            }
        }
    }
}

/** TV로 보내기. 보내는 중이면 조작판이 나와요. */
@Composable
fun ColumnScope.TvCard(film: Film?) {
    val ui = LocalUi.current; val ink = paper; val core = ui.core; val cast = core.cast; val activity = LocalStage.current; val on = cast.now.collectAsState().value
    var change by remember { mutableStateOf(false) }
    if (on != null && !change && film == null) { TvPanel(on) { change = true }; return }
    val tvs by cast.tvs.collectAsState(); val looking by cast.looking.collectAsState(); val id = ui.browser.glance.collectAsState().value ?: currentId(); val tab = watch(id) { s -> id?.let(s::page) }
    val home = remember { cast.home() != null }; val tube = tab?.content?.url?.let(::tube) == true
    var pick by remember { mutableStateOf(film) }; var at by remember { mutableDoubleStateOf(0.0) }; var ready by remember { mutableStateOf(film != null) }
    DisposableEffect(Unit) { if (!tube) cast.hunt(); onDispose { cast.rest() } }
    LaunchedEffect(Unit) {
        core.page.awake(); val now = core.page.media(player = ui.player != null); at = now?.at ?: 0.0
        // 지금 보는 영상의 파일 주소를 알면 그것을, 조각내어 트는 영상이면 페이지가 처음 부른 목록을 보내요.
        if (film == null) { val all = core.page.films().filter { !it.audio }; pick = now?.src?.takeIf { it.isNotEmpty() }?.let { u -> all.firstOrNull { it.url == u } ?: Film(u, "", 0, now.length, false) } ?: all.firstOrNull { it.stream } ?: all.firstOrNull { it.dash }; ready = true }
    }
    CardTitle(L("TV로 보기"), when { tube -> L("유튜브 영상은 유튜브 앱에서 보내 주세요"); !home -> L("와이파이에 연결하면 같은 와이파이의 크롬캐스트를 찾아요"); ready && pick == null -> L("이 영상은 TV로 보낼 수 없어요"); else -> null })
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 10.dp)) {
        val f = pick
        if (tube) MenuRow(L("유튜브 앱으로 열기"), Ic.out) {
            val url = tab!!.content.url; ui.sheet = null; core.scope.launch { if (now(core) == true) core.page.media("toggle"); activity.youtube(url) }
        }
        if (home && !tube && !(ready && f == null)) {
            tvs.forEach { t -> MenuRow(t.name, Ic.desktop, on = on?.tv?.id == t.id) {
                if (f == null || tab == null) return@MenuRow
                ui.sheet = null; activity.notices(); core.scope.launch { if (now(core) == true) core.page.media("toggle", player = ui.player != null) }
                core.cast.play(t, Send(f, tab.content.title.ifBlank { host(tab.content.url) }, tab.content.url, tab.content.private, at)); activity.unplay()
            } }
            if (looking) Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Wait(Modifier.size(18.dp), ink.cardFaint); Spacer(Modifier.width(14.dp)); Label(L("TV를 찾고 있어요"), ink.cardFaint, size = 15.sp) }
            else if (tvs.isEmpty()) Label(L("찾은 크롬캐스트가 없어요. TV를 켜고 폰과 같은 와이파이에 연결해 주세요"), ink.cardFaint, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), size = 14.sp, lines = 3)
        }
    }
}
private suspend fun now(core: Core) = core.page.media(player = false)?.playing ?: core.page.media(player = true)?.playing

@Composable
private fun ColumnScope.TvPanel(on: OnTv, change: () -> Unit) {
    val ui = LocalUi.current; val ink = paper; val cast = ui.core.cast; val s = on.shown; var pull by remember { mutableStateOf<Float?>(null) }; var loud by remember { mutableStateOf<Float?>(null) }
    CardTitle(on.title, if (on.wait) L("{0}에 잇고 있어요", on.tv.name) else on.tv.name)
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (s.length > 0) Row(verticalAlignment = Alignment.CenterVertically) { val at = pull?.let { it * s.length } ?: s.at
            Label(time(at), ink.cardFaint, Modifier.width(56.dp), size = 13.sp)
            Slider((at / s.length).toFloat().coerceIn(0f, 1f), { pull = it }, Modifier.weight(1f)) { pull?.let { cast.seek(it * s.length) }; pull = null }
            Label(time(s.length), ink.cardFaint, Modifier.width(56.dp), size = 13.sp, align = TextAlign.End)
        }
        Row(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
            Label("−10", ink.cardText, Modifier.tap(ink.cardText, CircleShape, label = L("10초 뒤로")) { cast.by(-10.0) }.padding(14.dp), size = 17.sp, weight = FontWeight.Medium)
            Box(Modifier.size(64.dp).clip(CircleShape).background(ink.accentOnCard).tap(Color.White, CircleShape, label = if (s.playing) L("멈추기") else L("재생")) { cast.toggle() }, Alignment.Center) { if (on.wait) Wait(Modifier.size(28.dp)) else Icon(if (s.playing) Ic.pause else Ic.play, Color.White, 28.dp) }
            Label("+10", ink.cardText, Modifier.tap(ink.cardText, CircleShape, label = L("10초 앞으로")) { cast.by(10.0) }.padding(14.dp), size = 17.sp, weight = FontWeight.Medium)
        }
        if (s.volume >= 0) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Ic.sound, ink.cardFaint, 19.dp, L("TV 소리 크기")); Spacer(Modifier.width(12.dp)); Slider(loud ?: s.volume, { loud = it }, Modifier.weight(1f)) { loud?.let(cast::volume); loud = null } }
    }
    Spacer(Modifier.height(6.dp))
    Buttons(L("다른 TV"), L("그만 보기"), no = change) { ui.sheet = null; cast.stop() }
}

/** TV로 보내는 동안 페이지 아래에 떠 있는 작은 막대. */
@Composable
fun TvBar(up: Dp, slide: Dp) {
    val ui = LocalUi.current; val ink = paper; val cast = ui.core.cast; val n = cast.now.collectAsState().value ?: return; if (ui.sheet != null) return
    Box(Modifier.fillMaxSize().over(low = up, gap = 12.dp).padding(horizontal = 14.dp).graphicsLayer { translationY = ui.hide * slide.toPx() }, Alignment.BottomCenter) {
        Row(Modifier.widthIn(max = 420.dp).shadow(14.dp, CircleShape).background(ink.card, CircleShape).tap(ink.cardText, CircleShape, label = L("TV 조작판")) { ui.sheet = Sheet.Tv(null) }.padding(start = 16.dp, end = 6.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.cast, ink.accentOnCard, 20.dp); Spacer(Modifier.width(10.dp))
            Label(n.tv.name, ink.cardText, Modifier.weight(1f, fill = false), size = 14.sp, weight = FontWeight.Medium)
            if (n.wait) Wait(Modifier.padding(13.dp).size(18.dp), ink.cardFaint) else IconButton(if (n.shown.playing) Ic.pause else Ic.play, if (n.shown.playing) L("멈추기") else L("재생"), ink.cardText) { cast.toggle() }
            IconButton(Ic.close, L("그만 보기"), ink.cardFaint, size = 18.dp) { cast.stop() }
        }
    }
}
