package com.timmnery.enso.ui

import com.timmnery.enso.L
import com.timmnery.enso.Lang
import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.*
import com.timmnery.enso.core.Library
import com.timmnery.enso.core.SyncState
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** 설정의 첫 화면. 갈래만 보여 주고, 자세한 건 들어가서 바꿔요. */
@Composable
fun SettingsScreen() {
    val ui = LocalUi.current; val local by ui.browser.local.collectAsState(); val sync by ui.core.account.view.collectAsState()
    @Composable fun Part(name: String, about: String?, glyph: Glyph, to: Screen) = Item(name, about, glyph, onClick = { ui.show2(to) })
    Frame(L("설정")) {
        Column(Modifier.verticalScroll(ui.place).padding(bottom = 32.dp)) {
            Part(L("PC 젠과 동기화"), when { sync.needsLogin -> L("다시 연결해 주세요"); sync.signedIn -> sync.email ?: L("연결됨"); else -> L("연결 안 됨") }, Ic.sync, Screen.Connect)
            Head(L("모양과 조작"))
            Part(L("화면"), L("화면 채우기, 밝기, 테마"), Ic.phone, Screen.Mine)
            Part(L("하단 바와 메뉴"), L("버튼 배치, 메뉴 편집, 쓸기"), Ic.menu, Screen.Dock)
            Part(L("단축키"), L("키보드와 제스처 앱에서 쓰는 키"), Ic.keys, Screen.Keys)
            Part(L("접근성"), L("영상 자동 재생, 글자 크기, 화면 필터"), Ic.ease, Screen.Ease)
            Head(L("웹"))
            Part(L("웹페이지"), L("광고 차단, 확장 프로그램, 글꼴"), Ic.globe, Screen.Web)
            Part(L("검색"), local.search.name, Ic.search, Screen.Search)
            Part(L("번역"), if (local.mine.always.isEmpty()) L("저절로 번역할 언어, 인터넷 없이 번역하기") else local.mine.always.sorted().joinToString(", ") { tongue(it) ?: it } + L("는 저절로 번역해요"), Ic.translate, Screen.Tongues)
            Part(L("웹사이트 알림"), if (!local.safe.notices) L("꺼짐") else if (local.mine.live) L("앱을 닫아도 바로 받아요") else L("사이트가 알림을 보내면 폰 알림으로 와요"), Ic.bell, Screen.Notices)
            Head(L("보안"))
            Part(L("로그인과 자동 입력"), L("비트워든, 비밀번호, 카드, 주소"), Ic.lock, Screen.Fill)
            Part(L("개인 정보 및 보안"), L("추적 방지, 앱 잠금, 기록 지우기"), Ic.shield, Screen.Safe)
            Head(L("그 밖에"))
            Part(L("일반"), L("기본 브라우저, 언어, 새 탭"), Ic.gear, Screen.Usual)
            Part(L("백업과 옮겨 오기"), L("북마크와 비밀번호 가져오기, 되돌리기"), Ic.save, Screen.Data)
            Item(L("엔소 {0}", BuildConfig.VERSION_NAME), L("Gecko 엔진 · 오픈소스 정보 보기"), Ic.file, onClick = {
                ui.sheet = Sheet.Confirm(L("오픈소스"), L("이 앱은 Mozilla의 GeckoView와 Android Components(MPL 2.0)를 써요. 색 계산은 Zen Browser(MPL 2.0), 아이콘은 Ionicons(MIT)에서 가져왔어요. 광고 차단은 uBlock Origin(GPL 3.0), 필터 목록은 EasyList(GPL 3.0)와 filterslists-KO(GPL 3.0)예요.\n\nZen Browser나 Mozilla가 만든 앱이 아니에요."), L("확인")) { }
            })
        }
    }
}

