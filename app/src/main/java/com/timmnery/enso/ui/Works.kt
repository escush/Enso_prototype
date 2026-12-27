package com.timmnery.enso.ui

import com.timmnery.enso.L
import com.timmnery.enso.Lang
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mozilla.components.concept.engine.mediasession.MediaSession
import androidx.compose.ui.viewinterop.AndroidView
import com.timmnery.enso.*
import com.timmnery.enso.core.Library
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.WebExtensionAction
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.concept.engine.translate.TranslationError
import mozilla.components.concept.engine.translate.TranslationOptions
import org.mozilla.geckoview.GeckoView

internal val paper @Composable get() = LocalInk.current

// ---- 번역 ----

fun tongue(code: String?) = code?.let { Locale.forLanguageTag(it).getDisplayLanguage(Lang.locale).ifBlank { it } }
/** 번역해서 읽고 싶은 언어. */
fun Ui.mother(): String = browser.local.value.mine.lang.ifEmpty { Lang.phone.language }

/** 이 페이지가 다른 언어로 쓰였고 번역할 수 있는지. */
@Composable
fun foreign(id: String?): Boolean {
    val ui = LocalUi.current; val m = ui.browser.local.collectAsState().value.mine; val mother = ui.mother()
    val able = com.timmnery.enso.Zen.translate.now(); val offer = com.timmnery.enso.Zen.offer.now()
    return able && watch(id, mother, m.never, m.still, offer) { s -> val t = s.tab(id)?.translationsState; val l = t?.translationEngineState?.detectedLanguages; t?.isTranslated == true || (offer && l?.supportedDocumentLang == true && l.documentLangTag?.substringBefore('-').let { it != null && it != mother && it !in m.never } && host(s.tab(id)?.content?.url.orEmpty()) !in m.still) }
}

@Composable
fun ColumnScope.TranslateCard() {
    val ui = LocalUi.current; val ink = paper; val id = currentId() ?: return; val s = ui.core.sessions; val scope = rememberCoroutineScope()
    val t = watch(id) { it.tab(id)?.translationsState } ?: return; val all = watch { it.translationEngine.supportedLanguages }; val can = watch { it.translationEngine.isEngineSupported }
    val page = t.translationEngineState?.detectedLanguages?.documentLangTag; val pair = t.translationEngineState?.requestedTranslationPair
    val from = ui.from ?: pair?.fromLanguage ?: page?.let { p -> all?.fromLanguages?.firstOrNull { it.code == p || it.code == p.substringBefore('-') }?.code }
    val mother = ui.mother(); val to = pair?.toLanguage?.takeIf { t.isTranslated } ?: if (from == mother) "en" else mother
    // 엔진이 답 없이 멈추면 계속 "번역하는 중"에 머물러요. 한참 지나면 다시 눌러 볼 수 있게 풀어요.
    var again by remember { mutableIntStateOf(0) }; var stuck by remember { mutableStateOf(false) }
    LaunchedEffect(t.isTranslateProcessing, again) { stuck = false; if (t.isTranslateProcessing) { delay(120_000L * com.timmnery.enso.SLOW); stuck = true } }
    val busy = t.isTranslateProcessing && !stuck
    CardTitle(L("번역"), L("이 폰 안에서 번역해요. 페이지의 글을 밖으로 보내지 않아요"))
    @Composable fun Lang(code: String?, title: String, list: List<mozilla.components.concept.engine.translate.Language>?, pick: (String) -> Unit) =
        Box(Modifier.weight(1f).height(52.dp).background(ink.cardSoft, RoundedCornerShape(16.dp)).tap(ink.cardText, RoundedCornerShape(16.dp), label = title) {
            ui.sheet = Sheet.Pick(title, list.orEmpty().map { it.code to (tongue(it.code) ?: it.code) }.sortedBy { it.second }.map { (c, n) -> Choice(n, on = c == code) { pick(c); ui.sheet = Sheet.Translate } })
        }, Alignment.Center) { Label(tongue(code) ?: L("언어 고르기"), ink.cardText, weight = FontWeight.Medium) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Lang(from, L("어떤 언어에서"), all?.fromLanguages) { ui.from = it }
        Icon(Ic.forward, ink.cardFaint, 20.dp, modifier = Modifier.padding(0.dp))
        Lang(to, L("어떤 언어로"), all?.toLanguages) { c -> ui.browser.set { it.copy(mine = it.mine.copy(lang = c)) } }
    }
    val wrong = when {
        can == false -> L("이 폰에서는 번역을 쓸 수 없어요")
        stuck -> L("번역이 오래 걸려요. 다시 해 볼까요?")
        t.translationError is TranslationError.LanguageNotSupportedError -> L("이 언어는 번역할 수 없어요")
        t.translationError != null && !t.isTranslated && !busy -> L("번역하지 못했어요. 인터넷에 연결되어 있는지 확인해 주세요")
        else -> null
    }
    Label(wrong ?: if (busy) L("번역하고 있어요. 처음 쓰는 언어는 자료를 받느라 조금 걸려요") else "", if (wrong != null) ink.danger else ink.cardFaint, Modifier.padding(horizontal = 22.dp), size = 13.sp, lines = 2)
    Row(Modifier.fillMaxWidth().padding(18.dp), Arrangement.spacedBy(10.dp)) {
        if (t.isTranslated) Button(L("원문 보기"), Modifier.weight(1f), strong = false) { s.translateRestore(id); ui.sheet = null }
        Button(if (busy) L("번역하는 중") else if (t.isTranslated) L("다시 번역") else L("번역하기"), Modifier.weight(1f), enabled = !busy && from != null && from != to && can != false) { again++; s.translate(id, from!!, to, TranslationOptions()) }
    }
    // 이 언어와 이 사이트를 앞으로 어떻게 할지.
    val m = ui.browser.local.collectAsState().value.mine; val base = from?.substringBefore('-'); val here = host(ui.browser.current?.content?.url.orEmpty())
    fun mine(change: (com.timmnery.enso.Mine) -> com.timmnery.enso.Mine) = ui.browser.set { it.copy(mine = change(it.mine)) }
    if (can != false && base != null && base != mother) Item(L("{0}는 항상 번역", tongue(base))) { Switch(base in m.always) { on -> mine { it.copy(always = if (on) it.always + base else it.always - base, never = it.never - base) }; if (on && !t.isTranslated && !busy) s.translate(id, from, to, TranslationOptions()) } }
    if (here.isNotEmpty() && (base == null || base != mother)) Item(L("이 사이트는 번역하지 않기")) { Switch(here in m.still) { on -> mine { it.copy(still = if (on) it.still + here else it.still - here) }; if (on && t.isTranslated) s.translateRestore(id) } }
    // 폰 안에서 번역할 수 없는 언어일 때만, 눌렀을 때만 구글로 보내요.
    val address = ui.browser.current?.content?.url.orEmpty()
    if (address.startsWith("http") && ui.browser.current?.content?.private != true && (can == false || t.translationError != null || (all != null && page != null && from == null)))
        Item(L("구글 번역으로 보기"), L("이 페이지의 주소를 구글에 보내요"), Ic.globe, onClick = { ui.sheet = null; ui.browser.open("https://translate.google.com/translate?sl=auto&tl=$mother&u=" + android.net.Uri.encode(address)) })
    Item(L("번역 설정"), null, Ic.gear, onClick = { ui.sheet = null; ui.show2(Screen.Speech) })
    Spacer(Modifier.height(10.dp))
    // 번역이 끝나면 카드를 닫아서 바로 읽을 수 있게 해요.
    var was by remember { mutableStateOf(busy) }
    LaunchedEffect(busy, t.isTranslated) { if (was && !busy && t.isTranslated) { scope.launch { delay(250); if (ui.sheet == Sheet.Translate) ui.sheet = null } }; was = busy }
}

