package com.timmnery.enso.ui

import com.timmnery.enso.get
import com.timmnery.enso.L
import com.timmnery.enso.Lang
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Block
import com.timmnery.enso.Local
import com.timmnery.enso.MainActivity
import com.timmnery.enso.Note
import com.timmnery.enso.host
import com.timmnery.enso.short
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.TabSessionState

/**
 * 메뉴와 하단 바에 둘 수 있는 것 하나.
 *
 * @param page 열린 웹페이지가 있어야 하면 true.
 * @param on 지금 켜져 있는지. 켜져 있으면 색이 들어와요.
 */
class Tool(val id: String, val name: String, val glyph: Glyph, val page: Boolean = true, val on: (Ui, Local, TabSessionState?) -> Boolean = { _, _, _ -> false }, val run: (Ui, String, MainActivity) -> Unit)

private fun Ui.site(id: String) = browser.live(id)?.content?.url?.takeIf { it.startsWith("http") }?.let(::host)
/** 펼친 화면에서는 사이드바를 접거나 펴고, 접은 화면에서는 탭 목록을 여닫아요. */
fun Ui.side() { if (wide) { if (tuck != null) firm = tuck else fold(); drawer = false } else drawer = !drawer }
/** 사이드바를 접거나 펴요. 시작 페이지를 보던 중이면 접어도 탭 목록으로 바뀌지 않고 그대로 있어요. */
fun Ui.fold() { if (docked && browser.home.value && !browser.secret.value && browser.local.value.mine.tab == "page") browser.fresh.value = true; browser.set { it.copy(compact = !it.compact) } }
fun Ui.work(run: suspend () -> Unit) { core.scope.launch { run() } }
/** 링크를 ‘Link Library’에 넣어요. */
fun Ui.scrap(url: String, title: String) = work { val new = core.scraps.keep(url, title); browser.notes.tryEmit(Note(if (new) L("Link Library에 저장했어요") else L("이미 저장한 링크예요"), { show(Screen.Library(LINKS)) }, L("보기"))) }

