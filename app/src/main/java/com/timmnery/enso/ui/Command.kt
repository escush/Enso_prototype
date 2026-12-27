package com.timmnery.enso.ui

import com.timmnery.enso.find
import com.timmnery.enso.get
import com.timmnery.enso.named
import com.timmnery.enso.L
import com.timmnery.enso.Scraps
import android.content.ClipboardManager
import android.os.Build
import android.view.textclassifier.TextClassifier
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.search
import com.timmnery.enso.core.Kind
import com.timmnery.enso.core.Rec
import com.timmnery.enso.host
import com.timmnery.enso.short
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.storage.FrecencyThresholdOption
import mozilla.components.support.ktx.kotlin.isUrl

private class Hit(val key: String, val title: String, val sub: String = "", val glyph: Glyph? = null, val url: String? = null, val rec: Rec? = null, val fill: String? = null, val wipe: (() -> Unit)? = null, val run: () -> Unit)

/** 친 글자 뒤에 이어질 글을 흐리게 보여줘요. 글자를 친 것은 아니라서 지울 필요가 없어요. */
private class Rest(val rest: String, val color: androidx.compose.ui.graphics.Color) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(buildAnnotatedString { append(text); withStyle(SpanStyle(color = color)) { append(rest) } }, object : OffsetMapping {
        override fun originalToTransformed(offset: Int) = offset
        override fun transformedToOriginal(offset: Int) = offset.coerceAtMost(text.length)
    })
    override fun equals(other: Any?) = other is Rest && other.rest == rest && other.color == color
    override fun hashCode() = rest.hashCode()
}

/** 젠의 명령들. 이름의 일부만 쳐도 나와요. */
fun commands(ui: Ui, activity: com.timmnery.enso.MainActivity): List<Choice> {
    val b = ui.browser; val tab = b.current; val rec = tab?.let { b.lib[it.id] }
    fun c(name: String, glyph: Glyph, run: () -> Unit) = Choice(name, glyph) { ui.sheet = null; run() }
    return buildList {
        add(c(L("새 비밀 탭"), Ic.mask) { ui.newSecret() })
        if (rec != null) {
            if (rec.normal) add(c(L("현재 탭 고정"), Ic.pin) { b.pin(rec.id) }) else if (!rec.essential) add(c(L("현재 탭 고정 해제"), Ic.pin) { b.unpin(rec.id) })
            if (!rec.essential) add(c(L("에센셜에 추가"), Ic.star) { b.essential(rec.id) }) else add(c(L("에센셜에서 제거하기"), Ic.star) { b.pin(rec.id) })
            add(c(L("새 분할"), Ic.split) { ui.sheet = Sheet.SplitWith(rec.id) })
        }
        if (tab != null) {
            add(c(L("페이지에서 찾기"), Ic.search) { ui.sheet = Sheet.Find })
            add(c(L("현재 URL 복사"), Ic.copy) { copy(ui, tab.content.url) })
            add(c(L("새 부스트"), Ic.brush) { ui.sheet = Sheet.Boost(host(tab.content.url)) })
        }
        add(c(L("스페이스 만들기"), Ic.plus) { ui.sheet = Sheet.SpaceEdit(null) })
        add(c(L("테마 편집"), Ic.brush) { ui.sheet = Sheet.Theme(b.space) })
        add(c(L("새 폴더"), Ic.folder) { ui.sheet = Sheet.Ask(L("새 폴더"), "", L("폴더 이름")) { name -> b.newFolder(name) } })
        add(c(L("라이브 폴더"), Ic.rss) { ui.sheet = Sheet.Feed(null) })
        add(c(L("탭 정리"), Ic.close) { ui.clear(b.space) })
        add(c(L("모든 탭 언로드"), Ic.moon) { b.unload(b.space) })
        if (ui.wide) add(c(if (b.local.value.compact) L("사이드바 고정") else L("사이드바 축소 모드"), Ic.sidebar) { ui.fold() })
        add(c(L("라이브러리"), Ic.clock) { ui.show(Screen.Library()) })
        add(c(Scraps.NAME, Ic.link) { ui.show(Screen.Library(LINKS)) })
        add(c(L("스페이스 경로 설정"), Ic.route) { ui.show(Screen.Routes) })
        add(c(L("동기화"), Ic.sync) { ui.show(Screen.Connect) })
        val names = map { it.label }.toSet()
        TOOLS.filter { it.id !in setOf("menu", "sidebar", "plus", "secret", "find", "copy", "split", "boost") && it.name !in names && (tab != null || !it.page) }.forEach { t -> add(c(t.name, t.glyph) { t.run(ui, tab?.id.orEmpty(), activity) }) }
    }
}