/** 고른 글을 번역해요. 글을 앱 안의 작은 페이지에 옮겨 적고 엔진이 그 페이지를 번역하게 해서, 글이 폰 밖으로 나가지 않아요. */
@Composable
fun ColumnScope.WordsCard(s: Sheet.Words) {
    val ui = LocalUi.current; val ink = paper; val core = ui.core; val context = androidx.compose.ui.platform.LocalContext.current
    val all = watch { it.translationEngine.supportedLanguages }; val can = watch { it.translationEngine.isEngineSupported }; val mother = ui.mother()
    LaunchedEffect(Unit) { if (all == null) core.tongue.look() }
    var out by remember(s) { mutableStateOf<String?>(null) }; var wrong by remember(s) { mutableStateOf<String?>(null) }; var from by remember(s) { mutableStateOf(s.from) }
    var ready by remember(s) { mutableStateOf(false) }; var round by remember(s) { mutableIntStateOf(0) }
    val to = s.to ?: if (from != null && from?.substringBefore('-') == mother) "en" else mother
    val id = remember(s) { core.page.ticket() }
    val session = remember(s) { core.engine.createSession(private = false).also { it.settings.historyTrackingDelegate = null } }
    // 화면 뒤에서 도는 페이지. 글과 언어를 알려 주면 번역한 글을 돌려줘요.
    LaunchedEffect(s) {
        core.page.words.collect { o -> if (o.optInt("id") == id) when (o.optString("step")) {
            "ready" -> { if (from == null) { val page = ui.browser.live(ui.browser.glance.value ?: ui.browser.current?.id.orEmpty())?.translationsState?.translationEngineState?.detectedLanguages?.documentLangTag
                from = com.timmnery.enso.core.Words.language(s.text, o.optString("lang"), o.optBoolean("sure"), page) }; ready = true }
            "text" -> { out = o.optString("text").trim(); wrong = null }
        } }
    }
    LaunchedEffect(s) {
        val base = core.boosts.base; if (base == null) { wrong = L("번역을 준비하지 못했어요. 엔소를 껐다가 다시 켜 주세요"); return@LaunchedEffect }
        session.loadUrl(base + "words.html#id=$id&from=${s.from.orEmpty()}&text=" + android.net.Uri.encode(s.text))
    }
    LaunchedEffect(ready, all, round) {
        if (!ready || all == null) return@LaunchedEffect
        val a = com.timmnery.enso.core.Words.match(from, all.fromLanguages.orEmpty().map { it.code }); val z = com.timmnery.enso.core.Words.match(to, all.toLanguages.orEmpty().map { it.code })
        when { from == null -> wrong = L("어떤 언어인지 모르겠어요. 위에서 골라 주세요"); a == null || z == null -> wrong = L("이 언어는 번역할 수 없어요"); a == z -> out = s.text; else -> { wrong = null; from = a; session.requestTranslate(a, z, TranslationOptions()); delay(90_000L * com.timmnery.enso.SLOW); if (out == null && wrong == null) wrong = L("번역이 오래 걸려요. 다시 해 볼까요?") } }
    }
    DisposableEffect(session) {
        // 페이지가 막 열렸을 때는 엔진이 준비가 덜 되어 한 번 실패할 수 있어서, 한 번은 조용히 다시 해요.
        val watch = object : mozilla.components.concept.engine.EngineSession.Observer {
            override fun onTranslateException(operation: mozilla.components.concept.engine.translate.TranslationOperation, translationError: TranslationError) {
                if (operation != mozilla.components.concept.engine.translate.TranslationOperation.TRANSLATE || out != null) return
                if (round == 0) core.scope.launch { delay(900); round = 1 } else wrong = if (translationError is TranslationError.LanguageNotSupportedError) L("이 언어는 번역할 수 없어요") else L("번역하지 못했어요. 인터넷에 연결되어 있는지 확인해 주세요")
            }
        }
        session.register(watch); onDispose { session.unregister(watch); session.close() }
    }
    CardTitle(L("번역"), L("이 폰 안에서 번역해요. 고른 글을 밖으로 보내지 않아요"))
    @Composable fun Lang(code: String?, title: String, list: List<mozilla.components.concept.engine.translate.Language>?, pick: (String) -> Sheet) =
        Box(Modifier.weight(1f).height(48.dp).background(ink.cardSoft, RoundedCornerShape(16.dp)).tap(ink.cardText, RoundedCornerShape(16.dp), label = title) {
            ui.sheet = Sheet.Pick(title, list.orEmpty().map { it.code to (tongue(it.code) ?: it.code) }.sortedBy { it.second }.map { (c, n) -> Choice(n, on = c == code) { ui.sheet = pick(c) } })
        }, Alignment.Center) { Label(tongue(code) ?: L("언어 고르기"), ink.cardText, weight = FontWeight.Medium) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Lang(from, L("어떤 언어에서"), all?.fromLanguages) { s.copy(from = it) }
        Icon(Ic.forward, ink.cardFaint, 20.dp)
        Lang(to, L("어떤 언어로"), all?.toLanguages) { s.copy(from = from, to = it) }
    }
    val bad = if (can == false) L("이 폰에서는 번역을 쓸 수 없어요") else wrong
    Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 132.dp, max = 420.dp)) {
        // 엔진은 화면에 그려지는 글만 번역해요. 그래서 진짜로 그리되, 바로 위를 결과 글이 덮어요.
        val view = remember { core.page(context).also { gecko(it.asView())?.run { setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW); autofillEnabled = false; isFocusable = false } } }
        AndroidView({ view.asView() }, Modifier.matchParentSize())
        DisposableEffect(session) { view.render(session); onDispose { view.release() } }
        Column(Modifier.fillMaxWidth().heightIn(min = 132.dp).background(ink.card).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 10.dp)) {
            Label(s.text, ink.cardFaint, size = 13.5.sp, lines = 3); Spacer(Modifier.height(10.dp))
            if (bad != null && out == null) Label(bad, ink.danger, size = 14.sp, lines = 3)
            else if (out == null) Label(L("번역하고 있어요. 처음 쓰는 언어는 자료를 받느라 조금 걸려요"), ink.cardFaint, size = 14.sp, lines = 3)
            else androidx.compose.foundation.text.selection.SelectionContainer { androidx.compose.foundation.text.BasicText(out!!, style = TextStyle(color = ink.cardText, fontSize = 16.5.sp, lineHeight = 25.sp)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(18.dp), Arrangement.spacedBy(10.dp)) {
        if (bad != null && out == null && can != false) Button(L("다시 시도"), Modifier.weight(1f), strong = false) { ui.sheet = s.copy(turn = s.turn + 1) }
        Button(L("복사"), Modifier.weight(1f), enabled = out != null) { copy(ui, out!!); ui.sheet = null }
    }
}

// ---- 동영상 ----

val RATES = listOf(.5f, 1f, 1.25f, 1.5f, 2f)
fun rate(r: Float) = (if (r % 1f == 0f) "${r.toInt()}" else "$r") + L("배")
fun time(s: Double) = s.toInt().let { if (it >= 3600) "%d:%02d:%02d".format(it / 3600, it / 60 % 60, it % 60) else "%d:%02d".format(it / 60, it % 60) }

/** 전체 화면 동영상의 손놀림. 왼쪽 위아래는 밝기, 오른쪽 위아래는 소리, 옆으로는 앞뒤로 가기예요. */
@Stable
class Cinema(val ui: Ui, val activity: android.app.Activity, val fast: ((Boolean) -> Unit)? = null, private val move: (Float) -> Unit = { ui.core.page.tell("media", "op" to "by", "value" to it) }) {
    var word by mutableStateOf<String?>(null)
    var tools by mutableIntStateOf(0)
    var locked by mutableStateOf(false)
    val sound: AudioManager = activity.getSystemService(AudioManager::class.java)
    fun by(s: Float) = move(s)
    fun light(v: Float) { activity.window.attributes = activity.window.attributes.apply { screenBrightness = v } }
    fun light(): Float = activity.window.attributes.screenBrightness.takeIf { it >= 0 } ?: runCatching { android.provider.Settings.System.getInt(activity.contentResolver, "screen_brightness") / 255f }.getOrDefault(.5f)
}

fun Modifier.cinema(c: Cinema, own: Boolean): Modifier = pointerInput(c, own) {
    var last = 0L; var spot = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(false, PointerEventPass.Initial); val from = down.position
        val born = System.currentTimeMillis(); var kind = if (c.locked) 9 else 0; var at = 0f; var value = 0f; val slop = viewConfiguration.touchSlop * 1.6f
        if (c.locked) down.consume()
        var end = from; var many = false
        while (true) {
            // 꾹 누르고 있는 동안은 두 배로 빨라요.
            val e = if (c.fast == null || kind != 0 || many) awaitPointerEvent(PointerEventPass.Initial)
                else withTimeoutOrNull((480 - (System.currentTimeMillis() - born)).coerceAtLeast(1)) { awaitPointerEvent(PointerEventPass.Initial) } ?: run { kind = 4; c.fast.invoke(true); c.word = L("{0}로 보는 중", rate(2f)); null } ?: continue
            if (e.changes.size > 1) many = true
            val p = e.changes.firstOrNull { it.id == down.id } ?: break; end = p.position
            if (c.locked) { p.consume(); if (!p.pressed) { c.tools++; break }; continue }
            val d = p.position - from
            if (kind == 0 && !many && d.getDistance() > slop) {
                // 위아래 끝은 시스템 쓸기와 재생 막대 자리라서 건드리지 않아요.
                val edge = from.y < size.height * .08f || from.y > size.height * .82f
                kind = if (edge) -1 else if (abs(d.x) > abs(d.y) * 1.5f) 3 else if (abs(d.y) > abs(d.x) * 1.5f) (if (from.x < size.width / 2) 1 else 2) else -1
                at = if (kind == 3) p.position.x else p.position.y
                value = when (kind) { 1 -> c.light(); 2 -> c.sound.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / c.sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC); else -> 0f }
            }
            if (kind > 0) {
                p.consume()
                when (kind) {
                    1 -> { val v = (value + (at - p.position.y) / (size.height * .7f)).coerceIn(.01f, 1f); c.light(v); c.word = L("밝기 {0}%", (v * 100).toInt()) }
                    2 -> { val v = (value + (at - p.position.y) / (size.height * .7f)).coerceIn(0f, 1f); c.sound.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * c.sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0); c.word = L("소리 {0}%", (v * 100).toInt()) }
                    3 -> { value = (p.position.x - at) / size.width * 90; c.word = (if (value >= 0) "+" else "−") + time(abs(value).toDouble()) }
                }
            }
            if (!p.pressed) break
        }
        if (kind == 3 && abs(value) >= 1) c.by(value)
        if (kind == 4) c.fast?.invoke(false)
        if (kind > 0) c.word = null
        if (kind == 0 && !many) {
            val now = System.currentTimeMillis(); val third = size.width / 3f
            if (!own && now - last < 320 && (end - spot).getDistance() < 90.dp.toPx() && (end.x < third || end.x > size.width - third)) { val s = if (end.x < third) -10f else 10f; c.by(s); c.word = if (s > 0) L("+10초") else L("−10초"); last = 0 } else last = now
            spot = end; c.tools++
        }
    }
}

