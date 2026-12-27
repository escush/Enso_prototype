package com.timmnery.enso.ui

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.timmnery.enso.Core
import com.timmnery.enso.Home
import com.timmnery.enso.L
import com.timmnery.enso.core.Node
import com.timmnery.enso.core.Rec
import com.timmnery.enso.host
import java.io.File
import java.util.Date
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.concept.storage.FrecencyThresholdOption

private val CELL = 88.dp

/** 시작 페이지에 놓을 수 있는 것들. */
private val HOMES = listOf("clock" to L("시계"), "search" to L("검색 칸"), "pins" to L("고정한 사이트"), "often" to L("자주 가는 사이트"), "shield" to L("막은 광고 수"))
/** 준비해 둔 배경. 위에서 아래로 이어지는 색 두 개예요. */
private val GROUNDS = listOf("#dfe7ea,#a9bfc9", "#f2e3d5,#dba98f", "#dde6da,#8fa891", "#e4deee,#a99cc6", "#2c3e5c,#10182a", "#26262b,#0f0f12")

private fun Core.photo() = File(app.filesDir, "home.jpg")
private fun colors(back: String) = back.split(',').mapNotNull { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }.takeIf { it.size == 2 }

/** 시작 페이지의 배경이 어두우면 true, 밝으면 false. 스페이스 색을 그대로 쓰면 null이에요. */
fun Home.dim(): Boolean? = if (back == "photo") true else colors(back)?.let { (it[0].lum() + it[1].lum()) / 2 < .5f }

/** 풀어 둔 배경 사진. 새 탭을 열 때마다 다시 풀지 않게 앱이 화면에 있는 동안 들고 있어요. */
private var shot: Pair<Triple<Long, Int, Int>, ImageBitmap>? = null
internal fun unshot() { shot = null }
/** 저장해 둔 사진을 그리는 자리에 바로 풀어요. 줄이는 데 시간이 더 걸려서, [w]×[h] 화면보다 많이 클 때(예전에 저장한 사진)만 줄여요. */
internal fun unfold(file: File, w: Int, h: Int): ImageBitmap? {
    if (android.os.Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, i, _ ->
        val k = maxOf(w / i.size.width.toFloat(), h / i.size.height.toFloat()); if (k < .8f) d.setTargetSize(ceil(i.size.width * k).toInt(), ceil(i.size.height * k).toInt())
        d.allocator = ImageDecoder.ALLOCATOR_HARDWARE
    }.asImageBitmap()
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, o); var n = 1; while (o.outWidth / (n * 2) >= w && o.outHeight / (n * 2) >= h) n *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = n; inPreferredConfig = android.graphics.Bitmap.Config.HARDWARE })?.asImageBitmap()
}

/** 고른 사진을 바로 세우고 [side]에 맞춰 줄여서 저장해요. 짧은 쪽이 화면의 긴 쪽과 같으면 돌리거나 접어도 화면을 덮어요. */
internal fun keep(context: android.content.Context, uri: android.net.Uri, to: File, side: Int) {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }; context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, size) }
    var n = 1; while (maxOf(size.outWidth, size.outHeight) / (n * 2) >= 2200) n *= 2
    val turn = context.contentResolver.openInputStream(uri)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }.let { when (it) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f } }
    val raw = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = n })!! }
    val k = minOf(1f, side / minOf(raw.width, raw.height).toFloat())
    val image = if (turn == 0f && k == 1f) raw else android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, android.graphics.Matrix().apply { postScale(k, k); postRotate(turn) }, true)
    to.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
}

/** 시작 페이지의 배경. 사이드바가 없으면 시계 뒤와 하단 바 뒤까지 이어져요. */
@Composable
fun Ground(h: Home, modifier: Modifier = Modifier.fillMaxSize()) {
    val core = LocalUi.current.core
    if (h.back == "photo") {
        val m = LocalResources.current.displayMetrics; val w = m.widthPixels; val t = m.heightPixels; val key = Triple(h.at, w, t)
        val image by produceState(shot?.takeIf { it.first == key }?.second, key) { value = shot?.takeIf { it.first == key }?.second ?: withContext(Dispatchers.IO) { runCatching { unfold(core.photo(), w, t) }.getOrNull() }?.also { shot = key to it } }
        Box(modifier.background(Color(0xFF1B1B1E))) { image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }; Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = h.shade / 100f))) }
    } else colors(h.back)?.let { Box(modifier.background(Brush.verticalGradient(it))) }
}

/**
 * 시작 페이지. 고정한 사이트는 탭 목록과 같은 것이라, PC 젠에서 고정한 사이트도 그대로 나와요. 빈 곳을 길게 누르면 꾸밀 수 있어요.
 *
 * @param docked 사이드바가 늘 보이는 넓은 화면이면 true. 그때는 하단 바가 없어서 검색 칸도 함께 보여줘요. @param bar 하단 바의 높이.
 */