@Composable
fun ColumnScope.CommandCard(sheet: Sheet.Command, wide: Boolean) {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val lib = library(); val context = LocalContext.current
    val local by b.local.collectAsState(); val secret by b.secret.collectAsState()
    // 주소창을 열어 둔 채로 비밀 탭이 잠기면 치워요.
    if (secret && veiled()) { LaunchedEffect(Unit) { ui.sheet = null }; return }
    var field by remember(sheet) { mutableStateOf(TextFieldValue(sheet.text, TextRange(0, sheet.text.length))) }
    val typed = field.text.trim(); val fresh = typed.isEmpty() || typed == sheet.text
    val focus = remember { FocusRequester() }; val activity = LocalActivity.current
    var more by remember { mutableStateOf<List<Hit>>(emptyList()) }
    var words by remember { mutableStateOf<List<String>>(emptyList()) }
    /** 이 사이트에서만 찾는 중이면 그 검색 엔진. */
    var scope by remember(sheet) { mutableStateOf<com.timmnery.enso.Engine?>(null) }; val near = remember(typed, local.words, local.idle, local.finders) { if (fresh || scope != null) null else local.named(typed) }
    fun narrow() { scope = near ?: return; field = TextFieldValue("") }
    fun go(text: String) { if (text.isBlank()) return; ui.sheet = null; ui.drawer = false; b.go(scope?.find(text.trim()) ?: text, sheet.newTab) }
    fun jump(id: String) { ui.sheet = null; ui.drawer = false; b.select(id) }

    /** 친 글자로 시작하는, 가 본 적 있는 사이트. 바로 갈 수 있게 나머지를 채워 줘요. 글자를 지우는 중에는 채우지 않아요. */
    var site by remember(typed) { mutableStateOf<String?>(null) }; var less by remember(sheet) { mutableStateOf(false) }
    val rest = site?.takeIf { !less && scope == null && !fresh }
    /** 키보드의 화살표로 고른 줄. */
    var pick by remember(typed) { mutableIntStateOf(-1) }

    LaunchedEffect(Unit) {
        focus.requestFocus()
        // 글자를 치는 동안 새 탭과 검색 엔진 연결을 미리 준비해 두면, 누르자마자 페이지가 떠요.
        ui.core.soon(local.search.url.replace("%s", ""), tab = sheet.newTab)
    }
    LaunchedEffect(typed, fresh) {
        val history = ui.core.history.value
        val found = withContext(Dispatchers.IO) {
            if (secret) emptyList()
            else if (fresh && !local.past) emptyList()
            else if (fresh) runCatching { history.getTopFrecentSites(7, FrecencyThresholdOption.SKIP_ONE_TIME_PAGES) }.getOrDefault(emptyList()).map { it.url to it.title }
            else runCatching { ui.core.bookmarks.value.searchBookmarks(typed, 3).getOrNull().orEmpty().mapNotNull { n -> n.url?.let { it to n.title } } }.getOrDefault(emptyList()) +
                if (!local.past) emptyList() else runCatching { history.getSuggestions(typed, 7).sortedByDescending { it.score }.map { it.url to it.title } }.getOrDefault(emptyList())
        }
        if (!fresh && !secret && typed.length > 1 && typed.all { it.code in 33..126 && it != '/' }) {
            val q = typed.lowercase(); val pins = lib.tabs.filter { !it.normal && !b.hidden(lib.spaceOf(it.id).orEmpty()) }.mapNotNull { it.str("url") }
            site = (found.map { it.first } + pins).filter { it.startsWith("http") }.map(::host).firstOrNull { it.startsWith(q) && it != q }
        }
        if (!fresh) found.firstOrNull()?.first?.let { u -> if (host(u).startsWith(typed.lowercase())) ui.core.soon(u) }
        more = found.distinctBy { it.first.short() }.map { (url, title) -> Hit("h$url", title?.ifBlank { null } ?: url.short(), host(url), url = url, wipe = { more = more.filter { it.url != url }; ui.work { ui.core.history.value.deleteVisitsFor(url) } }) { go(url) } }
    }
    LaunchedEffect(typed) {
        if (fresh || secret && !local[com.timmnery.enso.Zen.secretHints] || !local.suggest || typed.isUrl()) { words = emptyList(); return@LaunchedEffect }
        delay(120)
        words = withContext(Dispatchers.IO) { runCatching { suggest(ui, scope ?: local.search, typed) }.getOrDefault(emptyList()) }
    }
    val low = typed.lowercase()
    fun has(s: String?) = s != null && low in s.lowercase()
    val engine = scope ?: local.search
    val hits = buildList {
        if (scope != null) { if (!fresh) { add(Hit("go", typed, L("{0} 검색", engine.name), Ic.search) { go(typed) }); words.filter { it != typed }.take(6).forEach { w -> add(Hit("w$w", w, "", Ic.search, fill = w) { go(w) }) } }; return@buildList }
        if (!fresh) {
            near?.takeIf { it.id != engine.id || typed in local.words.values }?.let { e -> add(Hit("near", L("{0}에서 찾기", e.name), L("눌러서 검색어를 넣어요"), Ic.search) { narrow() }) }
            rest?.let { s -> add(Hit("site", s, L("열기"), url = "https://$s") { go("https://$s") }) }
            add(if (typed.isUrl()) Hit("go", typed, L("열기"), Ic.globe) { go(typed) } else Hit("go", typed, L("{0} 검색", engine.name), Ic.search) { go(typed) })
            if (!secret) lib.tabs.filter { it.id != b.current?.id && !b.hidden(lib.spaceOf(it.id).orEmpty()) && (has(b.title(it)) || has(it.str("url")?.short())) }.sortedByDescending { b.title(it).lowercase().startsWith(low) }.take(4)
                .forEach { r -> add(Hit("t${r.id}", b.title(r), L("탭으로 전환"), rec = r) { jump(r.id) }) }
            commands(ui, activity).filter { has(it.label) || has(it.label.replace(" ", "")) }.take(3).forEach { c -> add(Hit("c${c.label}", c.label, "", c.glyph, run = c.run)) }
            lib.spaces.filter { has(it.str("name")) && it.id != b.space }.take(2).forEach { s -> add(Hit("s${s.id}", s.str("name").orEmpty(), L("스페이스로 이동"), rec = s) { ui.sheet = null; b.goSpace(s.id) }) }
            words.filter { it != typed }.take(4).forEach { w -> add(Hit("w$w", w, "", Ic.search, fill = w) { go(w) }) }
        } else copied(context)?.let { read -> add(Hit("copied", L("복사한 링크 열기"), "", Ic.copy) { read()?.let(::go) }) }
        val open = map { it.rec?.str("url")?.short() }.toSet()
        // 엔진을 부르는 말보다 바로 찾기가 먼저예요.
        if (size > 1 && first().key == "near") add(1, removeAt(0))
        addAll(more.filter { it.url?.short() !in open }.take(if (fresh) 6 else 5))
    }

    val at = if (pick < 0 && hits.firstOrNull()?.key.let { it == "go" || it == "site" }) 0 else pick.coerceAtMost(hits.lastIndex)
    // 목록이 펼친 화면에서는 아래로, 접은 화면에서는 위로 쌓여요.
    fun move(e: KeyEvent): Boolean {
        // 사이트 이름이나 키워드 뒤에 Tab(켜 두었으면 스페이스도)을 누르면 그 사이트에서 찾아요. 빈 칸에서 지우기를 누르면 풀려요.
        if (e.type == KeyEventType.KeyDown && near != null && (e.key == Key.Tab)) { narrow(); return true }
        if (e.type == KeyEventType.KeyDown && scope != null && field.text.isEmpty() && e.key == Key.Backspace) { scope = null; return true }
        val by = when (e.key) { Key.DirectionDown -> 1; Key.DirectionUp -> -1; else -> return false } * if (wide) 1 else -1
        if (e.type == KeyEventType.KeyDown) pick = (at + by).coerceIn(-1, hits.lastIndex)
        return true
    }

    @Composable fun Field() = Row(Modifier.fillMaxWidth().height(58.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (secret) Ic.mask else Ic.search, ink.cardFaint, 20.dp); Spacer(Modifier.width(13.dp))
        scope?.let { e -> Row(Modifier.height(32.dp).background(ink.cardSoft, RoundedCornerShape(10.dp)).tap(ink.cardText, RoundedCornerShape(10.dp), label = L("{0}에서만 찾기 그만두기", e.name)) { scope = null }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) { Label(e.name, ink.cardText, size = 14.sp); Spacer(Modifier.width(6.dp)); Icon(Ic.close, ink.cardFaint, 12.dp) }; Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f)) {
            if (field.text.isEmpty()) Label(if (secret) L("비밀 탭에서 검색하거나 주소 입력") else L("검색, 주소 또는 명령 입력"), ink.cardFaint, size = 16.sp)
            BasicTextField(field, visualTransformation = rest?.let { Rest(it.drop(typed.length), ink.cardFaint) } ?: VisualTransformation.None, onValueChange = { new -> if (near != null && local[com.timmnery.enso.Zen.spaceKey] && new.text == field.text + " ") narrow() else { less = new.text.length < field.text.length; field = new } }, modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent(::move), textStyle = TextStyle(color = ink.cardText, fontSize = 16.sp), singleLine = true, cursorBrush = SolidColor(ink.accentOnCard),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { hits.getOrNull(pick)?.run?.invoke() ?: go(rest?.let { "https://$it" } ?: field.text) }))
        }
        if (field.text.isNotEmpty()) IconButton(Ic.close, L("지우기"), ink.cardFaint, size = 18.dp) { field = TextFieldValue("") }
        else {
            IconButton(Ic.mic, L("음성 검색"), ink.cardFaint, size = 20.dp) { activity.listen(::go) }
            IconButton(Ic.qr, L("QR 스캔"), ink.cardFaint, size = 20.dp) { ui.show(Screen.Scan) }
        }
    }
    val list = rememberLazyListState()
    LaunchedEffect(hits.firstOrNull()?.key) { list.scrollToItem(0) }
    LaunchedEffect(pick) { if (pick >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == pick }) list.animateScrollToItem(pick) }
    @Composable fun Hits() { if (hits.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp).padding(horizontal = 8.dp), list, reverseLayout = !wide, contentPadding = PaddingValues(vertical = 6.dp)) { itemsIndexed(hits, key = { _, h -> h.key }) { i, h -> HitRow(h, i == at, wide) { w -> field = TextFieldValue(w, TextRange(w.length)) } } } }

    if (wide) { Field(); if (hits.isNotEmpty()) Box(Modifier.fillMaxWidth().height(1.dp).background(ink.cardSoft)); Hits() }
    else { Box(Modifier.weight(1f, fill = false)) { Hits() }; if (hits.isNotEmpty()) Box(Modifier.fillMaxWidth().height(1.dp).background(ink.cardSoft)); Field() }
}

