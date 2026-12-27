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

/** 설정의 갈래 하나. [words]는 그 안에 있는 설정들의 이름으로, 설정을 찾을 때 봐요. */
private class Part(val name: String, val glyph: Glyph, val to: Screen, vararg val words: String)

/** 젠의 설정 창과 같은 순서와 묶음이에요. */
private val PARTS = listOf(
    listOf(
        Part(L("일반"), Ic.gear, Screen.Usual, L("기본 브라우저"), L("PC 젠과 동기화"), L("이전에 열었던 탭 다시 열기"), L("종료했던 탭에서 다시 시작하기"), L("받을 폴더"), L("받기 전에 확인"), L("와이파이에서만 받기")),
        Part(L("모양"), Ic.palette, Screen.Mine, L("하단 바와 메뉴"), L("버튼 배치"), L("메뉴 편집"), L("탭을 오른쪽에 표시하기"), L("탭 목록에 새 탭 버튼 표시하기"), L("새 탭 버튼을 위에 표시하기"), L("화면 채우기"), L("밝기"), L("폰 배경화면의 색 쓰기"), L("어두운 페이지"), L("페이지 크기"), L("글자 크기"), L("글꼴"), L("화면마다 따로 배치하기"), L("스페이스 테마"), L("모서리 둥글기"), L("에센셜 한 줄에")),
        Part(L("탭"), Ic.tab, Screen.Tabs, L("새 탭을 누르면"), L("시작 페이지 꾸미기"), L("새 탭으로 연 링크로 바로 이동하기"), L("다른 앱의 링크를 보던 탭 옆에 열기"), L("탭을 닫으면 최근에 본 탭으로 이동하기"), L("더 돌아갈 곳이 없을 때 뒤로 가면 탭 닫기"), L("여러 탭을 닫기 전에 물어보기"), L("엔소를 열 때 고정한 탭을 처음 주소로 되돌리기"), L("컨테이너마다 다른 에센셜 쓰기"), L("고정한 탭을 닫으면"), L("컨테이너 탭을 열면 그 컨테이너의 스페이스로 이동하기"), L("스페이스의 기본 컨테이너는 색 표시 숨기기"), L("Ctrl+Tab으로 넘길 때")),
        Part(L("컨테이너"), Ic.boxes, Screen.Boxes, L("컨테이너 추가")),
        Part(L("링크"), Ic.link, Screen.Links, L("다른 앱의 링크를 작은 창으로 열기"), L("다른 사이트로 가는 링크를 글랜스로 열기"), L("링크를 길게 누르면 바로 글랜스로 열기"), L("글랜스를 여는 키"), L("스페이스 경로 설정")),
        Part(L("검색"), Ic.search, Screen.Search, L("기본 검색 엔진"), L("검색어 제안"), L("비밀 탭에서도 제안하기"), L("검색할 때 기록 보이기"), L("스페이스 키로도 사이트 검색 시작하기"), L("검색 엔진 추가")),
        Part(L("언어"), Ic.translate, Screen.Speech, L("언어 (Language)"), L("웹사이트의 언어"), L("웹페이지 번역"), L("다른 언어의 페이지에서 번역을 권하기"), L("늘 번역할 언어와 번역하지 않을 언어"), L("인터넷 없이 번역하기")),
        Part(L("단축키"), Ic.keys, Screen.Keys),
        Part(L("연동"), Ic.spark, Screen.Ties, L("고정한 탭과 에센셜의 새 소식 보기"), L("Gmail의 안 읽은 메일"), L("노션의 최근 페이지"), L("피그마의 최근 파일")),
        Part(L("고급"), Ic.wrench, Screen.More, L("당겨서 새로고침"), L("음량 버튼으로 넘기기"), L("부드러운 스크롤 사용"), L("페이지에서 항상 커서 키로 이동하기"), L("입력을 시작하면 바로 페이지에서 찾기"), L("DRM으로 보호된 영상 재생하기"), L("영상에 PIP 버튼 표시하기"), L("영상 탭을 떠나면 PIP로 보기"), L("백그라운드 재생"), L("탭을 옮길 때 진동으로 알려 주기"), L("하단 바가 숨어 있을 때 탭을 바꾸면 잠깐 보여 주기"), L("확대하면 글줄 맞추기"), L("모든 사이트 부스트")),
    ),
    listOf(
        Part(L("개인 정보 및 보안"), Ic.shield, Screen.Safe, L("광고 차단"), L("추적 방지 기능"), L("추적 거부 신호 보내기"), L("HTTPS 전용 모드"), L("보안 DNS"), L("비밀 탭 잠그기"), L("엔소를 완전히 종료하면"), L("앱 잠금"), L("앱을 닫으면 지우기"), L("방문 기록 보관"), L("인터넷 사용 기록 지우기")),
        Part(L("비밀번호와 자동 입력"), Ic.key, Screen.Fill, L("비트워든"), L("비밀번호 저장"), L("저장한 비밀번호"), L("카드 저장하고 채우기"), L("저장한 카드"), L("주소 저장하고 채우기"), L("저장한 주소")),
        Part(L("권한"), Ic.rights, Screen.Rights, L("웹사이트 알림"), L("새 창과 팝업"), L("다른 앱 열기"), L("사이트별 설정")),
        Part(L("접근성"), Ic.ease, Screen.Ease, L("영상 자동 재생"), L("크기와 글꼴"), L("움직임 줄이기"), L("화면 필터")),
    ),
    listOf(
        Part(L("확장 프로그램"), Ic.puzzle, Screen.Addons),
        Part(L("웹앱"), Ic.grid, Screen.Apps, L("설치한 웹앱"), L("홈 화면에 추가")),
        Part(L("백업과 옮겨 오기"), Ic.save, Screen.Data, L("다른 브라우저에서 옮겨 오기"), L("백업 내보내기"), L("백업 불러오기"), L("자동 사본에서 되돌리기")),
        Part(L("엔소 정보"), Ic.info, Screen.About, L("브라우저 엔진"), L("엔소가 연결하는 곳"), L("오픈소스"), L("소스 코드")),
    ),
)