/** 일반: 기본 브라우저, 언어, 앱을 열 때. */
@Composable
fun UsualScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val context = LocalContext.current; val activity = LocalActivity.current; val local by b.local.collectAsState()
    val role = remember { if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java) else null }
    var main by remember { mutableStateOf(Build.VERSION.SDK_INT >= 29 && role?.isRoleHeld(RoleManager.ROLE_BROWSER) == true) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (Build.VERSION.SDK_INT >= 29) main = role?.isRoleHeld(RoleManager.ROLE_BROWSER) == true }
    var spoken by remember { mutableStateOf(Lang.picked(context)) }
    val tongues = listOf("" to L("폰 설정 따르기"), "ko" to L("한국어"), "en" to "English")
    Frame(L("일반")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Item(L("기본 브라우저"), if (main) L("다른 앱의 링크가 여기서 열려요") else L("다른 앱의 링크를 여기서 열려면 켜 주세요"), onClick = {
                if (role != null && Build.VERSION.SDK_INT >= 29 && !main) ask.call(role.createRequestRoleIntent(RoleManager.ROLE_BROWSER), b) else ask.call(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), b)
            }) { if (main) Icon(Ic.check, ink.accentOnCard, 19.dp) }
            Item(L("언어 (Language)"), tongues.firstOrNull { it.first == spoken }?.second, onClick = {
                ui.sheet = Sheet.Pick(L("언어"), tongues.map { (tag, name) -> Choice(name, on = tag == spoken) {
                    if (Lang.would(context, tag) == Lang.en) { Lang.pick(context, tag); spoken = tag }
                    else ui.sheet = Sheet.Confirm(L("언어를 바꿀까요?"), if (local.safe.stay) L("엔소가 한 번 다시 켜져요") else L("엔소가 한 번 다시 켜져요. 열어 둔 비밀 탭은 닫혀요"), L("바꾸기")) { Lang.pick(context, tag); activity.again() }
                } })
            })
            val starts = listOf("last" to L("마지막에 보던 탭"), "home" to L("탭 목록"))
            Item(L("앱을 열 때"), starts.first { it.first == local.mine.start }.second, onClick = { ui.sheet = Sheet.Pick(L("앱을 열 때"), starts.map { (k, n) -> Choice(n, on = k == local.mine.start) { b.set { it.copy(mine = it.mine.copy(start = k)) } } }) })
            val fresh = listOf("search" to L("바로 검색창"), "page" to L("고정한 사이트 보기"))
            Item(L("새 탭을 누르면"), fresh.first { (it.first == "page") == (local.mine.tab == "page") }.second, onClick = { ui.sheet = Sheet.Pick(L("새 탭을 누르면"), fresh.map { (k, n) -> Choice(n, on = k == local.mine.tab) { b.set { it.copy(mine = it.mine.copy(tab = k)) } } }) })
            FolderRow(local.mine.folder)
            Item(L("스페이스 경로 설정"), L("주소에 따라 정해 둔 스페이스에서 열어요"), onClick = { ui.show2(Screen.Routes) })
        }
    }
}

/** 백업하고 되돌리기, 다른 브라우저와 주고받기. */
@Composable
fun DataScreen() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val context = LocalContext.current; val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch { val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(core.backup().encodeToByteArray()) } }.isSuccess }; b.note(if (ok) L("백업 파일을 저장했어요") else L("저장하지 못했어요")) }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { val text = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }.getOrNull() }; b.note(if (text != null && core.restore(text)) L("백업을 불러왔어요") else L("엔소 백업 파일이 아니에요")) }
    }
    val activity = LocalActivity.current
    fun read(uri: android.net.Uri?, use: suspend (String) -> Unit) { if (uri != null) scope.launch { val t = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }.getOrNull() }; if (t == null) b.note(L("파일을 읽지 못했어요")) else use(t) } }
    fun write(uri: android.net.Uri?, text: suspend () -> String) { if (uri != null) scope.launch { val t = text(); val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(t.encodeToByteArray()) } }.isSuccess }; b.note(if (ok) L("파일로 저장했어요") else L("저장하지 못했어요")) } }
    val marksIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { read(it) { t -> val n = core.move.bookmarksIn(t); b.note(if (n > 0) L("북마크 {0}개를 가져왔어요", n) else L("이 파일에는 북마크가 없어요")) } }
    val keysIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { read(it) { t -> val n = core.move.passwordsIn(t); b.note(if (n > 0) L("비밀번호 {0}개를 가져왔어요. 가져온 파일은 지워 주세요", n) else L("이 파일에는 비밀번호가 없어요")) } }
    val marksOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { write(it) { core.move.bookmarksOut() } }
    val keysOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { write(it) { core.move.passwordsOut() } }
    Frame(L("백업과 옮겨 오기")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Item(L("다른 브라우저에서 옮겨 오기"), L("브레이브, 크롬, 삼성 인터넷의 북마크와 비밀번호"), Ic.book, onClick = {
                ui.sheet = Sheet.Pick(L("북마크와 비밀번호"), listOf(
                    Choice(L("북마크 가져오기 (HTML 파일)"), Ic.download) { marksIn.call(arrayOf("text/html", "text/plain", "application/octet-stream"), b) },
                    Choice(L("비밀번호 가져오기 (CSV 파일)"), Ic.download) { keysIn.call(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream"), b) },
                    Choice(L("북마크 내보내기"), Ic.share) { marksOut.call(L("북마크-{0}.html", LocalDate.now()), b) },
                    Choice(L("비밀번호 내보내기"), Ic.share) { activity.unlock(L("비밀번호 내보내기")) { ui.sheet = Sheet.Confirm(L("비밀번호를 파일로 내보낼까요?"), L("파일에는 비밀번호가 그대로 적혀요. 다 쓴 뒤에 꼭 지워 주세요"), L("내보내기")) { keysOut.call(L("비밀번호-{0}.csv", LocalDate.now()), b) } } }))
            })
            Item(L("백업 내보내기"), L("스페이스, 탭, 폴더, 부스트, 설정을 파일로 저장해요"), Ic.share, onClick = { export.call(L("엔소-백업-{0}.json", LocalDate.now()), b) })
            Item(L("백업 불러오기"), null, Ic.download, onClick = { import.call(arrayOf("application/json", "text/plain", "application/octet-stream"), b) })
            Item(L("자동 사본에서 되돌리기"), L("탭 목록을 하루에 한 번씩 14일 동안 남겨 둬요"), Ic.clock, onClick = {
                val copies = core.sideFile.copies()
                if (copies.isEmpty()) b.note(L("아직 사본이 없어요. 내일부터 생겨요"))
                else ui.sheet = Sheet.Pick(L("언제로 되돌릴까요?"), copies.map { f -> Choice(f.name.removePrefix("side-").removeSuffix(".json")) { runCatching { core.replace(SyncState.fromJson(Json.parseToJsonElement(f.readText()).jsonObject).library) }.onSuccess { b.note(L("탭 목록을 되돌렸어요")) }.onFailure { b.note(L("사본을 읽지 못했어요")) } } })
            })
        }
    }
}

