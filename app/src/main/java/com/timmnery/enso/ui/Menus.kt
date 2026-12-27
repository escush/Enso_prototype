package com.timmnery.enso.ui

import com.timmnery.enso.L
import com.timmnery.enso.Lang
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Boost
import com.timmnery.enso.Told
import com.timmnery.enso.Zen
import com.timmnery.enso.get
import com.timmnery.enso.core.*
import com.timmnery.enso.host
import com.timmnery.enso.short
import kotlinx.coroutines.launch
import mozilla.components.feature.readerview.ReaderViewFeature
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.concept.engine.HitResult

/** 떠 있는 카드를 그려요. 닫히는 동안에도 내용이 남아 있어야 자연스러워서 마지막 것을 기억해요. */
@Composable
fun Sheets(wide: Boolean) {
    val ui = LocalUi.current; val now = ui.sheet
    val ask by ui.browser.ask.collectAsState()
    var last by remember { mutableStateOf<Sheet?>(null) }
    if (now != null) last = now
    val s = last
    if (now is Sheet.Find) { FindBar(); return }
    val close = { val c = ui.sheet; ui.sheet = null; if (c is Sheet.Download) c.no(); if (c is Sheet.Permission) c.done(false) }
    Card(now != null, close, wide, top = s is Sheet.Command, width = when (s) { is Sheet.Command -> 620.dp; is Sheet.TabMenu, is Sheet.SplitMenu, is Sheet.FolderMenu, is Sheet.SpaceMenu, is Sheet.New, is Sheet.Link, is Sheet.Pick -> 340.dp; is Sheet.PageMenu, is Sheet.Tools, is Sheet.Extras -> 520.dp; else -> 420.dp }, low = s is Sheet.PageMenu) {
        when (s) {
            is Sheet.Command -> CommandCard(s, wide)
            is Sheet.TabMenu -> TabMenu(s.id)
            is Sheet.FolderMenu -> FolderMenu(s.id)
            is Sheet.SpaceMenu -> SpaceMenu(s.id)
            is Sheet.SpaceEdit -> SpaceEdit(s.id)
            is Sheet.Theme -> ThemeEditor(s.id)
            is Sheet.Pick -> Menu(s.title) { s.items.forEach { c -> MenuRow(c.label, c.glyph, on = c.on, lead = c.rec?.let { r -> { if (r.isTab) RecIcon(r, 19.dp) else if (r.kind == Kind.CONTAINER) BoxIcon(r, 20.dp) else SpaceIcon(r.str("icon"), LocalInk.current.cardText, 19.dp, if (r.kind == Kind.FOLDER) Ic.folder else null) } }) { ui.sheet = null; c.run() } } }
            is Sheet.Ask -> AskCard(s)
            is Sheet.Confirm -> { CardTitle(s.title, s.body); Buttons(L("취소"), s.ok, danger = s.danger, no = { ui.sheet = null }) { ui.sheet = null; s.done() } }
            is Sheet.Boost -> BoostCard(s.site)
            is Sheet.Link -> if (ui.solo != null) Held(s) else LinkMenu(s)
            is Sheet.Download -> DownloadCard(s)
            is Sheet.Permission -> { CardTitle(L("‘{0}’을 추가할까요?", s.name), L("이 확장이 할 수 있는 일:\n") + s.items.take(8).joinToString("\n") { "· " + permission(it) }); Buttons(L("취소"), L("추가"), no = { ui.sheet = null; s.done(false) }) { ui.sheet = null; s.done(true) } }
            is Sheet.SplitWith -> SplitCard(s.id)
            is Sheet.SplitMenu -> SplitMenu(s.id)
            is Sheet.Move -> MoveCard(s.id)
            is Sheet.Feed -> FeedCard(s.folder)
            Sheet.PageMenu -> PageMenu()
            Sheet.New -> NewMenu()
            Sheet.Reader -> ReaderCard()
            Sheet.Wipe -> WipeCard()
            Sheet.Finder -> FinderCard()
            Sheet.Translate -> TranslateCard()
            is Sheet.Words -> WordsCard(s)
            is Sheet.Install -> InstallCard(s.tab)
            Sheet.Dress -> DressCard()
            Sheet.Films -> FilmsCard()
            is Sheet.Tv -> TvCard(s.film)
            Sheet.Memos -> MemoCard()
            Sheet.Filter -> FilterCard()
            Sheet.Size -> SizeCard()
            Sheet.Night -> NightCard()
            Sheet.Extras -> ExtrasCard()
            is Sheet.Popup -> PopupCard(s.ext)
            is Sheet.Tools -> ToolPicker(s)
            is Sheet.Key -> KeyCard(s.id)
            is Sheet.Box -> BoxCard(s.id)
            is Sheet.Engine -> EngineCard(s.id)
            Sheet.Vault -> VaultCard()
            is Sheet.Site -> SiteCard(s.id)
            Sheet.Find, null -> Unit
        }
    }
    Card(ask != null, { ui.browser.ask.value = null }, wide) {
        val a = remember { ask } ?: ask ?: return@Card
        CardTitle(if (a.name != null) L("‘{0}’ 앱으로 열까요?", a.name) else L("다른 앱으로 열까요?"))
        Buttons(L("여기서 볼게요"), L("앱 열기"), no = { ui.browser.ask.value = null; a.fallback?.invoke() }) { ui.browser.ask.value = null; a.open() }
    }
}