@Composable
fun BoxScope.CinemaTools(c: Cinema) {
    val scope = rememberCoroutineScope(); val page = c.ui.core.page; var show by remember { mutableStateOf(false) }; var now by remember { mutableStateOf<Playing?>(null) }
    LaunchedEffect(c.tools) { if (c.tools == 0) return@LaunchedEffect; show = true; if (now == null) now = page.media(); delay(3_200L * SLOW); show = false }
    LaunchedEffect(c.word) { if (c.word?.endsWith(L("초")) == true) { delay(700); c.word = null } }
    DisposableEffect(Unit) { onDispose { c.light(-1f) } }
    val dark = Color(0xCC1B1B1E)
    c.word?.let { Label(it, Color.White, Modifier.align(Alignment.Center).background(dark, RoundedCornerShape(16.dp)).padding(horizontal = 22.dp, vertical = 12.dp), size = 18.sp, weight = FontWeight.SemiBold) }
    if (show) Row(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(top = 14.dp).background(dark, CircleShape).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!c.locked) {
            val r = now?.rate ?: 1f
            Label(rate(r), Color.White, Modifier.tap(Color.White, CircleShape, label = L("빠르기")) { c.tools++; scope.launch { now = page.media("rate", RATES[(RATES.indexOf(r) + 1).coerceAtLeast(0) % RATES.size]) ?: now } }.padding(horizontal = 14.dp, vertical = 11.dp), size = 14.sp, weight = FontWeight.SemiBold)
            IconButton(Ic.repeat, L("반복"), if (now?.loop == true) Color(0xFFFFC38F) else Color.White) { c.tools++; scope.launch { now = page.media("loop", now?.loop != true) ?: now } }
        }
        IconButton(Ic.lock, if (c.locked) L("터치 잠금 풀기") else L("터치 잠금"), if (c.locked) Color(0xFFFFC38F) else Color.White) { c.locked = !c.locked; c.tools++ }
    }
}