/** 설정의 첫 화면. 젠의 설정 창처럼 갈래만 보여 주고, 위에서 설정을 찾을 수 있어요. [now]는 넓은 화면에서 옆에 펼쳐 둔 갈래예요. */
@Composable
fun SettingsScreen(now: Screen? = null) {
    val ui = LocalUi.current; val ink = LocalInk.current; val sync by ui.core.account.view.collectAsState(); var find by remember { mutableStateOf(TextFieldValue()) }
    @Composable fun Line(p: Part) { val on = p.to == now
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 1.dp).background(if (on) ink.cardSoft else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(14.dp)).tap(ink.cardText, RoundedCornerShape(14.dp)) { ui.part(p.to) }.height(50.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(p.glyph, ink.cardText.copy(alpha = .8f), 21.dp); Spacer(Modifier.width(16.dp)); Label(p.name, ink.cardText, size = 15.sp)
        }
    }
    Frame(L("설정")) {
        Field(find, { find = it }, L("설정에서 찾기"), Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
        val q = find.text.trim().replace(" ", "").lowercase()
        Column(Modifier.verticalScroll(if (q.isEmpty()) ui.place else rememberScrollState()).padding(top = 6.dp, bottom = 32.dp)) {
            if (q.isNotEmpty()) {
                fun has(s: String) = q in s.replace(" ", "").lowercase()
                val hits = PARTS.flatten().flatMap { p -> (if (has(p.name)) listOf(p to null) else emptyList()) + p.words.filter(::has).map { p to it } } + SHORTCUTS.flatMap { it.all }.filter { has(it.name) }.take(4).map { PARTS[0][7] to it.name }
                if (hits.isEmpty()) Empty(L("찾는 설정이 없어요"))
                hits.forEach { (p, w) -> Item(w ?: p.name, if (w == null) null else p.name, p.glyph, onClick = { ui.part(p.to) }) }
                return@Column
            }
            if (sync.needsLogin || !sync.signedIn) Item(L("PC 젠과 동기화"), if (sync.needsLogin) L("다시 연결해 주세요") else L("스페이스, 탭, 설정을 PC와 똑같이 맞춰요"), Ic.sync, onClick = { ui.part(Screen.Connect) })
            PARTS.forEachIndexed { i, group -> if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 9.dp).height(1.dp).background(ink.cardText.copy(alpha = .1f))); group.forEach { Line(it) } }
        }
    }
}

