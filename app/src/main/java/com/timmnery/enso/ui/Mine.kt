package com.timmnery.enso.ui

import com.timmnery.enso.L
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Ads
import com.timmnery.enso.Blocker
import com.timmnery.enso.SOURCES
import com.timmnery.enso.Finder
import com.timmnery.enso.Mine
import com.timmnery.enso.core.Library
import com.timmnery.enso.host
import com.timmnery.enso.search
import com.timmnery.enso.searches

/** 지금 고른 생김새. */
val LocalMine = compositionLocalOf { Mine() }

private val ROWS = listOf(36 to L("촘촘하게"), 41 to L("보통"), 48 to L("넉넉하게"))

/** 목록 줄 간격을 그림으로. */
private fun DrawScope.lines(ink: Ink, row: Int) {
    val h = size.height; val step = row / 48f * h * .29f; val d = h * .035f
    drawRoundRect(ink.card, cornerRadius = CornerRadius(size.width * .09f)); drawRoundRect(ink.cardText.copy(alpha = .16f), cornerRadius = CornerRadius(size.width * .09f), style = Stroke(1.2.dp.toPx()))
    var y = step * .7f; var i = 0
    while (y < h - d * 2) { drawCircle(ink.accentOnCard, d, Offset(size.width * .16f, y)); drawRoundRect(ink.cardText.copy(alpha = .2f), Offset(size.width * .28f, y - d * .6f), Size(size.width * (if (i % 2 == 0) .55f else .42f), d * 1.2f), CornerRadius(d)); y += step; i++ }
}

/** 밝은 화면과 어두운 화면을 그림으로. null이면 반반이에요. */
private fun DrawScope.tone(ink: Ink, dark: Boolean?) {
    val r = CornerRadius(size.width * .09f); val w = size.width; val h = size.height; val white = Color(0xFFFAFAFA); val black = Color(0xFF222226)
    fun page(c: Color, line: Color) { drawRoundRect(c, cornerRadius = r); listOf(.7f, .5f, .6f).forEachIndexed { i, k -> drawRoundRect(line, Offset(w * .14f, h * (.16f + i * .11f)), Size(w * k, h * .04f), CornerRadius(h)) }; drawRoundRect(line, Offset(w * .14f, h * .84f), Size(w * .72f, h * .08f), CornerRadius(h)) }
    val a = Color.Black.copy(alpha = .16f); val b = Color.White.copy(alpha = .24f)
    when (dark) { true -> page(black, b); false -> page(white, a); null -> { page(white, a); clipRect(left = w / 2) { page(black, b) } } }
    drawRoundRect(ink.cardText.copy(alpha = .16f), cornerRadius = r, style = Stroke(1.2.dp.toPx()))
}

/** 페이지를 화면 어디까지 그릴지를 그림으로. 색이 있는 곳이 페이지예요. */
private fun DrawScope.reach(ink: Ink, way: String) {
    val w = size.width; val h = size.height; val r = CornerRadius(w * .16f); val top = if (way == "bar") h * .13f else 0f
    drawRoundRect(ink.card, cornerRadius = r)
    clipPath(Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, r)) }) {
        drawRect(ink.accentOnCard.copy(alpha = .16f), Offset(0f, top), Size(w, h - top)); val line = ink.cardText.copy(alpha = .2f)
        listOf(.7f, .5f, .62f).forEachIndexed { i, k -> drawRoundRect(line, Offset(w * .14f, h * (.24f + i * .1f)), Size(w * k, h * .035f), CornerRadius(h)) }
        drawRoundRect(line, Offset(w * .14f, h * .85f), Size(w * .72f, h * .07f), CornerRadius(h))
    }
    if (way != "full") { val c = ink.cardText.copy(alpha = .75f); drawRoundRect(c, Offset(w * .14f, h * .05f), Size(w * .2f, h * .03f), CornerRadius(h)); drawCircle(c, h * .017f, Offset(w * .76f, h * .065f)); drawCircle(c, h * .017f, Offset(w * .85f, h * .065f)) }
    drawRoundRect(ink.cardText.copy(alpha = .16f), cornerRadius = r, style = Stroke(1.2.dp.toPx()))
}

@Composable
private fun Pickers(title: String, now: Any, all: List<Pair<Any, String>>, pick: (Any) -> Unit) { val ui = LocalUi.current; Item(title, all.firstOrNull { it.first == now }?.second, onClick = { ui.sheet = Sheet.Pick(title, all.map { (v, n) -> Choice(n, on = v == now) { pick(v) } }) }) }