// ---- 플렉스 모드 ----

/** 폰을 가로로 반쯤 접어 세우고 영상을 보는 중이면, 접힌 곳. 위에는 페이지, 아래에는 조작판이 나와요. */
@Composable
fun flexed(): android.graphics.Rect? {
    val ui = LocalUi.current; val id = currentId(); val hinge = ui.hinge
    val film = watch(id) { s -> s.tab(id)?.let { t -> t.content.fullScreen || t.mediaSessionState?.playbackState.let { it == MediaSession.PlaybackState.PLAYING || it == MediaSession.PlaybackState.PAUSED } } == true }
    val typing by remember { derivedStateOf { ui.board.page > 0 } }
    return hinge?.takeIf { film && !ui.flat && !typing }
}

@Composable
fun FlexPanel(modifier: Modifier) {
    val ui = LocalUi.current; val page = ui.core.page; val id = currentId(); val scope = rememberCoroutineScope(); val activity = LocalStage.current
    var now by remember(id) { mutableStateOf<Playing?>(null) }; var pull by remember(id) { mutableStateOf<Float?>(null) }
    LaunchedEffect(id) { while (true) { page.media(player = ui.player != null)?.let { now = it }; delay(500) } }
    fun ask(op: String, value: Any? = null) { scope.launch { now = page.media(op, value, ui.player != null) ?: now } }
    val title = watch(id) { it.tab(id)?.content?.title }.orEmpty(); val white = Color.White; val soft = white.copy(alpha = .56f); val sound = remember { activity.getSystemService(AudioManager::class.java) }
    val most = remember { sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }; var loud by remember { mutableFloatStateOf(sound.getStreamVolume(AudioManager.STREAM_MUSIC) / most.toFloat()) }
    val p = now; val long = p?.length?.takeIf { it.isFinite() && it > 0 } ?: 0.0
    CompositionLocalProvider(LocalInk provides Ink(true, white, white)) {
        Box(modifier.background(Color(0xFF0E0E10)).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) {
            IconButton(Ic.close, L("조작판 닫기"), soft, Modifier.align(Alignment.TopEnd).padding(6.dp), size = 20.dp) { ui.flat = true }
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Label(title, white, Modifier.padding(horizontal = 30.dp), size = 15.sp, weight = FontWeight.Medium)
                Spacer(Modifier.height(18.dp))
                if (long > 0 || p == null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val at = pull?.let { it * long } ?: p?.at ?: 0.0
                    Label(if (p == null) "" else time(at), soft, Modifier.width(58.dp), size = 13.sp)
                    Slider((if (long > 0) at / long else 0.0).toFloat().coerceIn(0f, 1f), { pull = it }, Modifier.weight(1f)) { pull?.let { ask("to", it * long) }; pull = null }
                    Label(if (p == null) "" else time(long), soft, Modifier.width(58.dp), size = 13.sp, align = androidx.compose.ui.text.style.TextAlign.End)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.Center, Alignment.CenterVertically) {
                    Label("−10", white, Modifier.tap(white, CircleShape, label = L("10초 뒤로")) { ask("by", -10) }.padding(horizontal = 20.dp, vertical = 16.dp), size = 18.sp, weight = FontWeight.Medium)
                    Box(Modifier.padding(horizontal = 22.dp).size(72.dp).clip(CircleShape).background(white).tap(Color.Black, CircleShape, label = if (p?.playing == true) L("멈추기") else L("재생")) { ask("toggle") }, Alignment.Center) { Icon(if (p?.playing == true) Ic.pause else Ic.play, Color.Black, 30.dp) }
                    Label("+10", white, Modifier.tap(white, CircleShape, label = L("10초 앞으로")) { ask("by", 10) }.padding(horizontal = 20.dp, vertical = 16.dp), size = 18.sp, weight = FontWeight.Medium)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label(rate(p?.rate ?: 1f), white, Modifier.tap(white, CircleShape, label = L("빠르기")) { ask("rate", RATES[(RATES.indexOf(p?.rate ?: 1f) + 1).coerceAtLeast(0) % RATES.size]) }.padding(horizontal = 12.dp, vertical = 12.dp), size = 14.sp, weight = FontWeight.Medium)
                    IconButton(Ic.repeat, L("반복"), if (p?.loop == true) Color(0xFFFFC38F) else white, size = 20.dp) { ask("loop", p?.loop != true) }
                    Spacer(Modifier.width(10.dp)); Icon(Ic.sound, soft, 18.dp, L("소리 크기")); Spacer(Modifier.width(10.dp))
                    Slider(loud, { v -> loud = v; sound.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * most), 0) }, Modifier.weight(1f))
                    if (ui.full) IconButton(Ic.down, if (ui.player != null) L("플레이어 끝내기") else L("전체 화면 끝내기"), white, size = 20.dp) { activity.leaveFullscreen() }
                }
            }
        }
    }
}