@Composable
private fun HitRow(h: Hit, first: Boolean, above: Boolean, fill: (String) -> Unit) {
    val ink = LocalInk.current; var ask by remember(h.key) { mutableStateOf(false) }
    val press = if (h.wipe == null) Modifier.tap(ink.cardText, RoundedCornerShape(12.dp)) { h.run() } else Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(onLongClickLabel = L("방문 기록에서 지우기"), onLongClick = { ask = !ask }) { h.run() }
    Row(Modifier.fillMaxWidth().background(if (first) ink.cardSoft else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(12.dp)).then(press).height(46.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            h.rec?.kind == Kind.SPACE -> SpaceIcon(h.rec.str("icon"), ink.cardText, 19.dp)
            h.rec != null -> RecIcon(h.rec, 19.dp)
            h.url != null -> Favicon(h.url, null, null, 19.dp)
            else -> Icon(h.glyph ?: Ic.search, ink.cardFaint, 19.dp)
        }
        Spacer(Modifier.width(13.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Label(h.title, ink.cardText, Modifier.weight(1f, fill = false), size = 15.sp)
            if (h.sub.isNotEmpty()) { Spacer(Modifier.width(10.dp)); Label(h.sub, ink.cardFaint, size = 13.sp) }
        }
        // 화살표는 입력칸이 있는 쪽을 가리켜요: 펼친 화면은 위, 접은 화면은 아래.
        if (ask && h.wipe != null) Label(L("기록에서 지우기"), ink.danger, Modifier.tap(ink.danger) { h.wipe.invoke() }.padding(horizontal = 12.dp, vertical = 12.dp), size = 13.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium)
        else if (h.fill != null) IconButton(Ic.fill, L("이 말로 채우기"), ink.cardFaint, size = 18.dp, modifier = Modifier.rotate(if (above) 0f else -90f)) { fill(h.fill) } else Spacer(Modifier.width(12.dp))
    }
}

/** 주소로 보이는 글이 복사되어 있을 때만. 내용은 누를 때 읽어요. */
private fun copied(context: android.content.Context): (() -> String?)? {
    if (Build.VERSION.SDK_INT < 31) return null
    val board = context.getSystemService(ClipboardManager::class.java) ?: return null
    val about = board.primaryClipDescription ?: return null
    if (about.classificationStatus != android.content.ClipDescription.CLASSIFICATION_COMPLETE || about.getConfidenceScore(TextClassifier.TYPE_URL) < .7f) return null
    return { board.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim() }
}

private fun suggest(ui: Ui, engine: com.timmnery.enso.Engine, text: String): List<String> {
    if (engine.suggest.isEmpty()) return emptyList()
    val url = engine.suggest.replace("%s", URLEncoder.encode(text, "UTF-8"))
    val body = ui.core.client.fetch(Request(url, connectTimeout = 3L to TimeUnit.SECONDS, readTimeout = 3L to TimeUnit.SECONDS, cookiePolicy = Request.CookiePolicy.OMIT)).use { if (it.status !in 200..299) return emptyList(); it.body.string() }
    val json = Json.parseToJsonElement(body)
    fun words(e: JsonElement?): List<String> = (e as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content ?: ((it as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.content }
    return when (json) { is JsonArray -> words(json.getOrNull(1)); is JsonObject -> words((json["items"] as? JsonArray)?.firstOrNull()); else -> emptyList() }
}

fun copy(ui: Ui, text: String) {
    val c = ui.core.app
    c.getSystemService(ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(L("링크"), text))
    if (Build.VERSION.SDK_INT < 33) ui.browser.note(L("복사했어요"))
}

fun share(context: android.content.Context, text: String, title: String? = null) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text).putExtra(android.content.Intent.EXTRA_SUBJECT, title)
    context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}
