package com.timmnery.enso.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.*
import com.timmnery.enso.core.Library
import com.timmnery.enso.core.Pref
import java.util.Locale

/** 젠의 켜고 끄는 설정 한 줄. [flip]이면 젠이 거꾸로 적어 두는 설정이에요. */
@Composable
fun Toggle(title: String, p: Pref<Boolean>, sub: String? = null, flip: Boolean = false) { val b = LocalUi.current.browser; Item(title, sub) { Switch(p.now() != flip) { on -> b.put(p, on != flip) } } }

@Composable
fun Pickers(title: String, now: Any, all: List<Pair<Any, String>>, pick: (Any) -> Unit) { val ui = LocalUi.current; Item(title, all.firstOrNull { it.first == now }?.second, onClick = { ui.sheet = Sheet.Pick(title, all.map { (v, n) -> Choice(n, on = v == now) { pick(v) } }) }) }

@Composable
fun Pane(title: String, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Frame(title, trailing) { Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp), content = content) }

/** 탭: 열고 닫는 방법, 고정한 탭과 에센셜, 스페이스, Ctrl+Tab. */
@Composable
fun TabsScreen() {
    val ui = LocalUi.current; val b = ui.browser; val local by b.local.collectAsState(); val m = local.mine
    Pane(L("탭")) {
        Pickers(L("새 탭을 누르면"), if (m.tab == "page") "page" else "search", listOf("search" to L("바로 검색창"), "page" to L("시작 페이지"))) { v -> b.set { it.copy(mine = it.mine.copy(tab = v as String)) } }
        Item(L("시작 페이지 꾸미기"), L("배경, 시계, 고정한 사이트, 자주 가는 사이트"), onClick = { ui.sheet = Sheet.Dress })
        Toggle(L("새 탭으로 연 링크로 바로 이동하기"), Zen.behind, flip = true)
        val beside = Zen.outside.now() == Zen.BESIDE
        Item(L("다른 앱의 링크를 보던 탭 옆에 열기")) { Switch(beside) { on -> b.put(Zen.outside, if (on) Zen.BESIDE else -1) } }
        Toggle(L("탭을 닫으면 최근에 본 탭으로 이동하기"), Zen.recent)
        Toggle(L("더 돌아갈 곳이 없을 때 뒤로 가면 탭 닫기"), Zen.backClose, L("다른 탭의 링크로 연 탭에서만 그래요"))
        Toggle(L("여러 탭을 닫기 전에 물어보기"), Zen.warn)
        Head(L("고정한 탭과 에센셜"))
        Toggle(L("엔소를 열 때 고정한 탭을 처음 주소로 되돌리기"), Zen.rewind)
        Toggle(L("컨테이너마다 다른 에센셜 쓰기"), Zen.apart)
        Pickers(L("고정한 탭을 닫으면"), Zen.closeKey.now(), listOf(
            "reset-unload-switch" to L("처음 주소로 되돌리고, 닫은 뒤 다음 탭으로"), "unload-switch" to L("닫은 뒤 다음 탭으로"), "reset-switch" to L("처음 주소로 되돌리고 다음 탭으로"),
            "switch" to L("그대로 두고 다음 탭으로"), "reset" to L("처음 주소로 되돌리기만"), "close" to L("목록에서도 지우기"),
        )) { v -> b.put(Zen.closeKey, v as String) }
        Head(L("스페이스"))
        Toggle(L("컨테이너 탭을 열면 그 컨테이너의 스페이스로 이동하기"), Zen.follow)
        Toggle(L("스페이스의 기본 컨테이너는 색 표시 숨기기"), Zen.plain)
        Head(L("Ctrl+Tab으로 넘길 때"))
        Toggle(L("최근에 본 순서로 넘기기"), Zen.cycle)
        Toggle(L("잠든 탭은 건너뛰기"), Zen.skipAsleep)
        Toggle(L("에센셜은 건너뛰기"), Zen.skipEssentials)
        Head(L("메모리"))
        Item(L("메모리 더 아끼기"), L("안 보는 탭을 더 빨리 내려놔요. 다시 누르면 보던 자리부터 열려요")) { Switch(local.saving ?: ui.core.room.small) { on -> b.set { it.copy(saving = on) } } }
    }
}