/** 화면: 채우는 범위, 밝기, 테마, 탭 목록. */
@Composable
fun MineScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val m = local.mine
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    Frame(L("화면")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Head(L("화면 채우기"))
            val way = if (m.clean) "full" else if (m.fill) "under" else "bar"
            Looks(listOf("bar" to L("시계 아래부터"), "under" to L("시계 뒤까지"), "full" to L("꽉 채우기")), way, draw = { v, k -> reach(k, v) }) { v -> set { it.copy(fill = v == "under", clean = v == "full") } }
            Label(when (way) { "bar" -> L("시계와 배터리가 있는 줄은 비워 둬요"); "under" -> L("페이지가 시계 뒤로 이어져요. 맨 위에 붙은 버튼은 시계와 겹칠 수 있어요"); else -> L("시계를 숨기고 끝까지 써요. 위에서 쓸어내리면 시계가 잠깐 보여요") }, ink.cardFaint, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), size = 13.sp, lines = 2)
            Head(L("밝기"))
            Looks(listOf(null to L("폰 설정"), false to L("밝게"), true to L("어둡게")), local.dark, draw = { v, k -> tone(k, v) }) { v -> b.set { it.copy(dark = v) } }
            Spacer(Modifier.height(8.dp))
            Item(L("스페이스 테마"), L("스페이스마다 색과 질감을 바꿔요. PC 젠에도 똑같이 보여요"), onClick = { ui.screens.clear(); ui.sheet = Sheet.Theme(b.space) }) { val skin = rememberSkin(library()[b.space]?.data?.get("theme"), ink.dark); Canvas(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))) { paintSkin(skin) } }
            Item(L("모서리 둥글기")) { Slider(m.corner / 28f, { v -> set { it.copy(corner = (v * 14).toInt() * 2) } }, Modifier.width(150.dp)); Spacer(Modifier.width(14.dp)); Box(Modifier.size(34.dp).border(2.dp, ink.accentOnCard, RoundedCornerShape(topStart = (m.corner * .9f).dp))) }
            Head(L("탭 목록"))
            Looks(ROWS, m.row, draw = { v, k -> lines(k, v) }) { v -> set { it.copy(row = v) } }
            Spacer(Modifier.height(8.dp))
            Pickers(L("에센셜 한 줄에"), m.perRow, listOf<Pair<Any, String>>(0 to L("알아서")) + (3..7).map { it to L("{0}개", it) }) { v -> set { it.copy(perRow = v as Int) } }
        }
    }
}

/** 하단 바와 메뉴. */
@Composable
fun DockScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val m = local.mine
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    @Composable fun Row4(ids: List<String>) = Row(Modifier.padding(end = 4.dp), Arrangement.spacedBy(9.dp)) { ids.take(5).mapNotNull(BY_ID::get).forEach { Icon(it.glyph, ink.cardFaint, 18.dp) } }
    Frame(L("하단 바와 메뉴")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Head(L("모양"))
            BarLooks()
            Spacer(Modifier.height(8.dp))
            Item(L("버튼 배치"), onClick = { ui.show2(Screen.Bar) }) { Row4(if (m.bar == "two") m.second else m.left + m.right) }
            Item(L("메뉴 편집"), onClick = { ui.show2(Screen.Menu) }) { Row4(m.menu) }
            Item(L("스크롤하면 숨기기"), L("페이지를 내릴 때 하단 바가 사라져요")) { Switch(m.hideBar) { on -> set { it.copy(hideBar = on) } } }
            Head(L("주소창"))
            Pickers(L("주소창에 보이는 것"), m.label, listOf("site" to L("사이트 이름"), "title" to L("페이지 제목"), "url" to L("전체 주소"))) { v -> set { it.copy(label = v as String) } }
            Pickers(L("옆으로 쓸 때"), m.swipe, listOf("tab" to L("옆 탭으로 넘기기"), "space" to L("스페이스 바꾸기"), "none" to L("아무 일도 안 하기"))) { v -> set { it.copy(swipe = v as String) } }
            fun act(title: String, now: String, usual: String, save: (String) -> Unit) = @Composable { Item(title, onClick = { ui.sheet = Sheet.Pick(title, listOf(Choice(usual, on = now.isEmpty()) { save("") }, Choice(L("다른 기능 고르기"), on = now.isNotEmpty()) { ui.sheet = Sheet.Tools(title, now.ifEmpty { null }, "") { t -> save(t.orEmpty()) } })) }) { Label(BY_ID[now]?.name ?: usual, ink.cardFaint, size = 14.sp) } }
            act(L("위로 쓸 때"), m.up, L("탭 목록 열기")) { v -> set { it.copy(up = v) } }()
            act(L("길게 누를 때"), m.hold, L("주소 입력")) { v -> set { it.copy(hold = v) } }()
        }
    }
}