val TOOLS: List<Tool> = listOf(
    Tool("menu", L("메뉴"), Ic.menu, false) { ui, _, _ -> ui.sheet = Sheet.PageMenu },
    Tool("list", L("탭 목록"), Ic.stack, false) { ui, _, _ -> ui.drawer = !ui.drawer },
    // 펼친 화면에서 사이드바를 접고 펴요. 접은 화면에는 사이드바가 없어서 메뉴와 하단 바에 보이지 않아요.
    Tool("sidebar", L("사이드바"), Ic.sidebar, false, on = { ui, l, _ -> ui.wide && !l.compact && ui.tuck == null }) { ui, _, _ -> ui.side() },
    Tool("plus", L("새 탭"), Ic.plus, false) { ui, _, _ -> ui.newTab() },
    Tool("secret", L("비밀 탭"), Ic.mask, false) { ui, _, _ -> ui.newSecret() },
    Tool("back", L("뒤로"), Ic.back) { ui, id, _ -> ui.browser.back(id) },
    Tool("forward", L("앞으로"), Ic.forward) { ui, id, _ -> ui.core.sessions.goForward(id) },
    Tool("reload", L("새로고침"), Ic.reload) { ui, id, _ -> ui.core.sessions.reload(id) },
    Tool("close", L("탭 닫기"), Ic.close) { ui, id, _ -> ui.browser.close(id) },
    Tool("twin", L("탭 복제"), Ic.twin) { ui, id, _ -> ui.browser.duplicate(id) },
    Tool("reopen", L("닫은 탭 열기"), Ic.clock, false) { ui, _, _ -> ui.browser.local.value.closed.firstOrNull()?.let(ui.browser::reopen) ?: ui.browser.note(L("최근에 닫은 탭이 없어요")) },
    Tool("share", L("공유"), Ic.share) { ui, id, a -> ui.browser.live(id)?.content?.let { share(a, it.url, it.title) } },
    Tool("copy", L("주소 복사"), Ic.copy) { ui, id, _ -> ui.browser.live(id)?.content?.let { copy(ui, it.url) } },
    Tool("bookmark", L("북마크 추가"), Ic.book) { ui, id, _ -> ui.work { val c = ui.browser.live(id)?.content ?: return@work; val store = ui.core.bookmarks.value
        val old = ui.core.scraps.split(c.url).second
        if (old.isEmpty()) { store.addItem("mobile______", c.url, c.title, null); ui.browser.note(L("북마크에 추가했어요")) } else { old.forEach { store.deleteNode(it.guid) }; ui.browser.note(L("북마크에서 지웠어요")) }; ui.core.scraps.touched() } },
    Tool("scrap", L("스크랩"), Ic.link) { ui, id, _ -> ui.browser.live(id)?.content?.let { ui.scrap(it.url, it.title) } },
    Tool("bookmarks", L("북마크"), Ic.book, false) { ui, _, _ -> ui.show(Screen.Library(1)) },
    Tool("library", L("방문 기록"), Ic.clock, false) { ui, _, _ -> ui.show(Screen.Library()) },
    Tool("downloads", L("다운로드"), Ic.download, false) { ui, _, _ -> ui.show(Screen.Library(2)) },
    Tool("translate", L("번역"), Ic.translate, on = { _, _, t -> t?.translationsState?.isTranslated == true }) { ui, _, _ -> if (ui.browser.local.value[com.timmnery.enso.Zen.translate]) ui.sheet = Sheet.Translate else ui.browser.notes.tryEmit(Note(L("설정에서 웹페이지 번역이 꺼져 있어요"), { ui.show(Screen.Speech) }, L("설정"))) },
    Tool("find", L("페이지에서 찾기"), Ic.search) { ui, _, _ -> ui.sheet = Sheet.Find },
    Tool("reader", L("읽기 모드"), Ic.text, on = { _, _, t -> t?.readerState?.active == true }) { ui, id, _ ->
        val tab = ui.browser.live(id); val r = ui.reader
        if (tab != null && r != null) when { tab.readerState.active -> r.showControls(); tab.readerState.readerable -> r.showReaderView(tab); else -> ui.browser.note(L("이 페이지는 읽기 모드로 볼 수 없어요")) }
    },
    Tool("speak", L("소리내어 읽기"), Ic.speak, on = { ui, _, t -> ui.core.voice.now.value?.tab == t?.id && t != null }) { ui, id, _ -> if (ui.core.voice.now.value != null) ui.core.voice.stop() else ui.core.voice.start(id) },
    Tool("videos", L("동영상"), Ic.film) { ui, _, _ -> ui.sheet = Sheet.Films },
    Tool("images", L("이미지 모아 보기"), Ic.photos) { ui, _, _ -> ui.work { val all = ui.core.page.pictures(); if (all.isEmpty()) ui.browser.note(L("큰 이미지가 없어요")) else ui.show(Screen.Images(all)) } },
    Tool("split", L("분할"), Ic.split, on = { ui, _, t -> t != null && ui.browser.lib.splitWith(t.id) != null }) { ui, id, _ -> if (ui.browser.lib[id] == null) ui.browser.note(L("비밀 탭은 나눠 볼 수 없어요")) else ui.sheet = if (ui.browser.lib.splitWith(id) != null) Sheet.SplitMenu(id) else Sheet.SplitWith(id) },
    Tool("pin", L("탭 고정"), Ic.pin, on = { ui, _, t -> t != null && ui.browser.lib[t.id]?.let { !it.normal } == true }) { ui, id, _ ->
        val b = ui.browser; val rec = b.lib[id]
        when {
            rec == null -> b.note(L("비밀 탭은 고정할 수 없어요"))
            rec.normal -> { b.pin(id); b.note(L("탭을 고정했어요")) }
            else -> ui.sheet = Sheet.TabMenu(id)
        }
    },
    Tool("essential", L("에센셜"), Ic.star, on = { ui, _, t -> t != null && ui.browser.lib[t.id]?.essential == true }) { ui, id, _ -> val rec = ui.browser.lib[id]; if (rec == null) ui.browser.note(L("비밀 탭은 넣을 수 없어요")) else if (rec.essential) ui.browser.pin(id) else { ui.browser.essential(id); ui.browser.note(L("에센셜에 추가했어요")) } },
    Tool("boost", L("부스트"), Ic.brush, on = { _, l, t -> l.boosts[host(t?.content?.url.orEmpty())]?.on == true }) { ui, id, _ -> ui.site(id)?.let { ui.sheet = Sheet.Boost(it) } },
    Tool("desktop", L("PC 버전"), Ic.desktop, on = { _, _, t -> t?.content?.desktopMode == true }) { ui, id, _ -> ui.browser.live(id)?.let { ui.core.sessions.requestDesktopSite(!it.content.desktopMode, id) } },
    Tool("dark", L("어두운 페이지"), Ic.moon, false, on = { ui, _, t -> host(t?.content?.url.orEmpty()).let { if (it.isEmpty()) ui.browser.local.value.night.on else ui.core.boosts.dark(it) } }) { ui, _, _ -> ui.sheet = Sheet.Night },
    Tool("size", L("크기와 글꼴"), Ic.size, false) { ui, _, _ -> ui.sheet = Sheet.Size },
    Tool("filter", L("화면 필터"), Ic.drop, false, on = { _, l, _ -> l.mine.filter > 0 || l.mine.warm }) { ui, _, _ -> ui.sheet = Sheet.Filter },
    Tool("awake", L("화면 켜 두기"), Ic.sun, false, on = { ui, _, _ -> ui.awake }) { ui, _, a -> a.awake(!ui.awake); ui.browser.note(if (ui.awake) L("화면이 저절로 꺼지지 않아요") else L("원래대로 화면이 꺼져요")) },
    Tool("clean", L("화면 꽉 채우기"), Ic.expand, false, on = { _, l, _ -> l.mine.clean }) { ui, _, _ -> ui.browser.set { it.copy(mine = it.mine.copy(clean = !it.mine.clean)) } },
    Tool("capture", L("전체 캡처"), Ic.capture) { ui, id, a -> a.capture(id) },
    Tool("pdf", L("PDF로 저장"), Ic.file) { ui, id, _ -> ui.core.sessions.saveToPdf(id) },
    Tool("keep", L("페이지 저장"), Ic.save) { ui, id, _ -> ui.work {
        val c = ui.browser.live(id)?.content ?: return@work; ui.browser.note(L("페이지를 저장하고 있어요"))
        val html = ui.core.page.whole()
        if (html == null) ui.browser.note(L("이 페이지는 저장할 수 없어요")) else runCatching { ui.core.shelf.save(ui.core.shelf.clean(c.title.ifBlank { host(c.url) }) + ".html", "text/html", c.url, c.private) { it.write(html.toByteArray()) } }
            .onSuccess { ui.browser.note(L("저장했어요. 다운로드 목록에서 인터넷 없이 볼 수 있어요")) }.onFailure { ui.browser.note(L("저장하지 못했어요")) }
    } },
    Tool("print", L("인쇄"), Ic.print) { ui, id, _ -> ui.core.sessions.printContent(id) },
    Tool("memo", L("메모"), Ic.memo, false) { ui, _, _ -> ui.sheet = Sheet.Memos },
    Tool("address", L("내 주소 넣기"), Ic.house) { ui, _, _ -> ui.work {
        val all = ui.core.wallet.addresses(); fun put(a: mozilla.components.concept.storage.Address) = ui.work { if (ui.core.page.address(a, true) == 0) ui.browser.note(L("주소를 넣을 칸을 찾지 못했어요")) }
        when (all.size) { 0 -> ui.show(Screen.Place(null)); 1 -> put(all[0]); else -> ui.sheet = Sheet.Pick(L("어느 주소를 넣을까요?"), all.map { a -> Choice(listOf(a.name, a.streetAddress.lineSequence().first()).filter { it.isNotBlank() }.joinToString(" · "), Ic.house) { put(a) } }) } } },
    Tool("sweep", L("가리는 창 치우기"), Ic.sweep) { ui, id, _ -> ui.work { val n = ui.core.page.sweep(); if (n == 0) ui.browser.note(L("가리는 창이 없어요")) else ui.browser.notes.tryEmit(com.timmnery.enso.Note(L("{0}개를 치웠어요", n), { ui.core.sessions.reload(id) }, L("되돌리기"))) } },
    Tool("top", L("맨 위로"), Ic.top) { ui, _, _ -> ui.core.page.tell("scroll", "to" to "top") },
    Tool("bottom", L("맨 아래로"), Ic.bottom) { ui, _, _ -> ui.core.page.tell("scroll", "to" to "bottom") },
    Tool("addons", L("확장 프로그램"), Ic.puzzle, false) { ui, _, _ -> ui.sheet = Sheet.Extras },
    Tool("site", L("사이트 정보"), Ic.shield) { ui, id, _ -> ui.sheet = Sheet.Site(id) },
    Tool("script", L("자바스크립트 끄기"), Ic.code, on = { _, l, t -> l.blocks[host(t?.content?.url.orEmpty())]?.js == true }) { ui, id, _ -> ui.site(id)?.let { ui.block(id, it) { b -> b.copy(js = !b.js) } } },
    Tool("noimage", L("이미지 끄기"), Ic.image, on = { _, l, t -> l.blocks[host(t?.content?.url.orEmpty())]?.img == true }) { ui, id, _ -> ui.site(id)?.let { ui.block(id, it) { b -> b.copy(img = !b.img) } } },
    Tool("low", L("한 손 모드"), Ic.hand, on = { ui, _, _ -> ui.low }) { ui, _, _ -> ui.low = !ui.low },
    Tool("open", L("파일 열기"), Ic.folder, false) { _, _, a -> a.pick() },
    Tool("scan", L("QR 스캔"), Ic.qr, false) { ui, _, _ -> ui.show(Screen.Scan) },
    Tool("voice", L("음성 검색"), Ic.mic, false) { ui, _, a -> a.listen { ui.browser.go(it, newTab = ui.browser.current == null) } },
    Tool("out", L("다른 앱으로 열기"), Ic.out) { ui, id, a -> ui.browser.live(id)?.content?.url?.let(a::elsewhere) },
    Tool("shortcut", L("홈 화면에 추가"), Ic.home) { ui, id, a -> a.shortcut(id) },
    Tool("source", L("페이지 소스"), Ic.code) { ui, id, _ -> ui.browser.live(id)?.content?.url?.takeIf { it.startsWith("http") }?.let { ui.browser.glance("view-source:$it", ui.browser.live(id)) } },
    Tool("theme", L("테마 편집"), Ic.brush, false) { ui, _, _ -> ui.sheet = Sheet.Theme(ui.browser.space) },
    Tool("sync", L("동기화"), Ic.sync, false) { ui, _, _ -> ui.show(Screen.Connect) },
    Tool("settings", L("설정"), Ic.gear, false) { ui, _, _ -> ui.show(Screen.Settings) },
)
val BY_ID = TOOLS.associateBy { it.id }