private fun permission(id: String) = when {
    id == "<all_urls>" || id.startsWith("*://*/") || id.startsWith("http://*/") || id.startsWith("https://*/") -> L("모든 웹사이트의 내용을 읽고 바꾸기")
    "://" in id -> L("{0} 읽고 바꾸기", host(id.replace("*://", "https://").replace("*.", "")))
    id == "tabs" -> L("열린 탭 보기"); id == "history" -> L("방문 기록 보기"); id == "downloads" -> L("파일 다운로드"); id == "webNavigation" -> L("페이지 이동 보기")
    id == "privacy" -> L("개인정보 설정 바꾸기"); id == "notifications" -> L("알림 보내기"); id == "clipboardRead" -> L("복사한 내용 읽기"); id == "clipboardWrite" -> L("클립보드에 쓰기")
    else -> id
}

@Composable
fun Buttons(cancel: String, ok: String, danger: Boolean = false, enabled: Boolean = true, no: () -> Unit, yesClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp), Arrangement.spacedBy(10.dp)) {
        Button(cancel, Modifier.weight(1f), strong = false, onClick = no)
        Button(ok, Modifier.weight(1f), danger = danger, enabled = enabled, onClick = yesClick)
    }
}

@Composable
fun ColumnScope.Menu(title: String, sub: String? = null, lead: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    CardTitle(title, sub, lead)
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 10.dp), content = content)
}

@Composable
fun Field(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, hint: String, modifier: Modifier = Modifier, focus: FocusRequester? = null, keyboard: KeyboardOptions = KeyboardOptions.Default, done: () -> Unit = {}) {
    val ink = LocalInk.current
    Box(modifier.fillMaxWidth().height(50.dp).background(ink.cardSoft, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp), Alignment.CenterStart) {
        if (value.text.isEmpty()) Label(hint, ink.cardFaint)
        BasicTextField(value, onChange, Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier), textStyle = TextStyle(color = ink.cardText, fontSize = 15.sp), singleLine = true,
            cursorBrush = SolidColor(ink.accentOnCard), keyboardOptions = keyboard.copy(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }))
    }
}

@Composable
private fun ColumnScope.AskCard(s: Sheet.Ask) {
    val ui = LocalUi.current; val focus = remember { FocusRequester() }
    var text by remember(s) { mutableStateOf(TextFieldValue(s.value, TextRange(0, s.value.length))) }
    LaunchedEffect(s) { focus.requestFocus() }
    val done = { ui.sheet = null; s.done(text.text.trim()) }
    CardTitle(s.title); Field(text, { text = it }, s.hint, Modifier.padding(horizontal = 18.dp), focus, done = done)
    Buttons(L("취소"), s.ok, no = { ui.sheet = null }, yesClick = done)
}

// ---- 탭 ----

@Composable
private fun ColumnScope.TabMenu(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val rec = lib[id] ?: return; val context = LocalContext.current
    val live = watch(id) { it.tab(id) != null }; val current = b.current?.id == id; val url = b.live(id)?.content?.url ?: rec.str("url").orEmpty()
    val inSplit = lib.splitWith(id)
    fun act(f: () -> Unit): () -> Unit = { ui.sheet = null; f() }
    Menu(b.title(rec), host(url), { RecIcon(rec, 24.dp) }) {
        if (ui.core.heard.can(rec)) NewsPart(rec)
        if (b.moved(id)) {
            MenuRow(L("고정된 탭 초기화"), Ic.home, onClick = act { b.reset(id) })
            MenuRow(L("고정 URL을 현재 URL로 변경"), Ic.pin, onClick = act { b.repin(id) })
        }
        if (rec.normal) MenuRow(L("탭 고정"), Ic.pin, onClick = act { b.pin(id) }) else if (!rec.essential) MenuRow(L("탭 고정 해제"), Ic.pin, onClick = act { b.unpin(id) })
        if (rec.essential) MenuRow(L("에센셜에서 제거하기"), Ic.star, onClick = act { b.edit { it.move(id, Place(b.space), true) } }) else if (lib[lib.spaceOf(id)]?.mobile != true) MenuRow(L("에센셜에 추가"), Ic.star, onClick = act { b.essential(id) })
        Gap()
        if (inSplit != null) MenuRow(L("분할 탭에서 탭 분리"), Ic.split, onClick = act { b.edit { it.leaveSplit(id) } })
        else if (!rec.essential) { val cur = b.current?.id; if (cur != null && cur != id && lib[cur] != null) MenuRow(L("지금 탭과 나눠 보기"), Ic.split, onClick = act { b.split(cur, id, "vsep"); ui.picked() }) else MenuRow(L("새 분할"), Ic.split) { ui.sheet = Sheet.SplitWith(id) } }
        if (!rec.essential) MenuRow(L("폴더로 옮기기"), Ic.folder) { ui.sheet = Sheet.Move(id) }
        if (!rec.essential && lib.spaces.size > 1) MenuRow(L("스페이스 변경..."), Ic.route) { ui.sheet = spaces(ui, lib, lib.spaceOf(id)) { b.moveTo(id, it) } }
        if (!rec.normal) MenuRow(L("라벨 편집..."), Ic.edit) { ui.sheet = Sheet.Ask(L("라벨 편집"), rec.str("staticLabel").orEmpty(), rec.str("title").orEmpty()) { t -> b.edit { it.edit(id, "staticLabel" to t.ifBlank { null }.json()) } } }
        Gap()
        MenuRow(L("탭 복제"), Ic.twin, onClick = act { b.duplicate(id); ui.picked() })
        if (lib.containers.isNotEmpty() && url.startsWith("http")) MenuRow(L("다른 컨테이너에서 다시 열기"), Ic.boxes) { ui.sheet = boxes(ui, rec.str("containerGuid")) { b.rebox(id, it); ui.picked() } }
        MenuRow(L("링크 복사"), Ic.copy, onClick = act { copy(ui, url) })
        MenuRow(L("공유"), Ic.share, onClick = act { share(context, url, b.title(rec)) })
        // 고정한 탭과 에센셜은 닫아도 목록에 남아요. 다시 누르면 고정한 주소부터 열려요.
        MenuRow(L("탭 닫기"), Ic.close, onClick = act { if (rec.normal || live) { if (inSplit != null && b.current?.id in inSplit.list("tabs")) b.closePane(id) else b.close(id) }; if (!rec.normal && "unload" in b.local.value[Zen.closeKey]) b.note(if (live) L("탭을 닫았어요. 목록에는 그대로 있어요") else L("이미 닫힌 탭이에요")) })
        if (!rec.normal) {
            Gap()
            MenuRow(L("목록에서 삭제"), Ic.trash, danger = true) { ui.sheet = Sheet.Confirm(L("이 탭을 목록에서 지울까요?"), L("PC와 동기화하고 있으면 PC에서도 지워져요"), L("삭제")) { b.delete(id) } }
        }
    }
}