/** 웹페이지: 광고 차단, 확장, 글자, 재생. */
@Composable
fun WebScreen() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val ink = LocalInk.current; val local by b.local.collectAsState(); val m = local.mine
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    Frame(L("웹페이지")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Item(L("광고 차단"), onClick = { ui.show2(Screen.Ads) }) { Label(if (!local.adblock) L("꺼짐") else if (local.light) L("가볍게") else L("꼼꼼하게"), ink.cardFaint, size = 14.sp) }
            Item(L("확장 프로그램"), L("폰에 맞는 확장을 골라 두었어요"), onClick = { ui.show2(Screen.Addons) })
            Head(L("글자와 모양"))
            Item(L("글자 크기"), onClick = { ui.sheet = Sheet.Size }) { Label(if (m.text == 0) L("폰 설정") else "${m.text}%", ink.cardFaint, size = 14.sp) }
            Faces(m.face)
            Item(L("확대하면 글줄 맞추기"), L("두 손가락으로 키우면 글이 화면 폭에 맞게 다시 흘러요")) { Switch(m.wrap) { on -> set { it.copy(wrap = on) } } }
            Item(L("모든 사이트 부스트"), L("모든 페이지의 글꼴, 색, 크기를 한 번에 바꿔요"), onClick = { ui.sheet = Sheet.Boost("*") }) { if (local.boosts["*"]?.on == true) Label(L("켜짐"), ink.cardFaint, size = 14.sp) }
            Head(L("동작"))
            Item(L("당겨서 새로고침"), L("페이지 맨 위에서 아래로 당기면 새로고침해요")) { Switch(m.tug) { on -> set { it.copy(tug = on) } } }
            Item(L("음량 버튼으로 넘기기"), L("음악이 나오지 않을 때, 음량 버튼으로 페이지를 넘겨요")) { Switch(m.keys) { on -> set { it.copy(keys = on) } } }
            Head(L("영상과 소리"))
            Item(L("PIP 재생"), L("영상 옆 버튼을 누르거나 다른 탭으로 가면 작은 창으로 이어 봐요")) { Switch(m.mini) { on -> set { it.copy(mini = on) } } }
            Item(L("백그라운드 재생"), if (m.play) L("다른 앱을 쓰거나 화면을 꺼도 소리가 이어져요") else L("앱을 나가거나 화면을 끄면 영상과 음악이 멈춰요")) { Switch(m.play) { on -> set { it.copy(play = on) } } }
        }
    }
}

/** 광고 차단: 켜기, 막는 방법, 필터 목록. */
@Composable
fun AdsScreen() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val ink = LocalInk.current; val scope = rememberCoroutineScope()
    val local by b.local.collectAsState(); val block by core.blocker.status.collectAsState(); val now by core.sieve.now.collectAsState(); val ads = local.ads
    fun set(change: (Ads) -> Ads) = b.set { it.copy(ads = change(it.ads)) }
    @Composable fun way(strong: Boolean, name: String, about: String) { val on = !local.light == strong; Item(name, about, onClick = { if (!on) core.blocker.want(true, strong) }) { if (on) Icon(Ic.check, ink.cardText, 20.dp) } }
    Frame(L("광고 차단")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Item(L("광고 차단"), L("광고와 추적을 막아요")) { Switch(local.adblock) { core.blocker.want(it) } }
            if (!local.adblock) return@Column
            Head(L("막는 방법"))
            way(false, L("가볍게"), L("엔소가 바로 막아요. 빠르고 메모리를 적게 써요"))
            way(true, L("꼼꼼하게"), if (local.light) L("uBlock Origin이 유튜브 광고처럼 까다로운 것까지 막아요") else when (block) { Blocker.Status.INSTALLING -> L("uBlock Origin을 받는 중이에요"); Blocker.Status.FAILED -> L("받지 못했어요. 인터넷을 확인하고 다시 켜 주세요"); else -> L("uBlock Origin이 유튜브 광고처럼 까다로운 것까지 막아요") })
            if (!local.light) return@Column
            Head(L("필터"))
            val use = core.sieve.chosen(ads)
            SOURCES.forEach { s -> Item(s.name, s.about) { Switch(s.id in use) { on -> set { it.copy(lists = if (on) use + s.id else use - s.id) } } } }
            ads.own.forEach { (url, name) -> Item(name, host(url)) { IconButton(Ic.close, L("필터 지우기"), ink.cardFaint, size = 18.dp) { set { it.copy(own = it.own - url) } } } }
            Item(L("필터 추가"), onClick = { ui.sheet = Sheet.Ask(L("필터 추가"), "", L("필터 목록 주소")) { t ->
                val url = t.trim()
                if (!url.startsWith("https://")) b.note(L("https://로 시작하는 주소를 넣어 주세요")) else scope.launch { if (!core.sieve.add(url)) b.note(L("필터 목록을 찾지 못했어요. 주소를 확인해 주세요")) }
            } }) { Icon(Ic.plus, ink.cardFaint, 20.dp) }
            Item(L("필터 업데이트"), when { now.busy -> L("받는 중이에요"); now.failed -> L("일부를 받지 못했어요. 눌러서 다시 받아요"); now.at > 0 -> L("{0}에 받았어요 · 규칙 {1}개", java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(now.at), "%,d".format(now.rules)); else -> null }, onClick = { if (!now.busy) core.sieve.refresh() })
        }
    }
}