/** 사이트 하나의 자바스크립트나 이미지를 끄고 켜요. */
fun Ui.block(tab: String, site: String, change: (Block) -> Block) {
    browser.set { l -> val now = change(l.blocks[site] ?: Block()); l.copy(blocks = if (now == Block()) l.blocks - site else l.blocks + (site to now)) }
    work { kotlinx.coroutines.delay(150); core.sessions.reload(tab) }
}

/** 이 도구를 지금 쓸 수 있는지. */
@Composable
fun usable(tool: Tool, tab: String?) = watch(tab, tool.id) { s -> val t = tab?.let(s::findTab); when { !tool.page -> true; t == null -> false; tool.id == "back" -> t.content.canGoBack; tool.id == "forward" -> t.content.canGoForward; else -> true } }

@Composable
private fun lit(tool: Tool, tab: String?): Boolean {
    val ui = LocalUi.current; val local by ui.browser.local.collectAsState(); val t = watch(tab, tool.id) { s -> tab?.let(s::findTab)?.copy(lastAccess = 0) }
    library(); if (tool.id == "speak") ui.core.voice.now.collectAsState().value
    if (tool.id == "bookmark" || tool.id == "scrap") { val url = t?.content?.url; return produceState(false, url, ui.sheet) { value = url != null && ui.core.scraps.split(url).let { if (tool.id == "scrap") it.first else it.second }.isNotEmpty() }.value }
    return tool.on(ui, local, t)
}