// ---- 이미지 모아 보기 ----

private val shots = object : android.util.LruCache<String, ImageBitmap>(48 * 1024) { override fun sizeOf(k: String, v: ImageBitmap) = v.width * v.height * 4 / 1024 }

@Composable
private fun shot(url: String, page: String?, private: Boolean, side: Int): State<ImageBitmap?> {
    val core = LocalUi.current.core; val key = "$side$url"
    return produceState(shots.get(key), url) {
        if (value == null) value = withContext(Dispatchers.IO) { runCatching { val (b, _) = core.shelf.bytes(url, page, private); sized(b, side)?.asImageBitmap() }.getOrNull() }?.also { shots.put(key, it) }
    }
}
/** 앱이 뒤로 가면 화면에 그리려고 들고 있던 그림을 내려놔요. */
fun forget() { shots.evictAll(); art.evictAll(); unshot() }
private fun sized(b: ByteArray, side: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
    var n = 1; while (maxOf(o.outWidth, o.outHeight) / n > side * 1.6) n *= 2
    return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = n })
}

@Composable
fun ImagesScreen(all: List<Picture>) {
    val ui = LocalUi.current; val ink = paper; val core = ui.core; val tab = ui.browser.current; val page = tab?.content?.url; val private = tab?.content?.private == true
    var on by remember { mutableStateOf(setOf<String>()) }; var open by remember { mutableIntStateOf(-1) }
    fun zip(urls: List<String>) { ui.browser.note(L("ZIP 파일을 만들고 있어요")); core.scope.launch { val n = runCatching { core.shelf.zip(urls, tab?.content?.title.orEmpty(), page, private) }.getOrElse { Log.w(it); 0 }; ui.browser.note(if (n == 0) L("저장하지 못했어요") else L("이미지 {0}장을 ZIP으로 저장했어요", n)) } }
    fun save(urls: List<String>) { core.scope.launch { var ok = 0; urls.forEach { u -> runCatching { core.shelf.picture(u, page, private) }.onSuccess { ok++ }.onFailure { Log.w(it) } }; ui.browser.note(if (ok == urls.size) L("이미지 {0}장을 저장했어요", ok) else if (ok == 0) L("저장하지 못했어요") else L("{0}장 중 {1}장을 저장했어요", urls.size, ok)) }; on = emptySet() }
    Box(Modifier.fillMaxSize()) {
        Frame(if (on.isEmpty()) L("이미지 {0}장", all.size) else L("{0}장 고름", on.size), trailing = { Button(if (on.isEmpty()) L("모두 저장") else L("저장"), Modifier.padding(end = 10.dp), strong = on.isNotEmpty()) {
            val some = all.map { it.url }.filter { on.isEmpty() || it in on }
            if (some.size < 2) save(some) else ui.sheet = Sheet.Pick(L("이미지 {0}장", some.size), listOf(Choice(L("한 장씩 저장"), Ic.photos) { save(some) }, Choice(L("ZIP 파일 하나로 저장"), Ic.file) { zip(some) }))
        } }) {
            LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(all, key = { it.url }) { p ->
                    val i by shot(p.url, page, private, 320); val me = p.url in on
                    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(ink.cardSoft).tap(ink.cardText, RoundedCornerShape(12.dp), label = L("이미지")) { open = all.indexOf(p) }) {
                        i?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        Box(Modifier.align(Alignment.TopEnd).tap(Color.White, CircleShape, label = if (me) L("고르기 취소") else L("고르기")) { on = if (me) on - p.url else on + p.url }.padding(7.dp).size(22.dp).background(if (me) ink.accentOnCard else Color.Black.copy(alpha = .28f), CircleShape).border(1.5.dp, Color.White, CircleShape), Alignment.Center) { if (me) Icon(Ic.check, if (ink.accentOnCard.lum() > .55f) Color.Black else Color.White, 14.dp, weight = 2.6f) }
                    }
                }
            }
        }
        if (open >= 0) {
            BackHandler { open = -1 }
            val at = rememberPagerState(open) { all.size }; var big by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                HorizontalPager(at, Modifier.fillMaxSize(), userScrollEnabled = !big) { n ->
                    val i by shot(all[n].url, page, private, 2000); var zoom by remember { mutableFloatStateOf(1f) }; var move by remember { mutableStateOf(Offset.Zero) }
                    if (n == at.currentPage) SideEffect { big = zoom > 1.02f }
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(false); do { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.changes.size > 1 || zoom > 1.02f) {
                        val a = e.changes.filter { it.pressed }; if (a.size > 1) { val d = (a[0].position - a[1].position).getDistance(); val q = (a[0].previousPosition - a[1].previousPosition).getDistance(); if (q > 0) zoom = (zoom * d / q).coerceIn(1f, 6f) }
                        if (a.isNotEmpty()) move += a.map { it.position - it.previousPosition }.reduce { x, y -> x + y } / a.size.toFloat()
                        if (zoom <= 1.02f) move = Offset.Zero; e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed }) } }, Alignment.Center) {
                        i?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = move.x; translationY = move.y }, contentScale = ContentScale.Fit) } ?: Label(L("불러오는 중"), Color.White.copy(alpha = .6f))
                    }
                }
                Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(Ic.close, L("닫기"), Color.White) { open = -1 }; Label("${at.currentPage + 1} / ${all.size}", Color.White, Modifier.weight(1f), size = 14.sp)
                    IconButton(Ic.search, L("이미지로 검색"), Color.White) { val u = all[at.currentPage].url; ui.screens.clear(); ui.browser.open(lens(u)) }
                    IconButton(Ic.download, L("저장"), Color.White) { save(listOf(all[at.currentPage].url)) }
                }
            }
        }
    }
}
fun lens(url: String) = "https://lens.google.com/uploadbyurl?url=${java.net.URLEncoder.encode(url, "UTF-8")}"