/** 링크: 작은 창, 글랜스, 스페이스 경로. */
@Composable
fun LinksScreen() {
    val ui = LocalUi.current; val b = ui.browser; val local by b.local.collectAsState(); val m = local.mine
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    Pane(L("링크")) {
        Head(L("작은 창"))
        Item(L("다른 앱의 링크를 작은 창으로 열기"), L("보던 탭은 그대로 두고 가볍게 보고 닫아요")) { Switch(m.little) { on -> set { it.copy(little = on) } } }
        Head(L("글랜스"))
        Toggle(L("다른 사이트로 가는 링크를 글랜스로 열기"), Zen.glance, L("에센셜과 고정한 탭에서만 그래요"))
        Item(L("링크를 길게 누르면 바로 글랜스로 열기"), L("링크 메뉴는 나오지 않아요")) { Switch(m.long) { on -> set { it.copy(long = on) } } }
        Pickers(L("글랜스를 여는 키"), Zen.glanceKey.now(), listOf("ctrl" to L("Ctrl을 누르고 링크 누르기"), "alt" to L("Alt를 누르고 링크 누르기"), "shift" to L("Shift를 누르고 링크 누르기"))) { v -> b.put(Zen.glanceKey, v as String) }
        Head(L("스페이스 경로"))
        Item(L("스페이스 경로 설정"), L("주소에 따라 정해 둔 스페이스에서 열어요"), onClick = { ui.show2(Screen.Routes) })
    }
}

/** 검색: 엔진, 제안, 엔진 목록. */
@Composable
fun SearchScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState()
    Pane(L("검색")) {
        Pickers(L("기본 검색 엔진"), local.search.id, local.searches.filter { it.id !in local.idle }.map { it.id to it.name }) { v -> b.set { it.copy(engine = v as String) } }
        Item(L("검색어 제안"), L("입력하는 글자가 검색 엔진으로 보내져요")) { Switch(local.suggest) { on -> b.set { it.copy(suggest = on) } } }
        if (local.suggest) Toggle(L("비밀 탭에서도 제안하기"), Zen.secretHints)
        Item(L("검색할 때 기록 보이기"), L("전에 검색한 말과 본 페이지가 검색창에 나와요")) { Switch(local.past) { on -> b.set { it.copy(past = on) } } }
        Toggle(L("스페이스 키로도 사이트 검색 시작하기"), Zen.spaceKey, L("사이트 이름이나 키워드 뒤에 Tab을 누르면 그 사이트에서 검색해요"))
        Head(L("검색 엔진"))
        local.searches.forEach { e -> Item(e.name, local.words[e.id]?.let { L("키워드 {0}", it) } ?: L("키워드 없음"), lead = { Favicon(e.url.substringBefore("/", "").ifEmpty { e.url }.let { "https://" + host(e.url) }, null, null, 21.dp) }, onClick = { ui.sheet = Sheet.Engine(e.id) }) {
            Switch(e.id !in local.idle) { on ->
                if (!on && local.searches.count { it.id !in local.idle } < 2) b.note(L("검색 엔진은 하나는 켜 두어야 해요"))
                else b.set { l -> val idle = if (on) l.idle - e.id else l.idle + e.id; l.copy(idle = idle, engine = if (l.search.id in idle) l.searches.first { it.id !in idle }.id else l.engine) }
            }
        } }
        Item(L("검색 엔진 추가"), onClick = { ui.sheet = Sheet.Finder }) { Icon(Ic.plus, ink.cardFaint, 20.dp) }
        if (local.finders.isNotEmpty() || local.idle.isNotEmpty() || local.words.isNotEmpty()) Item(L("처음 목록으로 되돌리기"), onClick = {
            ui.sheet = Sheet.Confirm(L("검색 엔진을 처음으로 되돌릴까요?"), L("직접 추가한 엔진과 키워드가 지워져요"), L("되돌리기")) { b.set { l -> l.copy(finders = emptyList(), idle = emptySet(), words = emptyMap(), engine = if (SEARCH.any { it.id == l.engine }) l.engine else SEARCH.first().id) } }
        }) { Icon(Ic.reload, ink.cardFaint, 19.dp) }
    }
}