@Composable
fun Start(space: Rec, docked: Boolean, bar: Dp) {
    val ui = LocalUi.current; val home = LocalMine.current.home; val dim = home.dim(); val was = LocalInk.current
    val ink = if (dim == null) was else remember(was, dim) { Ink(dim, if (dim) Color.White.copy(alpha = .94f) else Color(0xE61C1C1F), was.accent, was.card, was.cardText) }
    val parts = home.parts.let { if (docked && "search" !in it && "clock" !in it) listOf("title") + it else if (docked && "search" !in it) it.toMutableList().apply { add(indexOf("clock") + 1, "search") } else it }
    CompositionLocalProvider(LocalInk provides ink) {
        Box(Modifier.fillMaxSize().then(if (docked) Modifier.padding(8.dp).clip(RoundedCornerShape(LocalMine.current.corner.dp)) else Modifier)) {
            if (docked && dim != null) Ground(home)
            BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = bar).pointerInput(Unit) { detectTapGestures(onLongPress = { ui.sheet = Sheet.Dress }) }, Alignment.Center) {
                val most = ((maxWidth - 16.dp) / CELL).toInt().coerceIn(3, 6); val room = maxWidth - 16.dp
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 24.dp), Arrangement.spacedBy(30.dp), Alignment.CenterHorizontally) {
                    parts.forEach { when (it) {
                        "title" -> Title(space.str("name").orEmpty())
                        "clock" -> Clock()
                        "search" -> Seek()
                        "pins" -> Pins(space, most, room, parts.size == 1 || docked)
                        "often" -> Often(most, room)
                        "shield" -> { val n by ui.core.count.all.collectAsState(); Row(verticalAlignment = Alignment.CenterVertically) { Icon(Ic.shield, ink.faint, 16.dp); Spacer(Modifier.width(8.dp)); Label(L("지금까지 막은 광고와 추적 {0}개", "%,d".format(n)), ink.faint, size = 13.sp) } }
                    } }
                }
            }
        }
    }
}

/** 큰 시계와 날짜. */
@Composable
private fun Clock() {
    val ink = LocalInk.current; val context = LocalContext.current; var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(60_000 - System.currentTimeMillis() % 60_000 + 50) } }
    val time = remember(now) { java.text.SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", com.timmnery.enso.Lang.locale).format(now) }
    val day = remember(now) { java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(com.timmnery.enso.Lang.locale, "MMMMdEEEE"), com.timmnery.enso.Lang.locale).format(now) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) { Label(time, ink.text, size = 68.sp, weight = FontWeight.Light); Label(day, ink.text.copy(alpha = ink.text.alpha * .8f), size = 15.sp) }
}

/** 누르면 검색창이 열리는 칸. */
@Composable
private fun Seek() {
    val ui = LocalUi.current; val ink = LocalInk.current
    Row(Modifier.padding(horizontal = 26.dp).widthIn(max = 420.dp).fillMaxWidth().height(50.dp).clip(RoundedCornerShape(17.dp)).background(ink.lifted).tap(ink.text, RoundedCornerShape(17.dp)) { ui.sheet = Sheet.Command("", newTab = true) }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.search, ink.faint, 19.dp); Spacer(Modifier.width(12.dp)); Label(L("검색 또는 주소 입력"), ink.faint)
    }
}

@Composable
private fun <T> Rows(all: List<T>, most: Int, room: Dp, cell: @Composable (T) -> Unit) {
    val across = most.coerceAtMost(all.size)
    Column(Modifier.width(minOf(CELL * across, room)), Arrangement.spacedBy(18.dp)) { all.chunked(across).forEach { line -> Row { line.forEach { Box(Modifier.weight(1f)) { cell(it) } }; repeat(across - line.size) { Spacer(Modifier.weight(1f)) } } } }
}

@Composable
private fun Pins(space: Rec, most: Int, room: Dp, tell: Boolean) {
    val ink = LocalInk.current; val lib = library(); val apart = com.timmnery.enso.Zen.apart.now()
    val all = remember(lib, space.id, apart) { lib.essentials(space.id, apart).map { Node.Tab(it) } + lib.pinned(space.id) }
    if (all.isNotEmpty()) Rows(all, most, room) { Pinned(it) }
    else if (tell) Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Ic.pin, ink.faint, 30.dp); Spacer(Modifier.height(14.dp))
        Label(L("고정한 사이트가 여기에 모여요"), ink.text, weight = FontWeight.Medium); Spacer(Modifier.height(6.dp))
        Label(L("탭 목록에서 탭을 길게 눌러 고정해 보세요"), ink.faint, Modifier.padding(horizontal = 28.dp), size = 13.sp, lines = 2, align = TextAlign.Center)
    }
}