// ---- 메모 ----

@Composable
fun ColumnScope.MemoCard() {
    val ui = LocalUi.current; val b = ui.browser; val ink = paper; val local by b.local.collectAsState(); val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(ui.jot)) }; var old by remember { mutableStateOf<String?>(null) }
    fun keep() { val t = text.text.trim(); if (t.isEmpty()) return; val m = Memo(old ?: Library.newFolderId(), t, System.currentTimeMillis(), if (old == null) b.current?.content?.takeIf { !it.private }?.url else local.memos.firstOrNull { it.id == old }?.url); b.set { l -> l.copy(memos = listOf(m) + l.memos.filter { it.id != m.id }) }; text = androidx.compose.ui.text.input.TextFieldValue(""); ui.jot = ""; old = null }
    CardTitle(L("메모"))
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(ink.cardSoft, RoundedCornerShape(16.dp))) {
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            if (text.text.isEmpty()) Label(L("적어 두거나, 자주 쓰는 문장을 넣어 두세요"), ink.cardFaint, lines = 2)
            BasicTextField(text, { text = it; ui.jot = it.text }, Modifier.fillMaxWidth().heightIn(min = 44.dp, max = 160.dp), textStyle = TextStyle(color = ink.cardText, fontSize = 15.sp, lineHeight = 22.sp), cursorBrush = SolidColor(ink.accentOnCard))
        }
        Row(Modifier.fillMaxWidth().padding(6.dp), Arrangement.End) { Label(if (old == null) L("담기") else L("고치기"), ink.accentOnCard.copy(alpha = if (text.text.isBlank()) .35f else 1f), Modifier.tap(ink.cardText, enabled = text.text.isNotBlank()) { keep() }.padding(horizontal = 14.dp, vertical = 9.dp), weight = FontWeight.SemiBold) }
    }
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 340.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(local.memos, key = { it.id }) { m ->
            Item(m.text, null, onClick = {
                ui.sheet = Sheet.Pick(m.text.take(40), listOfNotNull(
                    if (b.current != null) Choice(L("페이지 입력칸에 넣기"), Ic.edit) { ui.core.scope.launch { if (!ui.core.page.insert(m.text)) b.note(L("먼저 페이지의 입력칸을 눌러 주세요")) } } else null,
                    Choice(L("복사"), Ic.copy) { copy(ui, m.text) }, Choice(L("고치기"), Ic.memo) { ui.jot = m.text; b.set { l -> l.copy(memos = l.memos - m) }; ui.sheet = Sheet.Memos },
                    m.url?.let { u -> Choice(L("적었던 페이지 열기"), Ic.globe) { b.open(u) } },
                    Choice(L("삭제"), Ic.trash) { b.set { l -> l.copy(memos = l.memos - m) }; b.note(L("메모를 지웠어요")) { b.set { l -> l.copy(memos = listOf(m) + l.memos) } } }))
            })
        }
    }
    Spacer(Modifier.height(6.dp))
}

// ---- 소리내어 읽기 ----