/** 검색 엔진 하나의 키워드. 직접 추가한 것은 이름과 주소도 바꾸고 지울 수 있어요. */
@Composable
fun ColumnScope.EngineCard(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val local = b.local.value; val e = local.searches.firstOrNull { it.id == id } ?: return; val own = local.finders.any { it.id == id }
    var word by remember { val w = local.words[id].orEmpty(); mutableStateOf(TextFieldValue(w, TextRange(w.length))) }; var name by remember { mutableStateOf(TextFieldValue(e.name)) }; var url by remember { mutableStateOf(TextFieldValue(e.url)) }
    val focus = remember { FocusRequester() }; LaunchedEffect(Unit) { focus.requestFocus() }
    val w = word.text.trim().lowercase(); val taken = w.isNotEmpty() && local.words.any { (k, v) -> k != id && v == w }; val at = url.text.trim()
    CardTitle(e.name, if (taken) L("다른 검색 엔진이 쓰는 키워드예요") else L("키워드를 치고 띄어 쓴 다음 검색어를 넣으면 이 엔진으로 찾아요"))
    Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
        Field(word, { word = it.copy(text = it.text.replace(" ", "")) }, L("키워드 (예: n)"), focus = focus)
        if (own) { Field(name, { name = it }, L("이름")); Field(url, { url = it }, "https://…%s", keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri)) }
    }
    if (own) MenuRow(L("이 검색 엔진 지우기"), Ic.trash, danger = true) { ui.sheet = null; b.set { l -> l.copy(finders = l.finders.filter { it.id != id }, words = l.words - id, idle = l.idle - id, engine = if (l.engine == id) l.searches.first { it.id != id && it.id !in l.idle }.id else l.engine) } }
    Buttons(L("취소"), L("저장"), enabled = !taken && (!own || name.text.isNotBlank() && at.startsWith("http") && "%s" in at), no = { ui.sheet = null }) {
        ui.sheet = null; b.set { l -> l.copy(words = if (w.isEmpty()) l.words - id else l.words + (id to w), finders = l.finders.map { if (it.id == id) it.copy(name = name.text.trim(), url = at) else it }) }
    }
}

/** 언어: 엔소의 언어, 사이트에 알려 줄 언어, 번역. */
@Composable
fun SpeechScreen() {
    val ui = LocalUi.current; val b = ui.browser; val local by b.local.collectAsState(); val context = androidx.compose.ui.platform.LocalContext.current; val activity = LocalActivity.current
    var spoken by remember { mutableStateOf(Lang.picked(context)) }; val all = listOf("" to L("폰 설정 따르기"), "ko" to L("한국어"), "en" to "English")
    Pane(L("언어")) {
        Item(L("언어 (Language)"), all.firstOrNull { it.first == spoken }?.second, onClick = {
            ui.sheet = Sheet.Pick(L("언어"), all.map { (tag, name) -> Choice(name, on = tag == spoken) {
                if (Lang.would(context, tag) == Lang.en) { Lang.pick(context, tag); spoken = tag }
                else ui.sheet = Sheet.Confirm(L("언어를 바꿀까요?"), if (local.safe.stay) L("엔소가 한 번 다시 켜져요") else L("엔소가 한 번 다시 켜져요. 열어 둔 비밀 탭은 닫혀요"), L("바꾸기")) { Lang.pick(context, tag); activity.again() }
            } })
        })
        Item(L("웹사이트의 언어"), tags(Zen.tongues.now()).joinToString(", ") { spell(it) }.ifEmpty { L("폰 설정 따르기") }, onClick = { ui.show2(Screen.Locales) })
        Head(L("번역"))
        Toggle(L("웹페이지 번역"), Zen.translate, L("폰 안에서 번역하고, 페이지의 글을 밖으로 보내지 않아요"))
        if (Zen.translate.now()) {
            Toggle(L("다른 언어의 페이지에서 번역을 권하기"), Zen.offer)
            Item(L("늘 번역할 언어와 번역하지 않을 언어"), if (local.mine.always.isEmpty()) null else L("{0}는 저절로 번역해요", local.mine.always.sorted().joinToString(", ") { tongue(it) ?: it }), onClick = { ui.show2(Screen.Tongues) })
        }
    }
}