/** 하단 바의 버튼 하나. 길게 누르면 따로 정해 둔 일을 해요. */
@OptIn(ExperimentalFoundationApi::class)
/** 이 탭에서 지나온 페이지들. 고르면 그 페이지로 바로 가요. */
fun Ui.trail(id: String?) {
    val h = browser.live(id ?: return)?.content?.history ?: return; if (h.items.size < 2) return
    sheet = Sheet.Pick(L("지나온 페이지"), h.items.withIndex().reversed().take(30).map { (i, p) -> Choice(p.title.ifBlank { p.uri.short() }, on = i == h.currentIndex) { core.sessions.goToHistoryIndex.invoke(i, id) } })
}

@Composable
fun ToolButton(id: String, tab: String?, box: Dp = 44.dp, size: Dp = 22.dp) {
    val ui = LocalUi.current; val ink = LocalInk.current; val activity = LocalActivity.current; val tool = BY_ID[id] ?: return; if (id == "sidebar" && !ui.wide) return
    val held = LocalMine.current.holds[id]?.let(BY_ID::get); val ok = usable(tool, tab); val on = lit(tool, tab)
    fun go(t: Tool) { if (t.page && tab == null) return; t.run(ui, tab.orEmpty(), activity) }
    if (id == "reload" && watch(tab) { it.tab(tab)?.content?.loading == true }) { IconButton(Ic.close, L("불러오기 멈추기"), ink.text, box = box, size = size) { tab?.let { ui.core.sessions.stopLoading(it) } }; return }
    Box(Modifier.size(box).clip(CircleShape).combinedClickable(remember { MutableInteractionSource() }, ripple(color = ink.text), enabled = ok || held != null, onClickLabel = tool.name, onLongClick = held?.let { { go(it) } } ?: if (id == "back" || id == "forward") ({ ui.trail(tab) }) else null) { if (ok) go(tool) }, Alignment.Center) {
        if (id == "list") SpaceMark(ui.drawer) else Icon(tool.glyph, when { !ok -> ink.text.copy(alpha = .28f); on -> ink.accent; else -> ink.text }, size, tool.name)
    }
}