/** 고정한 메일, 노션, 피그마 탭의 새 소식. 누르면 그 탭에서 열려요. */
@Composable
private fun NewsPart(rec: Rec) {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current
    val now by produceState(ui.core.heard.seen(rec), rec.id) { value = ui.core.heard.news(rec) }
    @Composable fun Say(text: String) = Label(text, ink.cardFaint, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), size = 13.sp, lines = 2)
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).background(ink.cardSoft, RoundedCornerShape(16.dp)).padding(vertical = 4.dp)) {
        when (val n = now) {
            Told.Busy -> Say(L("새 소식을 보는 중이에요"))
            Told.Out -> Say(L("이 탭에서 로그인하면 여기에 새 소식이 나와요"))
            Told.Failed -> Say(L("새 소식을 받지 못했어요. 탭을 한 번 연 다음 다시 봐 주세요"))
            is Told.All -> {
                if (n.items.isEmpty()) Say(L("새 소식이 없어요"))
                n.items.take(4).forEach { x -> Row(Modifier.fillMaxWidth().tap(ink.cardText, RoundedCornerShape(12.dp)) { ui.sheet = null; ui.drawer = false; val open = b.live(rec.id) != null; b.select(rec.id); ui.core.scope.launch { if (!open) kotlinx.coroutines.delay(400); ui.core.sessions.loadUrl(x.url, rec.id) }; ui.picked() }.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Label(x.title.ifBlank { L("제목 없음") }, ink.cardText, size = 14.sp); if (x.sub.length > 2) Label(x.sub, ink.cardFaint, size = 12.sp) }
                    if (x.at > 0) Label(ago(x.at), ink.cardFaint, Modifier.padding(start = 10.dp), size = 12.sp)
                } }
            }
        }
    }
    Gap()
}

private fun ago(at: Long): String = ((System.currentTimeMillis() - at) / 60_000).let { m -> when { m < 1 -> L("방금"); m < 60 -> L("{0}분", m); m < 1440 -> L("{0}시간", m / 60); else -> L("{0}일", m / 1440) } }

fun spaces(ui: Ui, lib: Library, except: String?, pick: (String) -> Unit) = Sheet.Pick(L("스페이스 변경"), lib.spaces.filter { it.id != except }.map { s -> Choice(s.str("name").orEmpty(), rec = s) { pick(s.id) } })

@Composable
private fun ColumnScope.MoveCard(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val rec = lib[id] ?: return
    val space = lib.spaceOf(id) ?: b.space
    fun all(nodes: List<Node>, depth: Int): List<Pair<Rec, Int>> = nodes.filterIsInstance<Node.Folder>().flatMap { listOf(it.rec to depth) + all(it.children, depth + 1) }
    val folders = all(lib.pinned(space), 0).filter { it.first.id != rec.folder && !ui.core.feeds.isLive(it.first) }
    Menu(L("폴더로 옮기기")) {
        MenuRow(L("새 폴더"), Ic.plus) { ui.sheet = Sheet.Ask(L("새 폴더"), "", L("폴더 이름")) { n -> b.newFolder(n, null, listOf(id)) } }
        folders.forEach { (f, d) -> Box(Modifier.padding(start = (d * 14).dp)) { MenuRow(f.str("name").orEmpty(), lead = { SpaceIcon(f.str("icon"), LocalInk.current.cardText, 19.dp, Ic.folder) }) { ui.sheet = null; b.toFolder(id, f.id) } } }
        if (rec.folder != null) MenuRow(L("폴더 밖으로 꺼내기"), Ic.back) { ui.sheet = null; b.edit { it.move(id, Place(space, before = rec.folder), true) } }
    }
}

/** 칸마다 부르는 이름. 화면에서 보이는 자리 그대로예요. */
private fun spots(n: Int, kind: String): List<String> = when {
    n == 2 -> if (kind == "hsep") listOf(L("위쪽"), L("아래쪽")) else listOf(L("왼쪽"), L("오른쪽"))
    kind == "grid" -> if (n == 3) listOf(L("왼쪽 위"), L("오른쪽"), L("왼쪽 아래")) else listOf(L("왼쪽 위"), L("오른쪽 위"), L("왼쪽 아래"), L("오른쪽 아래"))
    n == 3 -> if (kind == "hsep") listOf(L("위쪽"), L("가운데"), L("아래쪽")) else listOf(L("왼쪽"), L("가운데"), L("오른쪽"))
    else -> List(n) { L("{0}번째", it + 1) }
}