/** 검색. */
@Composable
fun SearchScreen() {
    val ui = LocalUi.current; val b = ui.browser; val local by b.local.collectAsState()
    Frame(L("검색")) {
        Column {
            Item(L("검색 엔진"), local.search.name, onClick = { engines(ui) })
            Item(L("검색어 제안"), L("입력하는 글자가 검색 엔진으로 보내져요")) { Switch(local.suggest) { on -> b.set { it.copy(suggest = on) } } }
            Item(L("검색할 때 기록 보이기"), L("전에 검색한 말과 본 페이지가 검색창에 나와요")) { Switch(local.past) { on -> b.set { it.copy(past = on) } } }
        }
    }
}

/** 검색 엔진 고르기와 직접 추가하기. */
fun engines(ui: Ui) {
    val b = ui.browser; val local = b.local.value
    ui.sheet = Sheet.Pick(L("검색 엔진"), local.searches.map { e -> Choice(e.name, on = e.id == local.search.id) { b.set { it.copy(engine = e.id) } } } +
        Choice(L("직접 추가"), Ic.plus) { ui.sheet = Sheet.Finder } +
        local.finders.map { f -> Choice(L("{0} 지우기", f.name), Ic.trash) { b.set { l -> l.copy(finders = l.finders - f, engine = if (l.engine == f.id) "google" else l.engine) } } })
}

@Composable
fun ColumnScope.FinderCard() {
    val ui = LocalUi.current; val b = ui.browser
    var name by remember { mutableStateOf(TextFieldValue()) }; var url by remember { mutableStateOf(TextFieldValue()) }
    CardTitle(L("검색 엔진 추가"), L("검색어가 들어갈 자리에 %s를 넣어 주세요"))
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
        Field(name, { name = it }, L("이름 (예: 다음)")); Field(url, { url = it }, "https://search.daum.net/search?q=%s")
    }
    val at = url.text.trim(); val ok = name.text.isNotBlank() && at.startsWith("http") && "%s" in at && host(at).isNotEmpty()
    Buttons(L("취소"), L("추가"), enabled = ok, no = { ui.sheet = null }) { val f = Finder(Library.newFolderId(), name.text.trim(), at); b.set { it.copy(finders = it.finders + f, engine = f.id) }; ui.sheet = null }
}

/** 웹페이지에 쓸 글꼴 고르기. 가지고 있는 글꼴 파일을 넣을 수 있어요. */
@Composable
private fun Faces(now: String) {
    val ui = LocalUi.current; val b = ui.browser; val faces = ui.core.faces; val scope = rememberCoroutineScope()
    fun use(name: String) { b.set { it.copy(mine = it.mine.copy(face = name)) }; b.note(L("엔소를 껐다 켜면 글꼴이 바뀌어요")) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch { val n = faces.add(u); if (n == null) b.note(L("TTF나 OTF 글꼴 파일을 골라 주세요")) else use(n) } }
    Item(L("글꼴"), onClick = {
        ui.sheet = Sheet.Pick(L("웹페이지 글꼴"), listOf(Choice(L("사이트가 정한 대로"), on = now.isEmpty()) { use("") }) + faces.all().map { n -> Choice(n, on = n == now) { use(n) } } + Choice(L("글꼴 파일 넣기"), Ic.plus) { pick.call(arrayOf("*/*"), b) } +
            if (now.isEmpty()) emptyList() else listOf(Choice(L("‘{0}’ 지우기", now), Ic.trash) { faces.drop(now); use("") }))
    }) { Label(now.ifEmpty { L("사이트가 정한 대로") }, LocalInk.current.cardFaint, size = 14.sp) }
}