fun Ui.show2(s: Screen) { sheet = null; screens += s }

// ---- 스페이스 경로 ----

@Composable
fun RoutesScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val lib = library()
    fun set(r: Route) = b.set { l -> l.copy(routes = l.routes.map { if (it.id == r.id) r else it }) }
    Frame(L("스페이스 경로 설정"), trailing = { IconButton(Ic.plus, L("규칙 추가"), ink.cardText) { b.set { it.copy(routes = it.routes + Route(Library.newFolderId(), space = b.space)) } } }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (local.routes.isEmpty()) item { Empty(L("‘주소에 naver.com이 있으면 개인 스페이스에서 열기’처럼\n규칙을 만들 수 있어요. 오른쪽 위 +를 눌러 보세요.")) }
            items(local.routes, key = { it.id }) { r ->
                Column(Modifier.fillMaxWidth().background(ink.cardSoft, RoundedCornerShape(18.dp)).padding(12.dp), Arrangement.spacedBy(8.dp)) {
                    var text by remember { mutableStateOf(TextFieldValue(r.text)) }
                    Field(text, { text = it; set(r.copy(text = it.text)) }, if (r.match == "regex") L("정규식") else L("예: naver.com"))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val names = mapOf("contains" to L("포함"), "equal-to" to L("같음"), "regex" to L("정규식"))
                        Button(names[r.match] ?: L("포함"), strong = false) { ui.sheet = Sheet.Pick(L("주소가 어떻게 맞으면 될까요?"), names.map { (k, n) -> Choice(n, on = k == r.match) { set(r.copy(match = k)) } }) }
                        Spacer(Modifier.width(8.dp))
                        Button(lib[r.space]?.str("name") ?: L("스페이스 고르기"), Modifier.weight(1f), strong = false) { ui.sheet = Sheet.Pick(L("여기서 열기"), lib.spaces.map { s -> Choice(s.str("name").orEmpty(), rec = s, on = s.id == r.space) { set(r.copy(space = s.id)) } }) }
                        IconButton(Ic.trash, L("규칙 지우기"), ink.cardFaint, size = 19.dp) { b.set { l -> l.copy(routes = l.routes.filter { it.id != r.id }) } }
                    }
                }
            }
        }
    }
}

// ---- 처음 화면 ----

@Composable
fun WelcomeScreen(skin: Skin) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser; var block by remember { mutableStateOf(true) }
    fun done() { b.set { it.copy(welcomed = true) }; ui.core.blocker.want(block, strong = false); ui.screens.clear() }
    Box(Modifier.fillMaxSize()) {
        Backdrop(skin)
        Column(Modifier.align(Alignment.Center).windowInsetsPadding(WindowInsets.safeDrawing).widthIn(max = 420.dp).padding(28.dp).verticalScroll(rememberScrollState())) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.timmnery.enso.R.mipmap.ic_ink_mono), null, Modifier.offset(x = (-22).dp).size(120.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(ink.text))
            Label(L("엔소"), ink.text, size = 34.sp, weight = FontWeight.Bold)
            Label(L("PC의 젠과 이어지는 내 브라우저예요.\n스페이스, 에센셜, 폴더를 그대로 가져와요."), ink.faint, Modifier.padding(top = 10.dp, bottom = 30.dp), size = 16.sp, lines = 4)
            Row(Modifier.fillMaxWidth().background(ink.lifted, RoundedCornerShape(18.dp)).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Label(L("광고 차단"), ink.text, weight = FontWeight.Medium); Label(L("광고와 추적을 막아요"), ink.faint, size = 13.sp) }
                Switch(block) { block = it }
            }
            Spacer(Modifier.height(26.dp))
            Box(Modifier.fillMaxWidth().height(54.dp).background(ink.text, RoundedCornerShape(16.dp)).tap(ink.lifted, RoundedCornerShape(16.dp)) { done(); ui.screens += Screen.Connect }, Alignment.Center) { Label(L("PC 젠과 연결하기"), if (ink.dark) androidx.compose.ui.graphics.Color(0xFF1A1A1A) else androidx.compose.ui.graphics.Color.White, weight = FontWeight.SemiBold) }
            Box(Modifier.fillMaxWidth().height(54.dp).tap(ink.text, RoundedCornerShape(16.dp)) { done() }, Alignment.Center) { Label(L("먼저 둘러볼게요"), ink.text) }
        }
    }
}