/** 나눠 본 칸 사이의 선을 누르면 나오는 메뉴. */
@Composable
private fun ColumnScope.SplitMenu(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val split = lib.splitWith(id) ?: return
    val tabs = split.list("tabs").mapNotNull { lib[it] }.filter { it.isTab }.take(Library.MAX_SPLIT)
    val kind = (split.str("gridType") ?: "vsep").let { if (it == "vsep" && ui.tall) "hsep" else it }
    fun act(f: () -> Unit): () -> Unit = { ui.sheet = null; f() }
    val looks = listOf("vsep" to L("좌우"), "hsep" to L("위아래"), "grid" to L("격자")).filterNot { (k, _) -> k == "vsep" && ui.tall || k == "grid" && tabs.size == 2 }
    val shown = if (kind == "grid" && tabs.size == 2) "vsep" else kind
    Menu(L("분할 화면")) {
        if (looks.size > 1) Looks(looks, shown, Modifier.padding(bottom = 6.dp), wide = true, draw = { v, k -> panes(k, v) }) { g -> b.edit { it.edit(split.id, "gridType" to g.json()) } }
        MenuRow(L("분할 끝내기"), Ic.expand, onClick = act { b.edit { it.endSplit(id) } })
        spots(tabs.size, shown).zip(tabs).forEach { (spot, t) -> MenuRow(L("{0} 닫기 · {1}", spot, b.title(t)), lead = { RecIcon(t, 19.dp) }, onClick = act { b.closePane(t.id) }) }
        if (tabs.size == 2) {
            val to = b.local.collectAsState().value.aside[split.id].orEmpty(); val down = kind == "hsep"
            Label(L("누른 링크를 여는 곳"), LocalInk.current.cardFaint, Modifier.padding(start = 14.dp, top = 12.dp, bottom = 8.dp), size = 13.sp)
            Row(Modifier.padding(start = 12.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
                Chips(listOf("" to L("누른 칸"), tabs[1].id to if (down) L("아래 칸") else L("오른쪽 칸"), tabs[0].id to if (down) L("위 칸") else L("왼쪽 칸")), to.takeIf { t -> tabs.any { it.id == t } }.orEmpty()) { b.aside(id, it) }
            }
        }
        Gap()
        if (tabs.size == 2) MenuRow(L("자리 바꾸기"), Ic.swap, onClick = act { b.edit { it.swapSplit(id) } })
        if (ui.ratios[split.id].let { it != null && it != androidx.compose.ui.geometry.Offset(.5f, .5f) }) MenuRow(L("크기 똑같이"), Ic.even, onClick = act { ui.ratios.remove(split.id) })
        if (tabs.size < Library.MAX_SPLIT) MenuRow(L("탭 더하기"), Ic.plus) { ui.sheet = Sheet.SplitWith(id) }
    }
}

@Composable
private fun ColumnScope.SplitCard(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val ink = LocalInk.current
    val space = lib.spaceOf(id) ?: b.space; val mine = lib.splitWith(id)?.list("tabs").orEmpty() + id
    var grid by remember { mutableStateOf(lib.splitWith(id)?.str("gridType") ?: "vsep") }
    val tabs = ((lib.open(space) + lib.pinned(space)).flatMap(b::tabsIn) + b.essentials(space)).filter { it.id !in mine }
    val now = lib.splitWith(id)
    CardTitle(if (now == null) L("함께 볼 탭") else L("분할"))
    Looks(listOf("vsep" to L("좌우"), "hsep" to L("위아래"), "grid" to L("격자")), grid, Modifier.padding(vertical = 4.dp), wide = true, draw = { v, k -> panes(k, v) }) { g -> grid = g; if (now != null) b.edit { it.edit(now.id, "gridType" to g.json()) } }
    if (now != null) MenuRow(L("이 탭을 분할에서 빼기"), Ic.close) { ui.sheet = null; b.edit { it.leaveSplit(id) } }
    if (now != null && mine.size >= Library.MAX_SPLIT) return
    LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
        items(tabs, key = { it.id }) { t -> MenuRow(b.title(t), lead = { RecIcon(t, 19.dp) }) { ui.sheet = null; ui.drawer = false; b.split(id, t.id, grid) } }
        if (tabs.isEmpty()) item { Label(L("이 스페이스에 다른 탭이 없어요"), ink.cardFaint, Modifier.padding(16.dp)) }
    }
}

@Composable
fun <T> RowScope.Chips(all: List<Pair<T, String>>, on: T, pick: (T) -> Unit) {
    val ink = LocalInk.current
    all.forEach { (k, name) ->
        val s = k == on
        Box(Modifier.height(36.dp).background(if (s) ink.accentOnCard else ink.cardSoft, CircleShape).tap(ink.cardText, CircleShape) { pick(k) }.padding(horizontal = 15.dp), Alignment.Center) { Label(name, if (!s) ink.cardText else if (ink.accentOnCard.lum() > .55f) Color(0xFF1A1A1A) else Color.White, size = 14.sp) }
    }
}

// ---- 폴더 ----