/** 아이콘과 이름이 위아래로 놓인 칸. 메뉴와 고르기 화면에서 함께 써요. */
@Composable
fun Tile(glyph: Glyph, name: String, modifier: Modifier = Modifier, on: Boolean = false, faint: Boolean = false, badge: (@Composable BoxScope.() -> Unit)? = null, face: (@Composable () -> Unit)? = null) {
    val ink = LocalInk.current; val color = ink.cardText.copy(alpha = if (faint) .3f else 1f)
    Column(modifier.height(TILE).padding(start = 2.dp, end = 2.dp, top = if (Lang.en) 6.dp else 0.dp), if (Lang.en) Arrangement.Top else Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).background(if (on) ink.accentOnCard else ink.cardSoft.copy(alpha = if (faint) .03f else .06f), RoundedCornerShape(15.dp)), Alignment.Center) {
            if (face != null) face() else Icon(glyph, if (!on) color else if (ink.accentOnCard.lum() > .55f) androidx.compose.ui.graphics.Color(0xFF1A1A1A) else androidx.compose.ui.graphics.Color.White, 22.dp)
            badge?.invoke(this)
        }
        Spacer(Modifier.height(6.dp))
        Label(name, color.copy(alpha = color.alpha * .86f), size = 11.5.sp, lines = if (Lang.en) 2 else 1, align = TextAlign.Center)
    }
}
/** 영어 이름은 길어서 두 줄까지 보여요. */
val TILE = if (Lang.en) 94.dp else 84.dp