@Composable
fun SpeakBar(up: Dp, slide: Dp) {
    val ui = LocalUi.current; val ink = paper; val v = ui.core.voice; val n = v.now.collectAsState().value ?: return
    Box(Modifier.fillMaxSize().over(low = up, gap = 12.dp).padding(horizontal = 14.dp).graphicsLayer { translationY = ui.hide * slide.toPx() }, Alignment.BottomCenter) {
        Row(Modifier.shadow(14.dp, CircleShape).background(ink.card, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.prev, L("이전 문단"), ink.cardText, size = 18.dp) { v.step(-1) }
            IconButton(if (n.playing) Ic.pause else Ic.play, if (n.playing) L("멈춤") else L("읽기"), ink.cardText) { v.toggle() }
            IconButton(Ic.next, L("다음 문단"), ink.cardText, size = 18.dp) { v.step(1) }
            Label(rate(n.rate), ink.cardText, Modifier.tap(ink.cardText, CircleShape, label = L("읽는 빠르기")) { val all = listOf(1f, 1.25f, 1.5f, 2f, .75f); v.rate(all[(all.indexOf(n.rate) + 1) % all.size]) }.padding(horizontal = 12.dp, vertical = 10.dp), size = 14.sp, weight = FontWeight.Medium)
            IconButton(Ic.close, L("그만 읽기"), ink.cardFaint, size = 18.dp) { v.stop() }
        }
    }
    // 다른 탭으로 가거나 다른 페이지를 열면 그만 읽어요.
    val id = currentId(); val url = watch(n.tab) { it.tab(n.tab)?.content?.url?.substringBefore('#') }
    var first by remember(n.tab) { mutableStateOf(url) }
    LaunchedEffect(id, url) { if (id != n.tab || url != first) v.stop() }
}

// ---- 화면 필터와 글자 크기 ----

/** 화면을 더 어둡거나 따뜻하게. 손가락은 그대로 지나가요. */
@Composable
fun Shade(m: Mine) {
    if (m.warm) Box(Modifier.fillMaxSize().background(Color(0xFFFF8F1F).copy(alpha = .16f)))
    if (m.filter > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = m.filter / 100f)))
}

@Composable
fun ColumnScope.FilterCard() {
    val ui = LocalUi.current; val b = ui.browser; val ink = paper; val local by b.local.collectAsState(); val m = local.mine
    CardTitle(L("화면 필터"), L("밤에 눈이 덜 부시게 해요"))
    Row(Modifier.padding(horizontal = 22.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.sun, ink.cardFaint, 20.dp); Slider(1f - m.filter / 80f, { v -> b.set { it.copy(mine = it.mine.copy(filter = ((1 - v) * 16).toInt() * 5)) } }, Modifier.weight(1f).padding(start = 14.dp)) }
    Item(L("따뜻한 색")) { Switch(m.warm) { on -> b.set { it.copy(mine = it.mine.copy(warm = on)) } } }
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.End) { Button(L("필터 끄기"), strong = false) { b.set { it.copy(mine = it.mine.copy(filter = 0, warm = false)) }; ui.sheet = null } }
}

/** 지금 보는 웹사이트와, 비밀 탭인지. 설정 화면에서 열었으면 null이에요. */
@Composable
private fun here(): Pair<String, Boolean>? {
    val ui = LocalUi.current; val id = currentId(); val c = watch(id) { it.tab(id)?.content?.let { c -> c.url to c.private } } ?: return null
    return c.takeIf { ui.screens.isEmpty() && it.first.startsWith("http") }?.let { com.timmnery.enso.host(it.first) to it.second }
}

/** 크기 하나. 끄는 동안에는 숫자만 바뀌고, 손을 떼면 페이지에 적용해요. */
@Composable
private fun Dial(name: String, now: Int, low: Int, high: Int, more: @Composable RowScope.() -> Unit = {}, set: (Int) -> Unit) {
    val ink = LocalInk.current; var at by remember(now) { mutableIntStateOf(now) }
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 10.dp).heightIn(min = 36.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Label(name, ink.cardText, Modifier.weight(1f)); more(); Label("$at%", ink.cardText, weight = FontWeight.Medium) }
    Slider((at - low) / (high - low).toFloat(), { v -> at = low + (v * (high - low) / 5).roundToInt() * 5 }, Modifier.fillMaxWidth().padding(horizontal = 22.dp)) { if (at != now) set(at) }
}

/** 크기와 글꼴: 페이지 전체의 크기, 글자만의 크기, 글꼴을 따로 바꿔요. */
@Composable
fun ColumnScope.SizeCard() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val m = local.mine; val boosts = ui.core.boosts
    val at = here(); val site = at?.first; var turn by remember { mutableIntStateOf(0) }; var only by remember(site) { mutableStateOf(site != null && boosts.zoomed(site, at.second)) }
    val text = if (m.text == 0) 100 else m.text
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    CardTitle(L("크기와 글꼴"))
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        if (at == null) Box(Modifier.fillMaxWidth().height(84.dp).padding(horizontal = 22.dp).background(ink.cardSoft, RoundedCornerShape(16.dp)), Alignment.Center) { Label(L("가나다라 Abc 123"), ink.cardText, size = (16f * text / 100 * m.page / 100).sp) }
        key(turn) { Dial(L("페이지 크기"), if (only && site != null) boosts.zoom(site, at.second) else m.page, 50, 200) { v -> if (only && site != null) { boosts.zoom(site, v, at.second); turn++ } else set { it.copy(page = v) } } }
        if (site != null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) { Chips(listOf(false to L("모든 사이트"), true to L("{0}만", site)), only) { yes -> only = yes; if (!yes) boosts.zoom(site, null, at.second) } }
        Dial(L("글자 크기"), text, 80, 200, { if (m.text == 0) Label(L("폰 설정"), ink.cardFaint, size = 13.sp) }) { v -> set { it.copy(text = v) } }
        Label(L("글꼴"), ink.cardText, Modifier.padding(start = 22.dp, top = 14.dp, bottom = 10.dp))
        Fonts(m.face)
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 18.dp), Arrangement.spacedBy(10.dp)) {
            Button(L("처음대로"), Modifier.weight(1f), strong = false) { only = false; site?.let { boosts.zoom(it, null, at.second) }; set { it.copy(page = 100, text = 100, face = "") } }
            Button(L("완료"), Modifier.weight(1f)) { ui.sheet = null }
        }
    }
}