@Composable
private fun ColumnScope.FolderMenu(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val f = lib[id] ?: return; val live = ui.core.feeds.isLive(f)
    val name = f.str("name").orEmpty()
    fun act(run: () -> Unit): () -> Unit = { ui.sheet = null; run() }
    Menu(name, if (live) ui.core.feeds.config(f)?.url?.short() ?: L("라이브 폴더") else null, { SpaceIcon(f.str("icon"), LocalInk.current.cardText, 24.dp, if (live) Ic.rss else Ic.folder) }) {
        if (live) {
            if (ui.core.feeds.config(f) != null) { MenuRow(L("지금 새로고침"), Ic.reload, onClick = act { ui.core.scope.launch { ui.core.feeds.refresh(true, id) } }); MenuRow(L("라이브 폴더 설정"), Ic.gear) { ui.sheet = Sheet.Feed(id) } }
            else Label(L("이 종류의 라이브 폴더는 PC 젠에서만 새 항목을 가져와요."), LocalInk.current.cardFaint, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), size = 13.sp, lines = 3)
        }
        MenuRow(L("폴더 이름 변경"), Ic.edit) { ui.sheet = Sheet.Ask(L("폴더 이름 변경"), name, L("폴더 이름")) { t -> if (t.isNotBlank()) b.edit { it.edit(id, "name" to t.json()) } } }
        MenuRow(L("폴더 아이콘 변경"), Ic.star) { ui.sheet = Sheet.SpaceEdit(id) }
        if (!live) MenuRow(L("새 서브폴더"), Ic.folder) { ui.sheet = Sheet.Ask(L("새 서브폴더"), "", L("폴더 이름")) { t -> b.newFolder(t, id) } }
        MenuRow(L("모든 탭 언로드"), Ic.moon, onClick = act { lib.inFolder(id).flatMap(b::tabsIn).filter { b.live(it.id) != null }.forEach { b.away(it.id) } })
        Gap()
        if (lib.spaces.size > 1) MenuRow(L("스페이스 변경..."), Ic.route) { ui.sheet = spaces(ui, lib, lib.spaceOf(id)) { b.moveTo(id, it) } }
        if (!live) { MenuRow(L("폴더를 스페이스로 변환"), Ic.expand, onClick = act { b.folderToSpace(id) }); MenuRow(L("폴더 해제"), Ic.minus, onClick = act { b.deleteFolder(id, keep = true) }) }
        MenuRow(L("폴더 삭제"), Ic.trash, danger = true, onClick = act { b.deleteFolder(id, keep = false) })
    }
}

/** 주소를 몰라도 바로 넣을 수 있는 뉴스. 구글 뉴스가 내보내는 RSS예요. */
private val NEWS = listOf("" to L("주요 뉴스"), "NATION" to L("국내"), "WORLD" to L("세계"), "BUSINESS" to L("경제"), "TECHNOLOGY" to L("기술"), "ENTERTAINMENT" to L("연예"), "SPORTS" to L("스포츠"))
    .map { (t, n) -> "https://news.google.com/rss${if (t.isEmpty()) "" else "/headlines/section/topic/$t"}?${if (Lang.en) "hl=en-US&gl=US&ceid=US:en" else "hl=ko&gl=KR&ceid=KR:ko"}" to n }

@Composable
private fun ColumnScope.FeedCard(folder: String?) {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val rec = folder?.let(b.lib::get); val c = rec?.let(ui.core.feeds::config)
    var url by remember { mutableStateOf(TextFieldValue(c?.url.orEmpty())) }; var name by remember { mutableStateOf(TextFieldValue(rec?.str("name").orEmpty())) }
    var max by remember { mutableIntStateOf(c?.max ?: 10) }; val focus = remember { FocusRequester() }
    CardTitle(L("라이브 폴더"), L("새 글이 폴더 안에 저절로 나타나요. PC 젠과 함께 맞춰져요"))
    Column(Modifier.padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp)) {
        if (folder == null) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chips(NEWS, url.text) { u -> url = TextFieldValue(u); name = TextFieldValue(NEWS.first { it.first == u }.second) } }
        Field(url, { url = it }, L("https:// 로 시작하는 RSS 주소"), focus = focus, keyboard = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri))
        if (folder == null) Field(name, { name = it }, L("폴더 이름"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Label(L("보여줄 글"), ink.cardFaint, size = 14.sp); Chips(listOf(5 to L("5개"), 10 to L("10개"), 25 to L("25개")), max) { max = it } }
    }
    val ok = url.text.trim().startsWith("http")
    Buttons(L("취소"), if (folder == null) L("만들기") else L("저장"), enabled = ok, no = { ui.sheet = null }) {
        ui.sheet = null
        val id = folder ?: ui.core.feeds.add(name.text.trim().ifBlank { host(url.text.trim()).ifBlank { L("라이브 폴더") } }, url.text.trim(), b.space)
        ui.core.feeds.change(id, url.text.trim(), max)
    }
}

// ---- 스페이스 ----