/** 사이트에 알려 줄 언어들. 젠은 ‘ko-KR,ko,en-US,en’처럼 적어 둬요. */
fun tags(text: String) = text.split(",").map(String::trim).filter { it.isNotEmpty() && ';' !in it }
private fun spell(tag: String): String = Locale.forLanguageTag(tag).getDisplayName(Lang.locale).ifBlank { tag }
private val WORLD = listOf("ko-KR", "ko", "en-US", "en-GB", "en", "ja", "zh-CN", "zh-TW", "zh", "es-ES", "es", "fr", "de", "it", "pt-BR", "pt-PT", "ru", "vi", "th", "id", "tr", "ar", "hi", "nl", "pl", "sv-SE", "uk", "cs", "el", "he", "hu", "da", "fi", "nb-NO", "ro", "ms", "fil", "mn")

/** 웹사이트의 언어. 위에 있는 언어를 먼저 보여 달라고 사이트에 알려요. */
@Composable
fun LocalesScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val all = tags(Zen.tongues.now())
    fun save(l: List<String>) = b.put(Zen.tongues, l.joinToString(","))
    Frame(L("웹사이트의 언어"), trailing = { IconButton(Ic.plus, L("언어 추가"), ink.cardText) { val have = all.ifEmpty { b.phoneTags() }; ui.sheet = Sheet.Pick(L("언어 추가"), WORLD.filter { it !in have }.map { t -> Choice(spell(t)) { save(have + t) } }) } }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Label(if (all.isEmpty()) L("지금은 폰의 언어 순서를 그대로 알려요. 언어를 추가하면 따로 정할 수 있어요.") else L("위에 있는 언어로 먼저 보여 달라고 사이트에 알려요."), ink.cardFaint, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), size = 13.sp, lines = 3) }
            itemsIndexed(all.ifEmpty { b.phoneTags() }, key = { _, t -> t }) { i, t -> Item(spell(t)) { if (all.isNotEmpty()) {
                if (i > 0) IconButton(Ic.up, L("위로 옮기기"), ink.cardFaint, box = 40.dp, size = 18.dp) { save(all.toMutableList().apply { add(i - 1, removeAt(i)) }) }
                IconButton(Ic.close, L("빼기"), ink.cardFaint, box = 40.dp, size = 15.dp) { save(all - t) }
            } } }
            if (all.isNotEmpty()) item { Item(L("폰 설정 따르기"), onClick = { save(emptyList()) }) { Icon(Ic.reload, ink.cardFaint, 19.dp) } }
        }
    }
}

/** 폰에 정해 둔 언어. */
fun Browser.phoneTags(): List<String> = android.content.res.Resources.getSystem().configuration.locales.let { l -> (0 until l.size()).map { l[it].let { x -> if (x.country.isEmpty()) x.language else "${x.language}-${x.country}" } } }.distinct()

/** 연동: 메일이나 문서처럼, 고정한 탭의 새 소식을 메뉴에서 바로 보기. */
@Composable
fun TiesScreen() {
    val on = Zen.links.now()
    Pane(L("연동")) {
        Toggle(L("고정한 탭과 에센셜의 새 소식 보기"), Zen.links, L("탭을 길게 누르면 메뉴 위에 나와요. 그 탭의 로그인으로 폰에서 바로 읽고, 다른 곳으로 보내지 않아요"))
        if (on) {
            Head(L("서비스"))
            @Composable fun One(url: String, name: String, p: Pref<Boolean>) { val b = LocalUi.current.browser; Item(name, lead = { Favicon(url, null, null, 21.dp) }) { Switch(p.now()) { v -> b.put(p, v) } } }
            One("https://mail.google.com", L("Gmail의 안 읽은 메일"), Zen.gmail)
            One("https://www.notion.so", L("노션의 최근 페이지"), Zen.notion)
            One("https://www.figma.com", L("피그마의 최근 파일"), Zen.figma)
        }
    }
}