/** 일반: 기본 브라우저, 동기화, 시작, 다운로드. */
@Composable
fun UsualScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val context = LocalContext.current; val local by b.local.collectAsState(); val m = local.mine; val sync by ui.core.account.view.collectAsState()
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    val role = remember { if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java) else null }
    var main by remember { mutableStateOf(Build.VERSION.SDK_INT >= 29 && role?.isRoleHeld(RoleManager.ROLE_BROWSER) == true) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (Build.VERSION.SDK_INT >= 29) main = role?.isRoleHeld(RoleManager.ROLE_BROWSER) == true }
    Pane(L("일반")) {
        Item(L("기본 브라우저"), if (main) L("다른 앱의 링크가 여기서 열려요") else L("다른 앱의 링크를 여기서 열려면 켜 주세요"), onClick = {
            if (role != null && Build.VERSION.SDK_INT >= 29 && !main) ask.call(role.createRequestRoleIntent(RoleManager.ROLE_BROWSER), b) else ask.call(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), b)
        }) { if (main) Icon(Ic.check, ink.accentOnCard, 19.dp) }
        Toggle(L("기본 브라우저인지 늘 확인하기"), Zen.check)
        Head(L("동기화"))
        Item(L("PC 젠과 동기화"), when { sync.needsLogin -> L("다시 연결해 주세요"); sync.signedIn -> sync.email ?: L("연결됨"); else -> L("연결 안 됨") }, onClick = { ui.show2(Screen.Connect) })
        Head(L("시작"))
        val back = Zen.start.now() == 3
        Item(L("이전에 열었던 탭 다시 열기"), if (back) null else L("엔소를 열 때 고정한 탭과 에센셜만 남겨요")) { Switch(back) { on -> b.put(Zen.start, if (on) 3 else 1) } }
        if (back) Item(L("종료했던 탭에서 다시 시작하기"), if (m.start == "home") L("엔소를 열면 탭 목록이 보여요") else null) { Switch(m.start != "home") { on -> set { it.copy(start = if (on) "last" else "home") } } }
        Head(L("다운로드"))
        FolderRow(m.folder)
        Item(L("받기 전에 확인"), L("이름을 보여주고 물어본 뒤에 받아요")) { Switch(m.ask) { on -> set { it.copy(ask = on) } } }
        Item(L("와이파이에서만 받기"), L("모바일 데이터일 때는 기다렸다가 받아요")) { Switch(m.wifi) { on -> set { it.copy(wifi = on) } } }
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
            Item(L("다른 브라우저에서 옮겨 오기"), L("브레이브, 크롬, 삼성 인터넷의 북마크와 비밀번호"), onClick = {
                ui.sheet = Sheet.Pick(L("북마크와 비밀번호"), listOf(
                    Choice(L("북마크 가져오기 (HTML 파일)"), Ic.download) { marksIn.call(arrayOf("text/html", "text/plain", "application/octet-stream"), b) },
                    Choice(L("비밀번호 가져오기 (CSV 파일)"), Ic.download) { keysIn.call(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream"), b) },
                    Choice(L("북마크 내보내기"), Ic.share) { marksOut.call(L("북마크-{0}.html", LocalDate.now()), b) },
                    Choice(L("비밀번호 내보내기"), Ic.share) { activity.unlock(L("비밀번호 내보내기")) { ui.sheet = Sheet.Confirm(L("비밀번호를 파일로 내보낼까요?"), L("파일에는 비밀번호가 그대로 적혀요. 다 쓴 뒤에 꼭 지워 주세요"), L("내보내기")) { keysOut.call(L("비밀번호-{0}.csv", LocalDate.now()), b) } } }))
            })
            Item(L("백업 내보내기"), L("스페이스, 탭, 폴더, 부스트, 설정을 파일로 저장해요"), onClick = { export.call(L("엔소-백업-{0}.json", LocalDate.now()), b) })
            Item(L("백업 불러오기"), onClick = { import.call(arrayOf("application/json", "text/plain", "application/octet-stream"), b) })
            Item(L("자동 사본에서 되돌리기"), L("탭 목록을 하루에 한 번씩 14일 동안 남겨 둬요"), onClick = {
                val copies = core.sideFile.copies()
                if (copies.isEmpty()) b.note(L("아직 사본이 없어요. 내일부터 생겨요"))
                else ui.sheet = Sheet.Pick(L("언제로 되돌릴까요?"), copies.map { f -> Choice(f.name.removePrefix("side-").removeSuffix(".json")) { runCatching { core.replace(SyncState.fromJson(Json.parseToJsonElement(f.readText()).jsonObject).library) }.onSuccess { b.note(L("탭 목록을 되돌렸어요")) }.onFailure { b.note(L("사본을 읽지 못했어요")) } } })
            })
        }
    }
}

fun Ui.show2(s: Screen) { sheet = null; screens += s }
/** 설정의 갈래를 골라요. 넓은 화면에서는 옆에 펼치고, 좁은 화면에서는 들어가요. */
fun Ui.part(s: Screen) { val at = screens.indexOf(Screen.Settings); if (wide && at >= 0) while (screens.size > at + 1) screens.removeAt(screens.lastIndex); show2(s) }
/** 한 화면 뒤로 가요. 넓은 화면에서 갈래를 펼쳐 둔 것뿐이면 설정을 닫아요. */
fun Ui.leaf() { val at = screens.indexOf(Screen.Settings); if (wide && at >= 0 && screens.size == at + 2 && screens.last().beside) screens.removeAt(screens.lastIndex); screens.removeLastOrNull() }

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