/** 웹페이지에 쓸 글꼴 고르기. 가지고 있는 글꼴 파일을 넣을 수 있어요. */
@Composable
private fun Fonts(now: String) {
    val ui = LocalUi.current; val b = ui.browser; val faces = ui.core.faces; val scope = rememberCoroutineScope(); var all by remember { mutableStateOf(faces.all()) }
    fun use(name: String) { b.set { it.copy(mine = it.mine.copy(face = name)) }; if (faces.late(name)) b.note(L("엔소를 껐다 켜면 글꼴이 바뀌어요")) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch { val n = faces.add(u); all = faces.all(); if (n == null) b.note(L("TTF나 OTF 글꼴 파일을 골라 주세요")) else use(n) } }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Chips(listOf("" to L("사이트 글꼴"), "@sans" to L("고딕")) + (if (faces.serif != null) listOf("@serif" to L("명조")) else emptyList()) + all.map { it to it }, now, ::use)
        IconButton(Ic.plus, L("글꼴 파일 넣기"), LocalInk.current.cardText, box = 36.dp, size = 20.dp) { pick.call(arrayOf("*/*"), b) }
        if (now in all) IconButton(Ic.trash, L("‘{0}’ 지우기", now), LocalInk.current.cardFaint, box = 36.dp, size = 18.dp) { faces.drop(now); all = faces.all(); use("") }
    }
}

/** 어두운 페이지: 모든 사이트에 한 번에, 또는 지금 사이트만. */
@Composable
fun ColumnScope.NightCard() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val local by b.local.collectAsState(); val n = local.night; val at = here(); val site = at?.first
    val all by core.dusk.collectAsState(); var turn by remember { mutableIntStateOf(0) }
    CardTitle(L("어두운 페이지"), L("사진과 영상은 그대로 두고 배경과 글자만 어둡게 바꿔요. 이미 어두운 사이트는 건드리지 않아요."))
    Item(L("모든 사이트")) { Switch(n.on) { on -> b.set { it.copy(night = it.night.copy(on = on)) } } }
    // 꺼져 있을 때도 자리는 그대로 둬요. 카드의 높이가 바뀌면 누르던 스위치가 손가락 밑에서 움직여요.
    Box(Modifier.alpha(if (n.on) 1f else .35f)) { Item(L("밝은 화면일 때는 쉬기"), L("폰이나 엔소가 어두운 화면일 때만 페이지도 어두워져요")) { Switch(n.rest) { on -> if (n.on) b.set { it.copy(night = it.night.copy(rest = on)) } } } }
    if (site != null) key(turn, all) { Item(L("이 사이트"), site) { Switch(core.boosts.dark(site, all)) { on -> core.boosts.dark(site, on, at.second); turn++ } } }
    Row(Modifier.fillMaxWidth().padding(18.dp), Arrangement.End) { Button(L("완료")) { ui.sheet = null } }
}

// ---- 확장 프로그램 ----

/** 설치한 확장의 버튼들. 누르면 PC에서처럼 확장의 작은 창이 열려요. */
@Composable
fun ColumnScope.ExtrasCard() {
    val ui = LocalUi.current; val ink = paper; val id = currentId(); val px = androidx.compose.ui.platform.LocalDensity.current.run { 26.dp.roundToPx() }
    val all = watch { s -> s.extensions.values.filter { it.enabled && !it.isBuiltIn && (it.browserAction ?: it.pageAction) != null }.map { it.id to (it.name ?: it.id) } }
    CardTitle(L("확장 프로그램"))
    if (all.isEmpty()) Label(L("아직 설치한 확장이 없어요"), ink.cardFaint, Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
    LazyVerticalGrid(GridCells.Fixed(columns()), Modifier.weight(1f, fill = false).heightIn(max = 340.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
        items(all, key = { it.first }) { (ext, name) ->
            val action = watch(ext, id) { s -> val base = s.extensions[ext]; val own = id?.let { s.tab(it)?.extensionState?.get(ext) }; base?.browserAction?.copyWithOverride(own?.browserAction) ?: base?.pageAction?.copyWithOverride(own?.pageAction) } ?: return@items
            val icon by produceState<ImageBitmap?>(null, action.loadIcon) { value = runCatching { action.loadIcon?.invoke(px)?.asImageBitmap() }.getOrNull() }
            Tile(Ic.puzzle, name, Modifier.tap(ink.cardText, RoundedCornerShape(16.dp), label = name) { ui.sheet = null; action.onClick() }, face = icon?.let { i -> { Image(i, null, Modifier.size(26.dp)) } },
                badge = action.badgeText?.takeIf { it.isNotBlank() }?.let { t -> { Label(t, Color.White, Modifier.align(Alignment.TopEnd).offset(8.dp, (-5).dp).background(Color(action.badgeBackgroundColor?.takeIf { it != 0 } ?: 0xFF5A5A62.toInt()), CircleShape).padding(horizontal = 5.dp), size = 10.sp) } })
        }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.End) { Button(if (all.isEmpty()) L("확장 찾아보기") else L("확장 관리"), strong = all.isEmpty()) { ui.show(Screen.Addons) } }
}

/** 확장의 작은 창. */
@Composable
fun PopupCard(ext: String) {
    val ui = LocalUi.current; val ink = paper; val context = androidx.compose.ui.platform.LocalContext.current; val store = ui.core.store
    val session = watch(ext) { it.extensions[ext]?.popupSession }; val name = watch(ext) { it.extensions[ext]?.name }.orEmpty()
    Row(Modifier.fillMaxWidth().height(46.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Label(name, ink.cardText, Modifier.weight(1f), size = 14.sp, weight = FontWeight.Medium); IconButton(Ic.close, L("닫기"), ink.cardFaint, size = 18.dp) { ui.sheet = null } }
    val high = (LocalConfiguration.current.screenHeightDp * .62f).dp.coerceAtMost(560.dp)
    if (session != null) {
        val view = remember { ui.core.page(context).also { gecko(it.asView())?.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW) } }
        AndroidView({ view.asView() }, Modifier.fillMaxWidth().height(high))
        DisposableEffect(session) { view.render(session); onDispose { view.release(); store.dispatch(WebExtensionAction.UpdatePopupSessionAction(ext, popupSession = null)); session.close() } }
    } else Spacer(Modifier.height(high))
}