/** 고급: 탐색, 미디어, 창, 페이지의 모습. */
@Composable
fun MoreScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val m = local.mine
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    Pane(L("고급")) {
        Head(L("탐색"))
        Item(L("당겨서 새로고침"), L("페이지 맨 위에서 아래로 당기면 새로고침해요")) { Switch(m.tug) { on -> set { it.copy(tug = on) } } }
        Item(L("음량 버튼으로 넘기기"), L("음악이 나오지 않을 때, 음량 버튼으로 페이지를 넘겨요")) { Switch(m.keys) { on -> set { it.copy(keys = on) } } }
        Toggle(L("부드러운 스크롤 사용"), Zen.smooth, L("키보드와 마우스로 넘길 때예요"))
        Toggle(L("페이지에서 항상 커서 키로 이동하기"), Zen.caret)
        Toggle(L("입력을 시작하면 바로 페이지에서 찾기"), Zen.seek)
        Head(L("영상과 소리"))
        Toggle(L("DRM으로 보호된 영상 재생하기"), Zen.drm)
        Toggle(L("영상에 PIP 버튼 표시하기"), Zen.pip)
        Item(L("영상에 플레이어 버튼 표시하기"), L("누르면 화면 가득 띄우고 손짓으로 조작해요. 유튜브는 유튜브의 플레이어를 써요")) { Switch(m.player) { on -> set { it.copy(player = on) } } }
        Item(L("영상 탭을 떠나면 PIP로 보기"), L("다른 탭으로 가도 작은 창으로 이어 봐요")) { Switch(m.mini) { on -> set { it.copy(mini = on) } } }
        Item(L("백그라운드 재생"), if (m.play) L("다른 앱을 쓰거나 화면을 꺼도 소리가 이어져요") else L("앱을 나가거나 화면을 끄면 영상과 음악이 멈춰요")) { Switch(m.play) { on -> set { it.copy(play = on) } } }
        Head(L("창"))
        Toggle(L("탭을 옮길 때 진동으로 알려 주기"), Zen.haptic)
        Toggle(L("하단 바가 숨어 있을 때 탭을 바꾸면 잠깐 보여 주기"), Zen.flash)
        Head(L("페이지의 모습"))
        Item(L("확대하면 글줄 맞추기"), L("두 손가락으로 키우면 글이 화면 폭에 맞게 다시 흘러요")) { Switch(m.wrap) { on -> set { it.copy(wrap = on) } } }
        Item(L("모든 사이트 부스트"), L("모든 페이지의 글꼴, 색, 크기를 한 번에 바꿔요"), onClick = { ui.sheet = Sheet.Boost("*") }) { if (local.boosts["*"]?.on == true) Label(L("켜짐"), ink.cardFaint, size = 14.sp) }
    }
}

/** 권한: 사이트가 할 수 있는 일. */
@Composable
fun RightsScreen() {
    val ui = LocalUi.current; val b = ui.browser; val local by b.local.collectAsState(); val s = local.safe
    fun set(change: (Safe) -> Safe) = b.set { it.copy(safe = change(it.safe)) }
    Pane(L("권한")) {
        Item(L("웹사이트 알림"), if (!s.notices) L("꺼짐") else if (local.mine.live) L("앱을 닫아도 바로 받아요") else L("사이트가 알림을 보내면 폰 알림으로 와요"), onClick = { ui.show2(Screen.Notices) })
        Pickers(L("새 창과 팝업"), s.popups, POPUPS) { v -> set { it.copy(popups = v as String) } }
        Item(L("다른 앱 열기"), if (s.apps == "off") L("페이지가 앱을 열지 못하게 막아요") else L("페이지가 앱을 열려고 하면 먼저 물어봐요")) { Switch(s.apps != "off") { on -> set { it.copy(apps = if (on) "ask" else "off") } } }
        Item(L("사이트별 설정"), L("위치, 카메라, 마이크를 허락하거나 막은 사이트"), onClick = { ui.show2(Screen.Sites) })
    }
}

