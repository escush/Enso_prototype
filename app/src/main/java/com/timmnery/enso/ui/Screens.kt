package com.timmnery.enso.ui

import com.timmnery.enso.L
import com.timmnery.enso.Lang
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.timmnery.enso.Boost
import com.timmnery.enso.Scraps
import com.timmnery.enso.host
import com.timmnery.enso.short
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.concept.storage.BookmarkInfo
import mozilla.components.concept.storage.BookmarkNode
import mozilla.components.concept.storage.BookmarkNodeType
import mozilla.components.concept.storage.VisitInfo
import mozilla.components.concept.storage.VisitType
import mozilla.components.service.fxa.sync.SyncStatusObserver

@Composable
fun Screens(skin: Skin, wide: Boolean) {
    val ui = LocalUi.current; val now = ui.screens.lastOrNull(); var stack by remember { mutableStateOf<List<Screen>>(emptyList()) }
    // 닫히는 동안에도 내용이 남아 있어야 자연스러워서 마지막 것을 기억해요.
    val open = ui.screens.toList(); if (open.isNotEmpty()) stack = open
    val at = stack.indexOf(Screen.Settings); val two = wide && at >= 0 && stack.last().beside
    AnimatedVisibility(now != null, enter = fadeIn(tween(150)) + slideInVertically(tween(220)) { it / 14 }, exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 14 }) {
        Box(Modifier.fillMaxSize().pulled(now != null && ui.sheet == null, round = 28.dp).background(LocalInk.current.card).pointerInput(Unit) { detectTapGestures { } }) {
            // 넓은 화면에서는 젠의 설정 창처럼 왼쪽에 갈래, 오른쪽에 내용을 보여 줘요.
            if (two) {
                val pane = stack.last().takeIf { it != Screen.Settings } ?: Screen.Usual
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(268.dp).fillMaxHeight()) { SettingsScreen(stack.getOrNull(at + 1) ?: Screen.Usual) }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(LocalInk.current.cardText.copy(alpha = .08f)))
                    Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalFirst provides (stack.size <= at + 2)) { key(pane) { One(pane, skin) } } }
                }
            } else stack.lastOrNull()?.let { One(it, skin) }
        }
    }
}

/** 설정 창의 오른쪽에 펼칠 수 있는 화면인지. */
val Screen.beside get() = this !is Screen.Library && this !is Screen.Paper && this !is Screen.Images && this != Screen.Scan && this != Screen.Welcome
/** 넓은 화면의 오른쪽에 펼친 첫 화면이면 true. 돌아갈 곳이 없어서 뒤로 버튼을 두지 않아요. */
private val LocalFirst = compositionLocalOf { false }

@Composable
private fun One(screen: Screen, skin: Skin) {
            when (val s = screen) {
                is Screen.Library -> LibraryScreen(s.section)
                Screen.Settings -> SettingsScreen()
                Screen.Connect -> ConnectScreen()
                Screen.Addons -> AddonsScreen()
                Screen.Routes -> RoutesScreen()
                Screen.Safe -> SafeScreen()
                Screen.Sites -> SitesScreen()
                Screen.Passwords -> PasswordsScreen()
                Screen.Cards -> CardsScreen()
                is Screen.Card -> CardScreen(s.id)
                Screen.Places -> PlacesScreen()
                is Screen.Place -> PlaceScreen(s.id)
                Screen.Mine -> MineScreen()
                Screen.Dock -> DockScreen()
                Screen.Tabs -> TabsScreen()
                Screen.Boxes -> BoxesScreen()
                Screen.Links -> LinksScreen()
                Screen.Speech -> SpeechScreen()
                Screen.Locales -> LocalesScreen()
                Screen.Ties -> TiesScreen()
                Screen.More -> MoreScreen()
                Screen.Rights -> RightsScreen()
                Screen.About -> AboutScreen()
                Screen.Calls -> CallsScreen()
                Screen.Ads -> AdsScreen()
                Screen.Search -> SearchScreen()
                Screen.Fill -> FillScreen()
                Screen.Usual -> UsualScreen()
                Screen.Data -> DataScreen()
                Screen.Ease -> EaseScreen()
                Screen.Keys -> KeysScreen()
                Screen.Notices -> NoticesScreen()
                Screen.Apps -> AppsScreen()
                Screen.Tongues -> TonguesScreen()
                is Screen.Paper -> PaperScreen(s)
                Screen.Bar -> BarScreen()
                Screen.Menu -> MenuScreen()
                Screen.Scan -> ScanScreen()
                is Screen.Images -> ImagesScreen(s.all)
                Screen.Welcome -> WelcomeScreen(skin)
            }
}

