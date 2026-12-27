package com.timmnery.enso.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.L
import com.timmnery.enso.Solo
import com.timmnery.enso.WebApp
import com.timmnery.enso.host
import com.timmnery.enso.on
import com.timmnery.enso.short
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.concept.engine.HitResult

/** 설치한 웹앱의 화면. 페이지만 가득 보이고, 앱의 바깥으로 나갔을 때만 위에 얇은 줄이 나와요. */
@Composable
fun Alone(a: Solo) {
    val ui = LocalUi.current; val core = ui.core; val app = a.app ?: return; val px = LocalDensity.current
    val local by core.local.collectAsState(); val dark = local.dark ?: isSystemInDarkTheme(); val gate by core.guard.locked.collectAsState()
    val skin = rememberSkin(library().spaces.first().data["theme"], dark, local.mine.tone == "phone")
    // 시계 줄은 사이트가 정한 색으로 칠해요. 정하지 않았으면 페이지의 바탕과 같은 색이에요.
    val said = app.color?.let { Color(it or (0xFF shl 24)) }; val plain = Color(core.blank(dark)); val head = said ?: plain
    SideEffect { a.bars(head.lum() < .55f || gate && skin.look.dark); core.gloom.value = dark; core.density.value = px.density }
    CompositionLocalProvider(LocalInk provides skin.ink, LocalMine provides local.mine.on(ui.wide), LocalZen provides local.zen) {
        BoxWithConstraints(Modifier.fillMaxSize().background(if (ui.full) Color.Black else head)) {
            val wide = maxWidth >= 600.dp; SideEffect { ui.wide = wide }
            Follow(ui)
            val around = if (ui.full) WindowInsets(0) else WindowInsets.systemBars.union(WindowInsets.displayCutout)
            SideEffect { ui.board.base = around.getBottom(px) }
            val lift = remember { Lift(ui.board, 0.dp) }
            Box(Modifier.fillMaxSize().padding(top = with(px) { around.getTop(this).toDp() }).background(if (ui.full) Color.Black else plain))
            Box(Modifier.fillMaxSize().windowInsetsPadding(around).windowInsetsPadding(lift)) {
                val url = watch(a.base) { it.page(a.base)?.content?.url }.orEmpty()
                val out = url.startsWith("http") && !app.holds(url)
                Column(Modifier.fillMaxSize()) {
                    if (out && !ui.full) Strip(url) { a.home() }
                    Box(Modifier.weight(1f).fillMaxWidth()) { Pane(a.base, Modifier.fillMaxSize()); if (!ui.full) Thread(a.base, said ?: skin.ink.accent) }
                }
                // 앱이 연 창(로그인 창 같은 것)은 그 위에 덮어요. 닫으면 보던 화면이 그대로 있어요.
                a.pops.forEach { id -> key(id) {
                    val at = watch(id) { it.page(id)?.content?.url }.orEmpty()
                    Column(Modifier.fillMaxSize().background(plain)) {
                        if (!ui.full) Strip(at) { a.shut(id) }
                        Box(Modifier.weight(1f).fillMaxWidth()) { Pane(id, Modifier.fillMaxSize()); if (!ui.full) Thread(id, said ?: skin.ink.accent) }
                    }
                } }
            }
            if (ui.full && ui.player == null) {
                val c = remember { Cinema(ui, a) }; val own = watch(a.top) { it.page(a.top)?.content?.url.orEmpty() }.let { "youtube.com" in it }
                Box(Modifier.fillMaxSize().cinema(c, own)) { CinemaTools(c) }
            }
            ui.player?.let { Film(it, false) }
            Logins()
            Sheets(wide)
            if (!ui.full) TvBar(16.dp, 0.dp)
            Notes(16.dp)
            Shade(local.mine)
            if (gate) Gate(skin)
        }
    }
}

/** 지금 어느 사이트를 보고 있는지 알려 주는 줄. 설치한 앱인 척하는 다른 사이트에 속지 않게 주소를 꼭 보여 줘요. */
@Composable
private fun Strip(url: String, close: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val safe = watch(ui.solo?.top) { s -> s.page(ui.solo?.top)?.content?.securityInfo?.isSecure == true }
    Row(Modifier.fillMaxWidth().background(ink.card).height(50.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Ic.close, L("앱으로 돌아가기"), ink.cardText, size = 19.dp, onClick = close)
        Icon(if (safe) Ic.lock else Ic.info, ink.cardFaint, 14.dp); Spacer(Modifier.width(8.dp))
        Label(host(url).ifEmpty { L("여는 중") }, ink.cardText, Modifier.weight(1f), size = 14.sp, weight = FontWeight.Medium)
        if (url.startsWith("http")) IconButton(Ic.out, L("엔소에서 열기"), ink.cardText, size = 19.dp) { ui.solo?.browse(url) }
    }
}

/** 페이지를 여는 동안 맨 위에 지나가는 가는 줄. */
@Composable
private fun Thread(id: String, color: Color) {
    val part = watch(id) { s -> s.page(id)?.content?.let { if (it.loading) it.progress.coerceAtLeast(8) / 100f else 0f } ?: 0f }
    val at by animateFloatAsState(part, label = "thread")
    if (part > 0f) Box(Modifier.fillMaxWidth(at.coerceIn(0f, 1f)).height(2.dp).background(color))
}