/** 엔진을 만든 날. 이 날까지 나온 보안 수정이 들어 있어요. */
private fun engineDay(): String = java.time.LocalDate.parse(org.mozilla.geckoview.BuildConfig.MOZ_APP_BUILDID.take(8), java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
    .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(if (Lang.en) java.util.Locale.ENGLISH else java.util.Locale.KOREAN))

/** 보고 있는 사이트 말고 앱이 스스로 연결하는 서버들. 코드에서 새 서버를 쓰면 여기에도 적어요. */
@Composable
fun CallsScreen() = Pane(L("엔소가 연결하는 곳")) {
    val ink = LocalInk.current; val local by LocalUi.current.browser.local.collectAsState()
    Label(L("보고 있는 사이트 말고 엔소가 스스로 연결하는 서버예요. 쓰지 않는 기능의 서버에는 연결하지 않아요."), ink.cardFaint, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), size = 13.sp, lines = 4)
    Item(L("광고 차단 목록"), "easylist.to, raw.githubusercontent.com, cdn.jsdelivr.net, unpkg.com, secure.fanboy.co.nz")
    if (local.ads.own.isNotEmpty()) Item(L("직접 넣은 차단 목록"), local.ads.own.keys.joinToString(", ") { host(it) })
    Item(L("위험한 사이트 막기"), "safebrowsing.googleapis.com")
    Item(L("추적 차단 목록, 인증서, 번역 자료"), "*.services.mozilla.com, *.cdn.mozilla.net")
    Item(L("PC 젠과 동기화"), "accounts.firefox.com, *.accounts.firefox.com, *.services.mozilla.com")
    Item(L("웹사이트 알림"), "push.services.mozilla.com")
    Item(L("확장 프로그램"), "addons.mozilla.org")
    Item(L("검색어 추천"), L("고른 검색 엔진의 서버예요. 비밀 탭에서는 설정에서 켰을 때만 보내요."))
    Item(L("보안 DNS"), L("설정에서 고른 곳에만 연결해요"))
    Item(L("라이브 폴더"), L("폴더에 넣은 서비스에만 연결해요"))
}

/** 엔소 정보. */
@Composable
fun AboutScreen() {
    val ui = LocalUi.current; val ink = LocalInk.current
    fun go(url: String) { ui.screens.clear(); ui.browser.open(url) }
    Pane(L("엔소 정보")) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.timmnery.enso.R.mipmap.ic_ink_mono), null, Modifier.offset(x = (-14).dp).size(76.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(ink.cardText))
            Label(L("엔소 {0}", BuildConfig.VERSION_NAME), ink.cardText, size = 20.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Label(L("Zen Browser나 Mozilla가 만든 앱이 아니에요."), ink.cardFaint, Modifier.padding(top = 4.dp), size = 13.sp, lines = 2)
        }
        Item(L("홈페이지"), "enso.timmnery.com", onClick = { go("https://enso.timmnery.com" + if (Lang.en) "/en" else "") })
        Item(L("소스 코드"), "github.com/escush/Enso_prototype", onClick = { go("https://github.com/escush/Enso_prototype") })
        Head(L("보안"))
        Item(L("브라우저 엔진"), L("파이어폭스와 같은 Gecko {0}. Mozilla가 {1}에 만든 것을 고치지 않고 써요.", org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION, engineDay()))
        Item(L("엔소가 연결하는 곳"), L("엔소는 서버가 없고, 사용 기록이나 오류 기록을 모으지 않아요"), onClick = { ui.show2(Screen.Calls) })
        Head(L("오픈소스"))
        Label(L("이 앱은 Mozilla의 GeckoView와 Android Components(MPL 2.0)를 써요. 색 계산은 Zen Browser(MPL 2.0), 아이콘은 Ionicons(MIT)에서 가져왔어요. 광고 차단은 uBlock Origin(GPL 3.0), 필터 목록은 EasyList(GPL 3.0)와 filterslists-KO(GPL 3.0)예요. 어두운 페이지는 Dark Reader(MIT)로 만들어요."), ink.cardFaint, Modifier.padding(horizontal = 20.dp), size = 14.sp, lines = 14)
    }
}