@Composable
private fun ColumnScope.SpaceMenu(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val s = lib[id] ?: return; val activity = LocalActivity.current
    val local by b.local.collectAsState(); val all = lib.spaces; val at = all.indexOfFirst { it.id == id }
    fun act(run: () -> Unit): () -> Unit = { ui.sheet = null; run() }
    Menu(s.str("name").orEmpty(), null, { SpaceIcon(s.str("icon"), LocalInk.current.cardText, 24.dp) }) {
        MenuRow(L("이름과 아이콘 변경"), Ic.edit) { ui.sheet = Sheet.SpaceEdit(id) }
        MenuRow(L("테마 편집"), Ic.brush) { b.goSpace(id); ui.sheet = Sheet.Theme(id) }
        MenuRow(L("새 폴더"), Ic.folder) { b.goSpace(id); ui.sheet = Sheet.Ask(L("새 폴더"), "", L("폴더 이름")) { n -> b.newFolder(n) } }
        Gap()
        if (id in local.locked) MenuRow(L("스페이스 잠금 풀기"), Ic.lock, onClick = act { activity.unlock { b.set { it.copy(locked = it.locked - id) } } })
        else MenuRow(L("스페이스 잠금"), Ic.lock, onClick = act { activity.unlock { b.set { it.copy(locked = it.locked + id) }; b.unlocked.value -= id } })
        MenuRow(L("스페이스 로드 해제"), Ic.moon, onClick = act { b.unload(id) })
        if (all.getOrNull(at - 1)?.mobile == s.mobile) MenuRow(L("왼쪽으로 옮기기"), Ic.back, onClick = act { b.edit { it.moveSpace(id, at - 1) } })
        if (all.getOrNull(at + 1)?.mobile == s.mobile) MenuRow(L("오른쪽으로 옮기기"), Ic.forward, onClick = act { b.edit { it.moveSpace(id, at + 1) } })
        if (all.size > 1) { Gap(); MenuRow(L("스페이스 삭제"), Ic.trash, danger = true) { ui.sheet = Sheet.Confirm(L("‘{0}’ 스페이스를 삭제할까요?", s.str("name")), L("안에 있는 탭과 폴더도 모두 지워지고, 동기화하는 다른 기기에서도 지워져요. 되돌릴 수 없어요."), L("삭제")) { b.deleteSpace(id) } } }
    }
}

private val EMOJI = "📱 💼 🏠 📚 🎮 🎵 🎬 ✈️ 🛒 💡 ❤️ ⭐ 🔥 🌿 🌊 🌙 ☀️ 🍀 🐱 🐶 ☕ 🍔 ⚽ 🎨 📷 💰 📈 🧪 🛠️ 🚀 🎓".split(" ")

/** 스페이스를 만들거나, 스페이스와 폴더의 이름과 아이콘을 바꿔요. */
@Composable
private fun ColumnScope.SpaceEdit(id: String?) {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val ink = LocalInk.current; val context = LocalContext.current
    val rec = lib[id]; val folder = rec?.kind == Kind.FOLDER
    var name by remember { mutableStateOf(TextFieldValue(rec?.str("name").orEmpty(), TextRange(rec?.str("name")?.length ?: 0))) }
    var icon by remember { mutableStateOf(rec?.str("icon")) }
    var box by remember { mutableStateOf(rec?.str("containerGuid")) }
    // 새로 만들 때만 고를 수 있어요. 처음에는 지금 보는 쪽이 골라져 있어요.
    var mobile by remember { mutableStateOf(lib[b.space]?.mobile == true) }
    val zen = remember { ZenIcons.load(context).keys.toList() }; val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (id == null) focus.requestFocus() }
    CardTitle(if (id == null) L("스페이스 만들기") else if (folder) L("폴더 편집") else L("스페이스 편집"))
    Field(name, { name = it }, if (folder) L("폴더 이름") else L("스페이스 이름"), Modifier.padding(horizontal = 18.dp), focus)
    if (id == null) Row(Modifier.padding(horizontal = 18.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chips(listOf(true to L("모바일 스페이스"), false to L("PC 젠 스페이스")), mobile) { mobile = it } }
    LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.weight(1f, fill = false).heightIn(max = 236.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
        items(listOf<String?>(null) + EMOJI + zen.map(ZenIcons::url)) { i ->
            val on = i == icon
            Box(Modifier.size(44.dp).background(if (on) ink.cardSoft else Color.Transparent, RoundedCornerShape(12.dp)).then(if (on) Modifier.border(1.5.dp, ink.accentOnCard, RoundedCornerShape(12.dp)) else Modifier).tap(ink.cardText, RoundedCornerShape(12.dp)) { icon = i }, Alignment.Center) { SpaceIcon(i, ink.cardText, 22.dp, if (folder) Ic.folder else null) }
        }
    }
    if (!folder && lib.containers.isNotEmpty()) {
        Label(L("컨테이너"), ink.cardFaint, Modifier.padding(horizontal = 22.dp), size = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chips(listOf<Pair<String?, String>>(null to L("없음")) + b.containers().map { it.id to boxName(it) }, box) { box = it }
        }
    }
    Buttons(L("취소"), if (id == null) L("만들기") else L("저장"), no = { ui.sheet = null }) {
        ui.sheet = null; val n = name.text.trim()
        if (id == null) b.newSpace(n, icon, box, mobile)
        else b.edit { l -> l.edit(id, *listOfNotNull(if (n.isNotBlank()) "name" to n.json() else null, "icon" to icon.json(), if (!folder && box != rec?.str("containerGuid")) "containerGuid" to box.json() else null).toTypedArray()) }
    }
}

// ---- 새로 만들기, 페이지 ----