/** 화면 하나의 틀. 넓은 화면에서도 글이 너무 길어지지 않게 가운데에 모아요. */
@Composable
fun Frame(title: String, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current
    Box(Modifier.fillMaxSize().windowInsetsPadding(clear()), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (LocalFirst.current) Spacer(Modifier.width(14.dp)) else IconButton(Ic.back, L("뒤로"), ink.cardText) { if (title == L("설정")) while (ui.screens.removeLastOrNull().let { it != null && it != Screen.Settings }) Unit else ui.leaf() }
                Label(title, ink.cardText, Modifier.weight(1f).padding(start = 4.dp), size = 19.sp, weight = FontWeight.SemiBold)
                trailing()
            }
            content()
        }
    }
}

@Composable fun Head(text: String) = Label(text, LocalInk.current.cardFaint, Modifier.padding(start = 20.dp, top = 22.dp, bottom = 6.dp), size = 13.sp, weight = FontWeight.Medium)

@Composable
fun Item(title: String, sub: String? = null, glyph: Glyph? = null, lead: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    val ink = LocalInk.current; val line = remember { Pressed() }; val go = onClick ?: if (line.on) ({ line.go() }) else null
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).then(if (go != null) Modifier.tap(ink.cardText, RoundedCornerShape(14.dp), onClick = go) else Modifier).heightIn(min = 58.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { lead(); Spacer(Modifier.width(16.dp)) } else if (glyph != null) { Icon(glyph, ink.cardText.copy(alpha = .8f), 21.dp); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f).padding(end = 10.dp)) { Label(title, ink.cardText, size = 15.sp, lines = 2); if (sub != null) Label(sub, ink.cardFaint, size = 13.sp, lines = 3) }
        CompositionLocalProvider(LocalPressed provides line, trailing)
    }
}

@Composable fun Empty(text: String) = Box(Modifier.fillMaxWidth().padding(top = 90.dp), Alignment.Center) { Label(text, LocalInk.current.cardFaint, lines = 3) }

// ---- 라이브러리 ----

const val LINKS = 7
private val SECTIONS = listOf(0 to L("기록"), 1 to L("북마크"), LINKS to Scraps.NAME, 2 to L("다운로드"), 3 to L("미디어"), 4 to L("닫힌 탭"), 5 to L("부스트"), 6 to L("스페이스"))

@Composable
private fun LibraryScreen(first: Int) {
    var at by remember { mutableIntStateOf(first) }; val ui = LocalUi.current; val b = ui.browser
    Frame(L("라이브러리"), trailing = {
        if (at == 0) IconButton(Ic.trash, L("기록 지우기"), LocalInk.current.cardText, size = 20.dp) { ui.sheet = Sheet.Confirm(L("방문 기록을 모두 지울까요?"), L("이 폰의 기록이 지워지고, 동기화하는 다른 기기의 기록도 함께 지워질 수 있어요."), L("지우기")) { ui.core.scope.launch { ui.core.history.value.deleteEverything(); b.note(L("기록을 지웠어요")) } } }
        if (at == 4) IconButton(Ic.trash, L("목록 비우기"), LocalInk.current.cardText, size = 20.dp) { b.set { it.copy(closed = emptyList()) } }
    }) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { Chips(SECTIONS, at) { at = it } }
        when (at) { 0 -> History(); 1 -> Bookmarks(); 2 -> Downloads(); 3 -> Media(); 4 -> ClosedTabs(); 5 -> BoostList(); LINKS -> Links(); else -> SpaceList() }
    }
}

fun day(t: Long): String {
    val d = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate(); val now = LocalDate.now()
    return when (d) { now -> L("오늘"); now.minusDays(1) -> L("어제"); else -> d.format(DateTimeFormatter.ofPattern(if (d.year == now.year) L("M월 d일 EEEE") else L("yyyy년 M월 d일"), Lang.locale)) }
}
private fun clock(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if (Lang.en) "h:mm a" else "a h:mm", Lang.locale))