/** 한 줄에 놓을 칸 수. */
@Composable fun columns(): Int = if (LocalUi.current.wide) 6 else 4

/** 아래에서 올라오는 격자 메뉴. 많으면 옆으로 넘겨요. */
@Composable
fun ColumnScope.PageMenu() {
    val ui = LocalUi.current; val ink = LocalInk.current; val activity = LocalActivity.current; val id = currentId(); val mine = LocalMine.current
    val across = columns(); val down = ((LocalConfiguration.current.screenHeightDp - 150) / TILE.value).toInt().coerceIn(1, 3)
    val pages = mine.menu.filter { ui.wide || it != "sidebar" }.mapNotNull(BY_ID::get).chunked(across * down); val at = rememberPagerState { pages.size.coerceAtLeast(1) }
    val rows = ((pages.maxOfOrNull { it.size } ?: 1) + across - 1) / across
    HorizontalPager(at, Modifier.fillMaxWidth().padding(top = 12.dp).height(TILE * rows)) { p ->
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
            pages.getOrNull(p).orEmpty().chunked(across).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { t ->
                        val ok = usable(t, id)
                        Tile(t.glyph, t.name, Modifier.weight(1f).tap(ink.cardText, RoundedCornerShape(16.dp), ok, t.name) { ui.sheet = null; t.run(ui, id.orEmpty(), activity) }, on = ok && lit(t, id), faint = !ok)
                    }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Ic.gear, L("설정"), ink.cardFaint, size = 20.dp) { ui.show(Screen.Settings) }
        Dots(pages.size, at.currentPage, Modifier.weight(1f))
        IconButton(Ic.edit, L("메뉴 편집"), ink.cardFaint, size = 19.dp) { ui.show(Screen.Menu) }
    }
}

@Composable
fun Dots(n: Int, at: Int, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    Row(modifier, Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { if (n > 1) repeat(n) { Box(Modifier.size(if (it == at) 7.dp else 6.dp).background(ink.cardText.copy(alpha = if (it == at) .75f else .2f), CircleShape)) } }
}

/** 도구 하나를 그림으로 고르기. */
@Composable
fun ColumnScope.ToolPicker(s: Sheet.Tools) {
    val ui = LocalUi.current; val ink = LocalInk.current
    CardTitle(s.title)
    LazyVerticalGrid(GridCells.Fixed(columns()), Modifier.weight(1f, fill = false).heightIn(max = 440.dp), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 14.dp)) {
        if (s.none) item { Tile(Ic.close, L("없음"), Modifier.tap(ink.cardText, RoundedCornerShape(16.dp)) { ui.sheet = null; s.done(null) }, on = s.now == null) }
        items(TOOLS.filter { it.id != s.except }, key = { it.id }) { t -> Tile(t.glyph, t.name, Modifier.tap(ink.cardText, RoundedCornerShape(16.dp), label = t.name) { ui.sheet = null; s.done(t.id) }, on = t.id == s.now) }
    }
}