@Composable
private fun ColumnScope.NewMenu() {
    val ui = LocalUi.current; val b = ui.browser
    Menu(L("새로 만들기")) {
        MenuRow(L("새 탭"), Ic.plus) { ui.newTab() }
        MenuRow(L("새 비밀 탭"), Ic.mask) { ui.newSecret() }
        MenuRow(L("새 폴더"), Ic.folder) { ui.sheet = Sheet.Ask(L("새 폴더"), "", L("폴더 이름")) { n -> b.newFolder(n) } }
        MenuRow(L("라이브 폴더"), Ic.rss) { ui.sheet = Sheet.Feed(null) }
        MenuRow(L("스페이스 만들기"), Ic.grid) { ui.sheet = Sheet.SpaceEdit(null) }
        Gap()
        MenuRow(L("설정"), Ic.gear) { ui.show(Screen.Settings) }
    }
}

// ---- 링크 길게 누르기 ----

@Composable
private fun ColumnScope.LinkMenu(s: Sheet.Link) {
    val ui = LocalUi.current; val b = ui.browser; val context = LocalContext.current; val tab = b.live(s.tab)
    val hit = s.hit; val link = when (hit) { is HitResult.IMAGE_SRC -> hit.uri; is HitResult.UNKNOWN -> hit.src; is HitResult.PHONE, is HitResult.EMAIL, is HitResult.GEO -> hit.src; else -> null }
    val media = when (hit) { is HitResult.IMAGE_SRC, is HitResult.IMAGE, is HitResult.VIDEO, is HitResult.AUDIO -> hit.src; else -> null }
    fun act(run: () -> Unit): () -> Unit = { ui.sheet = null; run() }
    val web = link?.startsWith("http") == true
    Menu((hit as? HitResult.UNKNOWN)?.linkText?.trim()?.ifBlank { null } ?: link?.short() ?: thing(hit), if (web) host(link) else null) {
        if (web) {
            MenuRow(L("글랜스로 열기"), Ic.eye, onClick = act { b.glance(link, tab) })
            MenuRow(L("새 탭에서 열기"), Ic.plus, onClick = act { val behind = b.local.value[Zen.behind]; val id = b.open(link, background = behind, parent = s.tab, beside = true); if (behind) b.notes.tryEmit(com.timmnery.enso.Note(L("새 탭에서 열었어요"), { b.select(id) }, L("보기"))) })
            if (tab?.content?.private == false && b.lib[s.tab] != null) MenuRow(L("나란히 열기"), Ic.split, onClick = act { b.beside(s.tab, link) })
            if (tab?.content?.private == false && b.lib.containers.isNotEmpty()) MenuRow(L("컨테이너 탭에서 열기"), Ic.boxes) { ui.sheet = boxes(ui, tab.contextId) { b.open(link, parent = s.tab, beside = true, box = it) } }
            if (tab?.content?.private == false) MenuRow(L("비밀 탭에서 열기"), Ic.mask, onClick = act { ui.door { ui.core.tabs.addTab(link, selectTab = true, private = true) } })
            Gap()
        }
        if (link != null) { MenuRow(L("링크 복사"), Ic.copy, onClick = act { copy(ui, link.removePrefix("mailto:").removePrefix("tel:")) }); MenuRow(L("링크 공유"), Ic.share, onClick = act { share(context, link) }) }
        if (web) MenuRow(L("링크 스크랩"), Ic.link, onClick = act { ui.scrap(link, (hit as? HitResult.UNKNOWN)?.linkText?.trim().orEmpty()) })
        if (media != null) {
            if (link != null) Gap()
            val image = hit is HitResult.IMAGE_SRC || hit is HitResult.IMAGE
            MenuRow(if (image) L("이미지 저장") else L("파일 저장"), Ic.download, onClick = act { ui.core.menus.injectDownload(s.tab, DownloadState(media, skipConfirmation = true, private = tab?.content?.private == true, referrerUrl = tab?.content?.url)) })
            if (image && media.startsWith("http")) MenuRow(L("이미지로 검색"), Ic.search, onClick = act { b.open(lens(media), parent = s.tab) })
            if (image) MenuRow(L("이미지를 새 탭에서 열기"), Ic.image, onClick = act { b.open(media, parent = s.tab) })
        }
    }
}

// ---- 페이지에서 찾기 ----

@Composable
private fun FindBar() {
    val ui = LocalUi.current; val ink = LocalInk.current; val id = ui.browser.glance.collectAsState().value ?: currentId(); var text by remember { val s = ui.seed; ui.seed = ""; mutableStateOf(TextFieldValue(s, TextRange(s.length))) }; val focus = remember { FocusRequester() }
    val result = watch(id) { it.tab(id)?.content?.findResults?.lastOrNull() }
    val session = { id?.let { ui.browser.live(it) }?.engineState?.engineSession }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text.text) { if (text.text.isEmpty()) session()?.clearFindMatches() else session()?.findAll(text.text) }
    DisposableEffect(id) { onDispose { session()?.clearFindMatches(); id?.let { ui.core.store.dispatch(ContentAction.ClearFindResultsAction(it)) } } }
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        Row(Modifier.over().padding(8.dp).widthIn(max = 520.dp).fillMaxWidth().background(ink.card, RoundedCornerShape(18.dp)).border(1.dp, ink.cardSoft, RoundedCornerShape(18.dp)).height(54.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (text.text.isEmpty()) Label(L("페이지에서 찾기"), ink.cardFaint)
                BasicTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e -> (e.key == Key.Enter && e.isShiftPressed).also { if (it && e.type == KeyEventType.KeyDown) session()?.findNext(false) } }, textStyle = TextStyle(color = ink.cardText, fontSize = 15.sp), singleLine = true, cursorBrush = SolidColor(ink.accentOnCard), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { session()?.findNext(true) }))
            }
            if (text.text.isNotEmpty() && result != null) Label(if (result.numberOfMatches == 0) L("없어요") else "${result.activeMatchOrdinal + 1}/${result.numberOfMatches}", ink.cardFaint, size = 13.sp)
            IconButton(Ic.down, L("이전"), ink.cardText, size = 18.dp, modifier = Modifier.rotate(180f)) { session()?.findNext(false) }
            IconButton(Ic.down, L("다음"), ink.cardText, size = 18.dp) { session()?.findNext(true) }
            IconButton(Ic.close, L("닫기"), ink.cardText, size = 18.dp) { ui.sheet = null }
        }
    }
}