private fun Ui.leave(url: String) { screens.clear(); browser.open(url) }

@Composable
private fun History() {
    val ui = LocalUi.current; val ink = LocalInk.current; val store = ui.core.history; val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf(TextFieldValue()) }; var all by remember { mutableStateOf<List<VisitInfo>>(emptyList()) }; var end by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    suspend fun more() { if (end) return; val skip = listOf(VisitType.REDIRECT_PERMANENT, VisitType.REDIRECT_TEMPORARY, VisitType.EMBED, VisitType.FRAMED_LINK, VisitType.DOWNLOAD); val page = runCatching { store.value.getVisitsPaginated(all.size.toLong(), 120, skip) }.getOrDefault(emptyList()); all = all + page; end = page.size < 120 }
    val sheet = ui.sheet
    LaunchedEffect(sheet == null) { all = emptyList(); end = false; more() }
    val near by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > list.layoutInfo.totalItemsCount - 20 } }
    LaunchedEffect(near, all.size) { if (near && all.isNotEmpty() && q.text.isEmpty()) more() }
    val found by produceState<List<Pair<String, String>>?>(null, q.text) { value = if (q.text.isBlank()) null else withContext(Dispatchers.IO) { runCatching { store.value.getSuggestions(q.text.trim(), 60).map { it.url to (it.title?.ifBlank { null } ?: it.url.short()) } }.getOrDefault(emptyList()) } }
    Field(q, { q = it }, L("기록에서 찾기"), Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    val hits = found
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
        if (hits != null) { if (hits.isEmpty()) item { Empty(L("찾는 기록이 없어요")) }; items(hits) { (u, t) -> Item(t, host(u), lead = { Favicon(u, null, null, 20.dp) }, onClick = { ui.leave(u) }) }; return@LazyColumn }
        if (all.isEmpty() && end) item { Empty(L("아직 방문한 곳이 없어요")) }
        all.groupBy { day(it.visitTime) }.forEach { (d, visits) ->
            item("d$d") { Head(d) }
            items(visits, key = { "${it.visitTime}${it.url}" }) { v ->
                Item(v.title?.ifBlank { null } ?: v.url.short(), "${host(v.url)} · ${clock(v.visitTime)}", lead = { Favicon(v.url, null, null, 20.dp) }, onClick = { ui.leave(v.url) }) {
                    IconButton(Ic.close, L("이 기록 지우기"), ink.cardFaint, box = 40.dp, size = 15.dp) { scope.launch { store.value.deleteVisit(v.url, v.visitTime); all = all - v } }
                }
            }
        }
    }
}