/** 방문 기록에서 고른 자주 가는 사이트. 고정해 둔 사이트는 빼요. */
@Composable
private fun Often(most: Int, room: Dp) {
    val ui = LocalUi.current; val ink = LocalInk.current; val lib = library()
    val all by produceState(emptyList<Pair<String, String?>>(), Unit) {
        val pinned = lib.tabs.filter { !it.normal }.mapNotNull { it.str("url")?.let(::host) }.toSet()
        value = withContext(Dispatchers.IO) { runCatching { ui.core.history.value.getTopFrecentSites(24, FrecencyThresholdOption.SKIP_ONE_TIME_PAGES) }.getOrDefault(emptyList()) }.filter { host(it.url) !in pinned }.distinctBy { host(it.url) }.take(most * if (most > 4) 1 else 2).map { it.url to it.title }
    }
    if (all.isNotEmpty()) Rows(all, most, room) { (url, title) ->
        val name = host(url)
        Column(Modifier.fillMaxWidth().tap(ink.text, round(16), label = title ?: name) { ui.browser.open(url) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(58.dp).background(ink.lifted, round(17)), Alignment.Center) { Favicon(url, null, null, 28.dp) }
            Spacer(Modifier.height(7.dp)); Label(name.removePrefix("m."), ink.text.copy(alpha = ink.text.alpha * .86f), Modifier.padding(horizontal = 4.dp), size = 12.sp, align = TextAlign.Center)
        }
    }
}

/** 시작 페이지 꾸미기: 배경, 보일 것과 순서. 바꾸는 대로 뒤에서 바로 보여요. */
@Composable
internal fun ColumnScope.DressCard() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val core = ui.core; val local by b.local.collectAsState(); val h = local.mine.home; val context = LocalContext.current
    fun set(change: (Home) -> Home) = b.set { it.copy(mine = it.mine.copy(home = change(it.mine.home))) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) core.scope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching {
            val m = context.resources.displayMetrics; keep(context, uri, core.photo(), maxOf(m.widthPixels, m.heightPixels))
        }.onFailure { mozilla.components.support.base.log.Log.log(mozilla.components.support.base.log.Log.Priority.WARN, "enso", it, "photo") }.isSuccess }
        if (ok) set { it.copy(back = "photo", at = System.currentTimeMillis()) } else b.note(L("이 사진은 열 수 없어요"))
    } }
    CardTitle(L("시작 페이지 꾸미기"))
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 14.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp), Arrangement.spacedBy(12.dp)) {
            @Composable fun Dot(key: String, name: String, back: Brush, glyph: Glyph? = null, tint: Color = Color.White, go: () -> Unit) = Box(Modifier.size(46.dp).border(if (h.back == key) 2.dp else 1.dp, if (h.back == key) ink.accentOnCard else ink.cardText.copy(alpha = .14f), CircleShape).padding(4.dp).clip(CircleShape).background(back).tap(ink.cardText, CircleShape, label = name, onClick = go), Alignment.Center) { if (glyph != null) Icon(glyph, tint, 19.dp) }
            val skin = rememberSkin(library()[b.space]?.data?.get("theme"), ink.dark, local.mine.tone == "phone")
            Dot("", L("스페이스 색"), androidx.compose.ui.graphics.SolidColor(ink.cardSoft), Ic.palette, ink.cardText.copy(alpha = .7f)) { set { it.copy(back = "") } }
            Dot("photo", L("내 사진"), androidx.compose.ui.graphics.SolidColor(ink.cardSoft), Ic.image, ink.cardText.copy(alpha = .7f)) { pick.call(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly), b) }
            GROUNDS.forEachIndexed { i, g -> Dot(g, L("배경색 {0}", i + 1), Brush.verticalGradient(colors(g)!!)) { set { it.copy(back = g) } } }
        }
        if (h.back == "photo") Item(L("사진 어둡게")) { Slider(h.shade / 70f, { v -> set { it.copy(shade = (v * 14).roundToInt() * 5) } }, Modifier.width(170.dp)) }
        Spacer(Modifier.height(8.dp))
        // 켠 것이 보이는 순서대로 위에 있고, 손잡이를 끌면 순서가 바뀌어요.
        val order = h.parts.filter { p -> HOMES.any { it.first == p } } + HOMES.map { it.first }.filter { it !in h.parts }
        var held by remember { mutableStateOf<String?>(null) }; var away by remember { mutableFloatStateOf(0f) }; var tall by remember { mutableIntStateOf(1) }
        order.forEach { id -> key(id) {
            val on = id in h.parts; val parts by rememberUpdatedState(h.parts)
            Row(Modifier.fillMaxWidth().zIndex(if (held == id) 1f else 0f).graphicsLayer { translationY = if (held == id) away else 0f }.onSizeChanged { tall = it.height }.background(if (held == id) ink.card else Color.Transparent).height(52.dp).padding(start = 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(HOMES.first { it.first == id }.second, if (on) ink.cardText else ink.cardFaint, Modifier.weight(1f), size = 15.sp)
                Switch(on) { yes -> set { it.copy(parts = if (yes) it.parts + id else it.parts - id) } }
                Box(Modifier.size(46.dp).then(if (!on) Modifier else Modifier.pointerInput(id) {
                    detectVerticalDragGestures(onDragStart = { held = id; away = 0f }, onDragEnd = { held = null; away = 0f }, onDragCancel = { held = null; away = 0f }) { c, by ->
                        c.consume(); away += by; val at = parts.indexOf(id); val step = if (away > tall * .6f) 1 else if (away < -tall * .6f) -1 else 0
                        if (step != 0 && at + step in parts.indices) { away -= step * tall; set { it.copy(parts = parts.toMutableList().apply { add(at + step, removeAt(at)) }) } }
                    }
                }), Alignment.Center) { if (on) Icon(Ic.grip, ink.cardFaint, 19.dp, L("끌어서 순서 바꾸기")) }
            }
        } }
        if (local.mine.tab != "page") Item(L("새 탭을 누르면 이 페이지 열기"), L("지금은 바로 검색창이 열려요")) { Switch(false) { b.set { it.copy(mine = it.mine.copy(tab = "page")) } } }
    }
}