// ---- 부스트 ----

@Composable
private fun ColumnScope.BoostCard(site: String) {
    val ui = LocalUi.current; val boosts = ui.core.boosts; val ink = LocalInk.current; val local by ui.browser.local.collectAsState(); val b = local.boosts[site] ?: Boost(on = true)
    fun set(change: (Boost) -> Boost) = boosts.edit(site, change)
    @Composable fun Title(t: String) = Label(t, ink.cardFaint, Modifier.padding(top = 14.dp, bottom = 8.dp), size = 13.sp)
    Row(Modifier.padding(end = 20.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { CardTitle(if (site == "*") L("모든 사이트 부스트") else L("부스트"), if (site == "*") null else site) }; if (site in local.boosts) Switch(b.on) { on -> set { it.copy(on = on) } } }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Title(L("색"))
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            (listOf<String?>(null) + listOf("#e57373", "#ff8a65", "#f6c453", "#7cc47f", "#4db6ac", "#64a7f0", "#7f8cf0", "#b07ce8", "#f07cb4", "#9e8b7a")).forEach { c ->
                val on = b.color == c
                Box(Modifier.size(36.dp).then(if (on) Modifier.border(2.dp, ink.cardText, CircleShape) else Modifier).padding(4.dp).background(c?.let { Color(android.graphics.Color.parseColor(it)) } ?: ink.cardSoft, CircleShape).clip(CircleShape).clickable { set { it.copy(color = c) } }, Alignment.Center) { if (c == null) Icon(Ic.close, ink.cardFaint, 13.dp) }
            }
        }
        if (b.color != null) Slider(b.strength, { v -> set { it.copy(strength = v) } })
        Title(L("느낌"))
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Chips(listOf("normal" to L("기본"), "soft" to L("부드럽게"), "gray" to L("흑백"), "vivid" to L("선명하게")), when { b.saturation == 0f -> "gray"; b.saturation > 1f -> "vivid"; b.contrast < 1f -> "soft"; else -> "normal" }) { k ->
                set { when (k) { "gray" -> it.copy(saturation = 0f, contrast = 1f, brightness = 1f); "vivid" -> it.copy(saturation = 1.4f, contrast = 1.05f, brightness = 1f); "soft" -> it.copy(saturation = .85f, contrast = .92f, brightness = .97f); else -> it.copy(saturation = 1f, contrast = 1f, brightness = 1f) } }
            }
        }
        Title(L("글꼴"))
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chips(listOf("" to L("기본"), "sans-serif" to L("고딕"), "serif" to L("명조"), "monospace" to L("고정폭"), "cursive" to L("손글씨")), b.font) { f -> set { it.copy(font = f) } } }
        Title(L("크기 {0}%", b.size))
        Slider((b.size - 70) / 80f, { v -> set { it.copy(size = 70 + (v * 16).toInt() * 5) } })
        Title(L("케이스"))
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chips(listOf("none" to L("그대로"), "uppercase" to "ABC", "lowercase" to "abc", "capitalize" to "Abc"), b.case) { c -> set { it.copy(case = c) } } }
        if (site != "*") Title(L("날리기"))
        if (site != "*") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(L("보기 싫은 부분 고르기"), strong = false) { ui.sheet = null; boosts.zap(site, true) }
            if (b.zap.isNotEmpty()) Button(L("{0}개 되돌리기", b.zap.size), strong = false) { set { it.copy(zap = emptyList()) } }
        }
        Spacer(Modifier.height(6.dp))
    }
    Buttons(if (site in local.boosts) L("모두 지우기") else L("닫기"), L("완료"), no = { ui.sheet = null; boosts.remove(site) }) { ui.sheet = null }
}

@Composable
private fun ColumnScope.ReaderCard() {
    val r = LocalUi.current.reading; val ink = LocalInk.current
    CardTitle(L("글꼴과 배경"))
    val pad = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
    Row(pad, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chips(listOf(ReaderViewFeature.FontType.SANSSERIF to L("고딕"), ReaderViewFeature.FontType.SERIF to L("명조")), r.face) { r.pick(it) } }
    Row(pad, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chips(listOf(ReaderViewFeature.ColorScheme.LIGHT to L("밝게"), ReaderViewFeature.ColorScheme.SEPIA to L("종이"), ReaderViewFeature.ColorScheme.DARK to L("어둡게")), r.tone) { r.pick(it) } }
    Row(pad.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(L("글자 크기"), ink.cardText, Modifier.weight(1f))
        Button(L("작게"), strong = false) { r.step(false) }; Spacer(Modifier.width(8.dp)); Button(L("크게"), strong = false) { r.step(true) }
    }
    val ui = LocalUi.current; val id = currentId()
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.End) { Button(L("읽기 모드 끝내기"), strong = false) { ui.sheet = null; id?.let(ui.browser::live)?.let { ui.reader?.hideReaderView(it) } } }
}