@Composable
private fun Bookmarks() {
    val ui = LocalUi.current; val ink = LocalInk.current; val store = ui.core.bookmarks.value; val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf(listOf<Pair<String, String>>()) }; var all by remember { mutableStateOf<List<BookmarkNode>?>(null) }; val round by ui.core.scraps.round.collectAsState(); var q by remember { mutableStateOf(TextFieldValue()) }
    val sheet = ui.sheet
    LaunchedEffect(path, round, sheet == null, q.text) {
        all = if (q.text.isNotBlank()) store.searchBookmarks(q.text.trim(), 80).getOrNull().orEmpty()
        else if (path.isEmpty()) listOf("mobile______", "toolbar_____", "menu________", "unfiled_____").mapNotNull { store.getTree(it).getOrNull() }.let { roots -> roots.first().children.orEmpty() + roots.drop(1).filter { !it.children.isNullOrEmpty() } }
        else store.getTree(path.last().first).getOrNull()?.children.orEmpty()
    }
    fun name(n: BookmarkNode) = when (n.guid) { "toolbar_____" -> L("북마크 도구 모음"); "menu________" -> L("북마크 메뉴"); "unfiled_____" -> L("다른 북마크"); else -> n.title?.ifBlank { null } ?: n.url?.short() ?: L("폴더") }
    if (path.isNotEmpty() && q.text.isBlank()) androidx.activity.compose.BackHandler { path = path.dropLast(1) }
    Field(q, { q = it }, L("북마크에서 찾기"), Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        val list = all ?: return@LazyColumn
        if (path.isNotEmpty() && q.text.isBlank()) item("up") { Item(path.last().second, L("위 폴더로"), Ic.back, onClick = { path = path.dropLast(1) }) }
        if (list.isEmpty()) item { Empty(if (q.text.isNotBlank()) L("찾는 북마크가 없어요") else if (path.isNotEmpty()) L("빈 폴더예요") else L("아직 북마크가 없어요.\n다른 브라우저의 북마크는 설정에서 가져올 수 있어요.")) }
        items(list.filter { it.type != BookmarkNodeType.SEPARATOR }, key = { it.guid }) { n ->
            val folder = n.type == BookmarkNodeType.FOLDER; val root = n.guid.endsWith("_____")
            Item(name(n), n.url?.let(::host), lead = { if (folder) Icon(Ic.folder, ink.cardText.copy(alpha = .8f), 21.dp) else Favicon(n.url.orEmpty(), null, null, 20.dp) }, onClick = { if (folder) path = path + (n.guid to name(n)) else ui.leave(n.url.orEmpty()) }) {
                if (!root) IconButton(Ic.more, L("북마크 메뉴"), ink.cardFaint, box = 40.dp, size = 18.dp) {
                    ui.sheet = Sheet.Pick(name(n), listOf(
                        Choice(L("이름 바꾸기"), Ic.edit) { ui.sheet = Sheet.Ask(L("이름 바꾸기"), n.title.orEmpty(), L("이름")) { t -> scope.launch { store.updateNode(n.guid, BookmarkInfo(n.parentGuid, n.position, t, n.url)); ui.core.scraps.touched() } } },
                        Choice(L("삭제"), Ic.trash) { if (folder) ui.sheet = Sheet.Confirm(L("폴더를 지울까요?"), L("안에 있는 북마크도 함께 지워져요. 동기화하고 있으면 PC에서도 지워져요"), L("삭제")) { scope.launch { store.deleteNode(n.guid); ui.core.scraps.touched() } } else scope.launch { store.deleteNode(n.guid); ui.core.scraps.touched() } }))
                }
            }
        }
    }
}

/** 스크랩한 링크. 젠의 ‘Link Library’ 폴더와 같은 내용이에요. */
@Composable
private fun Links() {
    val ui = LocalUi.current; val ink = LocalInk.current; val scraps = ui.core.scraps; val account = ui.core.account; val context = LocalContext.current; val owner = LocalLifecycleOwner.current
    val round by scraps.round.collectAsState(); var q by remember { mutableStateOf(TextFieldValue()) }; var all by remember { mutableStateOf<List<Scraps.Link>?>(null) }
    LaunchedEffect(round) { val now = scraps.all(); all = now; scraps.names(now) }
    // 열 때마다 PC에서 바뀐 것을 받아 오고, 다 받으면 목록을 새로 그려요.
    DisposableEffect(owner) {
        val seen = object : SyncStatusObserver { override fun onStarted() = Unit; override fun onIdle() = scraps.changed(); override fun onError(error: Exception?) = Unit }
        account.manager.registerForSyncEvents(seen, owner, false); account.marks()
        onDispose { account.manager.unregisterForSyncEvents(seen) }
    }
    val list = all ?: return
    if (list.isEmpty()) { Empty(L("아직 스크랩한 링크가 없어요.\n다른 앱에서는 공유 버튼에서 엔소를,\n엔소에서는 메뉴의 ‘스크랩’을 눌러 보세요.")); return }
    Field(q, { q = it }, L("스크랩에서 찾기"), Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    val word = q.text.trim(); val hits = if (word.isEmpty()) list else list.filter { it.title.contains(word, true) || it.url.contains(word, true) || it.group?.contains(word, true) == true }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (hits.isEmpty()) item { Empty(L("찾는 링크가 없어요")) }
        hits.groupBy { day(it.node.dateAdded) }.forEach { (d, links) ->
            item("d$d") { Head(d) }
            items(links, key = { it.node.guid }) { l ->
                Item(l.title, listOfNotNull(host(l.url), l.group?.ifBlank { null }).joinToString(" · "), lead = { Favicon(l.url, null, null, 20.dp) }, onClick = { ui.leave(l.url) }) {
                    IconButton(Ic.more, L("링크 메뉴"), ink.cardFaint, box = 40.dp, size = 18.dp) {
                        ui.sheet = Sheet.Pick(l.title, listOf(
                            Choice(L("링크 공유"), Ic.share) { share(context, l.url, l.title) },
                            Choice(L("이름 바꾸기"), Ic.edit) { ui.sheet = Sheet.Ask(L("이름 바꾸기"), l.title, L("이름")) { t -> ui.core.scope.launch { scraps.rename(l, t) } } },
                            Choice(L("삭제"), Ic.trash) { ui.core.scope.launch { scraps.drop(l) }; ui.browser.note(L("스크랩에서 지웠어요")) { ui.core.scope.launch { scraps.keep(l.url, l.title) } } },
                        ))
                    }
                }
            }
        }
    }
}