/** 웹앱에서 링크나 그림을 길게 눌렀을 때. 탭을 다루는 것은 빼고 꼭 쓸 것만 있어요. */
@Composable
internal fun ColumnScope.Held(s: Sheet.Link) {
    val ui = LocalUi.current; val solo = ui.solo ?: return; val context = LocalContext.current; val hit = s.hit
    val link = when (hit) { is HitResult.IMAGE_SRC -> hit.uri; is HitResult.UNKNOWN -> hit.src; is HitResult.PHONE, is HitResult.EMAIL, is HitResult.GEO -> hit.src; else -> null }
    val media = when (hit) { is HitResult.IMAGE_SRC, is HitResult.IMAGE, is HitResult.VIDEO, is HitResult.AUDIO -> hit.src; else -> null }
    val web = link?.startsWith("http") == true
    fun act(run: () -> Unit): () -> Unit = { ui.sheet = null; run() }
    Menu((hit as? HitResult.UNKNOWN)?.linkText?.trim()?.ifBlank { null } ?: link?.short() ?: thing(hit), if (web) host(link) else null) {
        if (web) MenuRow(L("엔소에서 열기"), Ic.out, onClick = act { solo.browse(link) })
        if (link != null) { MenuRow(L("링크 복사"), Ic.copy, onClick = act { copy(ui, link.removePrefix("mailto:").removePrefix("tel:")) }); MenuRow(L("링크 공유"), Ic.share, onClick = act { share(context, link) }) }
        if (media != null) {
            if (link != null) Gap()
            MenuRow(if (hit is HitResult.IMAGE_SRC || hit is HitResult.IMAGE) L("이미지 저장") else L("파일 저장"), Ic.download, onClick = act { ui.core.menus.injectDownload(s.tab, DownloadState(media, skipConfirmation = true, referrerUrl = ui.core.store.state.page(s.tab)?.content?.url)) })
        }
    }
}

/** 길게 누른 것의 이름. */
internal fun thing(hit: HitResult) = when (hit) { is HitResult.VIDEO -> L("영상"); is HitResult.AUDIO -> L("소리"); else -> L("이미지") }

// ---- 설치하기 ----

/** 이 페이지를 앱으로 설치하는 카드. 앱으로 쓸 수 있게 만들지 않은 사이트는 바로가기만 놓을 수 있어요. */
@Composable
internal fun ColumnScope.InstallCard(id: String) {
    val ui = LocalUi.current; val ink = LocalInk.current; val core = ui.core; val activity = LocalActivity.current; val m = remember(id) { core.apps.manifest(core.store.state.page(id)) }
    if (m == null) { LaunchedEffect(Unit) { ui.sheet = null }; return }
    val first = remember(m) { WebApp.of(m) }; val scope = rememberCoroutineScope()
    var name by remember(m) { mutableStateOf(TextFieldValue(first.name, TextRange(first.name.length))) }
    val icon by produceState<android.graphics.Bitmap?>(null, m) { value = core.apps.draw(m) }
    CardTitle(L("앱으로 설치하기"), L("주소창 없이 앱처럼 따로 열려요. 로그인은 엔소와 같이 써요."))
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Tile(icon, 56); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Field(name, { name = it }, L("이름")); Label(host(first.start), ink.cardFaint, Modifier.padding(start = 4.dp, top = 6.dp), size = 13.sp) }
    }
    Buttons(L("바로가기만"), L("설치"), no = { ui.sheet = null; activity.pin(id) }) {
        val called = name.text.trim(); val drawn = icon; ui.sheet = null
        core.scope.launch { if (!core.apps.install(m, called, drawn)) core.browser.notes.tryEmit(com.timmnery.enso.Note(L("홈 화면에 아이콘을 놓지 못해서, 설정의 웹앱 목록에만 넣었어요"), { ui.show(Screen.Apps) }, L("보기"))) }
    }
}

/** 웹앱의 아이콘. 홈 화면에 놓이는 그림의 가운데만 보여 줘요. */
@Composable
private fun Tile(b: android.graphics.Bitmap?, size: Int) = Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * .28f).dp)).background(LocalInk.current.cardSoft), Alignment.Center) {
    if (b != null) Image(b.asImageBitmap(), null, Modifier.requiredSize((size * 1.5f).dp))
}

/** 설정 → 웹앱. 설치한 것을 열고 지워요. */
@Composable
fun AppsScreen() {
    val ui = LocalUi.current; val core = ui.core; val ink = LocalInk.current; val all by core.apps.all.collectAsState(); val context = LocalContext.current; val b = ui.browser
    Pane(L("웹앱")) {
        if (all.isEmpty()) { Empty(L("설치한 웹앱이 없어요")); Label(L("앱처럼 쓸 수 있는 사이트에서 메뉴의 ‘홈 화면에 추가’를 누르면 설치할 수 있어요"), ink.cardFaint, Modifier.padding(horizontal = 40.dp, vertical = 14.dp).align(Alignment.CenterHorizontally), size = 13.sp, lines = 3) }
        all.sortedBy { it.name }.forEach { app -> key(app.id) {
            val icon by produceState<android.graphics.Bitmap?>(null, app) { value = withContext(Dispatchers.IO) { core.apps.icon(app) } }
            Item(app.name, host(app.start), lead = { Tile(icon, 38) }, onClick = { core.apps.open(app, context) }) {
                IconButton(Ic.more, L("더 보기"), ink.cardFaint, size = 19.dp) { ui.sheet = Sheet.Pick(app.name, listOf(
                    Choice(L("엔소의 탭에서 열기"), Ic.tab) { ui.screens.clear(); b.open(app.start) },
                    Choice(L("홈 화면에 아이콘 다시 놓기"), Ic.home) { if (!core.apps.pin(app)) b.note(L("이 폰의 홈 화면은 아이콘 추가를 받지 않아요")) },
                    Choice(L("지우기"), Ic.trash) { ui.sheet = Sheet.Confirm(L("‘{0}’을 지울까요?", app.name), L("로그인과 기록은 엔소에 그대로 남아요. 홈 화면의 아이콘은 길게 눌러서 지워 주세요."), L("지우기")) { core.apps.remove(app) } },
                )) }
            }
        } }
    }
}