/** 고정한 사이트나 폴더 하나. 누르면 그 탭으로 가고, 길게 누르면 탭 목록과 같은 메뉴가 나와요. */
@Composable
fun Pinned(n: Node, size: Dp = 58.dp, back: Color = LocalInk.current.lifted, on: Boolean = false, drag: Drag? = null, start: () -> Unit = {}, move: () -> Unit = {}, drop: () -> Unit = {}) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser
    fun go(id: String) { b.select(id); ui.picked() }
    val name = when (n) { is Node.Tab -> b.title(n.rec); is Node.Folder -> n.rec.str("name").orEmpty(); is Node.Split -> n.tabs.joinToString(" · ") { b.title(it) } }
    Column(
        Modifier.fillMaxWidth().clip(round(16)).hold(n.id, name, ink.text, {
            when (n) { is Node.Tab -> go(n.id); is Node.Folder -> ui.open(n); is Node.Split -> n.tabs.firstOrNull()?.let { go(it.id) } }
        }, { ui.sheet = when (n) { is Node.Tab -> Sheet.TabMenu(n.id); is Node.Folder -> Sheet.FolderMenu(n.id); is Node.Split -> n.tabs.firstOrNull()?.let { Sheet.TabMenu(it.id) } } }, drag, start, move, drop).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size).then(if (on) Modifier.lift(rounded(15)) else Modifier).background(back, round(if (drag == null) 17 else 15)), Alignment.Center) {
            when (n) {
                is Node.Tab -> RecIcon(n.rec, size * .48f)
                is Node.Split -> Few(n.tabs.take(4))
                is Node.Folder -> { val inside = b.tabsIn(n).take(4); if (inside.isEmpty()) SpaceIcon(n.rec.str("icon"), ink.text, 26.dp, if (ui.core.feeds.isLive(n.rec)) Ic.rss else Ic.folder) else Few(inside) }
            }
        }
        Spacer(Modifier.height(if (drag == null) 7.dp else 4.dp))
        Label(name, ink.text.copy(alpha = ink.text.alpha * .86f), Modifier.padding(horizontal = 4.dp), size = 12.sp, align = TextAlign.Center)
    }
}

/** 폴더 안의 사이트 몇 개를 작게 모아 보여줘요. */
@Composable
private fun Few(all: List<Rec>) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    all.chunked(2).forEach { two -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { two.forEach { RecIcon(it, 17.dp) } } }
}

/** 폴더에 든 것을 카드로 펼쳐요. */
private fun Ui.open(f: Node.Folder) {
    val b = browser
    val news = b.local.value.feeds[f.id]?.items.orEmpty().map { i -> Choice(i.title, Ic.rss) { b.open(i.url); picked() } }
    val tabs = f.children.flatMap { n -> when (n) { is Node.Folder -> listOf(n); is Node.Split -> n.tabs.map { Node.Tab(it) }; is Node.Tab -> listOf(n) } }.map { n ->
        if (n is Node.Folder) Choice(n.rec.str("name").orEmpty(), rec = n.rec) { open(n) } else Choice(b.title((n as Node.Tab).rec), rec = n.rec) { b.select(n.id); picked() }
    }
    if (news.isEmpty() && tabs.isEmpty()) b.note(L("빈 폴더예요")) else sheet = Sheet.Pick(f.rec.str("name").orEmpty(), news + tabs)
}