@Composable
private fun Media() {
    val all = files().filter { it.status == DownloadState.Status.COMPLETED && it.contentType?.let { t -> t.startsWith("image/") || t.startsWith("video/") || t.startsWith("audio/") } == true }
    val activity = LocalActivity.current; val ink = LocalInk.current
    if (all.isEmpty()) { Empty(L("받은 사진이나 동영상이 없어요")); return }
    LazyVerticalGrid(GridCells.Adaptive(116.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(all, key = { it.id }) { d ->
            val image by produceState<ImageBitmap?>(null, d.filePath) { value = withContext(Dispatchers.IO) { thumb(d) } }
            Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(ink.cardSoft).tap(ink.cardText, RoundedCornerShape(14.dp), label = d.fileName) { activity.open(d) }, Alignment.Center) {
                val i = image; if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(if (d.contentType!!.startsWith("audio")) Ic.sound else Ic.play, ink.cardFaint, 26.dp); Label(d.fileName.orEmpty(), ink.cardFaint, Modifier.padding(8.dp), size = 12.sp) }
            }
        }
    }
}

private fun thumb(d: DownloadState): ImageBitmap? = runCatching {
    if (d.contentType?.startsWith("image/") != true) return null
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(d.filePath, size)
    var n = 1; while (size.outWidth / n > 640 || size.outHeight / n > 640) n *= 2
    BitmapFactory.decodeFile(File(d.filePath).path, BitmapFactory.Options().apply { inSampleSize = n })?.asImageBitmap()
}.getOrNull()

@Composable
private fun ClosedTabs() {
    val ui = LocalUi.current; val local by ui.browser.local.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (local.closed.isEmpty()) item { Empty(L("최근에 닫은 탭이 없어요")) }
        items(local.closed) { c -> Item(c.title.ifBlank { c.url.short() }, "${host(c.url)} · ${day(c.at)} ${clock(c.at)}", lead = { Favicon(c.url, null, null, 20.dp) }, onClick = { ui.screens.clear(); ui.browser.reopen(c) }) }
    }
}

@Composable
private fun BoostList() {
    val ui = LocalUi.current; val local by ui.browser.local.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (local.boosts.isEmpty()) item { Empty(L("부스트가 없어요.\n페이지 메뉴의 ‘부스트’에서 만들 수 있어요.")) }
        items(local.boosts.entries.sortedBy { it.key }, key = { it.key }) { (site, b: Boost) -> Item(site, null, lead = { Favicon("https://$site", null, null, 20.dp) }, onClick = { ui.sheet = Sheet.Boost(site) }) { Switch(b.on) { on -> ui.core.boosts.edit(site) { it.copy(on = on) } } } }
    }
}

@Composable
private fun SpaceList() {
    val ui = LocalUi.current; val b = ui.browser; val lib = library(); val ink = LocalInk.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(lib.spaces, key = { it.id }) { s ->
            val n = (lib.pinned(s.id) + lib.open(s.id)).flatMap(b::tabsIn).size
            Item(s.str("name").orEmpty(), L("탭 {0}개", n), lead = { SpaceIcon(s.str("icon"), ink.cardText, 21.dp) }, onClick = { ui.screens.clear(); b.goSpace(s.id) }) { IconButton(Ic.more, L("스페이스 메뉴"), ink.cardFaint) { ui.sheet = Sheet.SpaceMenu(s.id) } }
        }
        item { Item(L("스페이스 만들기"), glyph = Ic.plus, onClick = { ui.sheet = Sheet.SpaceEdit(null) }) }
    }
}
