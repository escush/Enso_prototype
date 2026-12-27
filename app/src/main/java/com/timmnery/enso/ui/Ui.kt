package com.timmnery.enso.ui

import com.timmnery.enso.L
import androidx.compose.runtime.*
import com.timmnery.enso.Browser
import com.timmnery.enso.Core
import com.timmnery.enso.core.Library
import com.timmnery.enso.core.Rec
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.findTabOrCustomTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.feature.readerview.ReaderViewFeature
import mozilla.components.feature.readerview.view.ReaderViewControlsView

/** 화면 위에 뜨는 것. 한 번에 하나만 떠요. */
sealed interface Sheet {
    data class Command(val text: String, val newTab: Boolean) : Sheet
    data class TabMenu(val id: String) : Sheet
    data class FolderMenu(val id: String) : Sheet
    data class SpaceMenu(val id: String) : Sheet
    data class SpaceEdit(val id: String?) : Sheet
    data class Theme(val id: String) : Sheet
    data class Pick(val title: String, val items: List<Choice>) : Sheet
    data class Ask(val title: String, val value: String, val hint: String, val ok: String = L("확인"), val done: (String) -> Unit) : Sheet
    data class Confirm(val title: String, val body: String, val ok: String, val danger: Boolean = true, val done: () -> Unit) : Sheet
    data class Boost(val site: String) : Sheet
    data class Link(val tab: String, val hit: mozilla.components.concept.engine.HitResult) : Sheet
    data class Download(val name: String, val size: String?, val again: Boolean, val ok: (String) -> Unit, val later: ((String) -> Unit)?, val open: () -> Unit, val no: () -> Unit, val view: ((String) -> Unit)? = null) : Sheet
    data class Permission(val name: String, val items: List<String>, val done: (Boolean) -> Unit) : Sheet
    data class SplitWith(val id: String) : Sheet
    /** 나눠 본 칸 사이의 선을 눌렀을 때. */
    data class SplitMenu(val id: String) : Sheet
    data class Move(val id: String) : Sheet
    data class Feed(val folder: String?) : Sheet
    data object PageMenu : Sheet
    data object New : Sheet
    data object Find : Sheet
    data object Reader : Sheet
    data object Wipe : Sheet
    /** 비트워든을 설치하고 켜는 순서. */
    data object Vault : Sheet
    data object Finder : Sheet
    data class Site(val id: String) : Sheet
    data object Translate : Sheet
    /** 고른 글 번역. 언어를 직접 골랐으면 [from], [to]에 담겨요. */
    data class Words(val text: String, val from: String? = null, val to: String? = null, val turn: Int = 0) : Sheet
    /** 이 페이지를 폰에 앱으로 설치하기. */
    data class Install(val tab: String) : Sheet
    /** 시작 페이지 꾸미기. */
    data object Dress : Sheet
    data object Films : Sheet
    /** TV로 보내기. [film]이 null이면 지금 보는 영상이에요. */
    data class Tv(val film: com.timmnery.enso.Film?) : Sheet
    data object Memos : Sheet
    data object Filter : Sheet
    data object Size : Sheet
    data object Night : Sheet
    data object Extras : Sheet
    data class Popup(val ext: String) : Sheet
    /** 도구 하나를 고르기. 없음이면 null을 돌려줘요. */
    data class Tools(val title: String, val now: String?, val except: String, val none: Boolean = true, val done: (String?) -> Unit) : Sheet
    /** 단축키 하나의 키 바꾸기. */
    data class Key(val id: String) : Sheet
    /** 컨테이너 만들기와 고치기. */
    data class Box(val id: String?) : Sheet
    /** 검색 엔진의 이름과 키워드 바꾸기. */
    data class Engine(val id: String) : Sheet
}

/** 폰에 있는 파일. [outside]면 다른 앱에서 연 거라서, 닫으면 그 앱으로 돌아가요. [from]은 파일을 고른 화면(다운로드 목록 같은 곳)이에요. */
class Opened(val uri: android.net.Uri, val name: String, val outside: Boolean, val from: Screen? = null)

class Choice(val label: String, val glyph: Glyph? = null, val rec: Rec? = null, val on: Boolean = false, val run: () -> Unit)

/** 화면 전체를 덮는 것. */
sealed interface Screen {
    data class Library(val section: Int = 0) : Screen
    data object Settings : Screen
    data object Connect : Screen
    data object Addons : Screen
    data object Routes : Screen
    data object Safe : Screen
    data object Sites : Screen
    data object Passwords : Screen
    data object Cards : Screen
    data class Card(val id: String?) : Screen
    data object Places : Screen
    data class Place(val id: String?) : Screen
    /** 설정의 갈래들. */
    data object Mine : Screen
    data object Dock : Screen
    data object Tabs : Screen
    data object Boxes : Screen
    data object Links : Screen
    data object Speech : Screen
    data object Locales : Screen
    data object Ties : Screen
    data object More : Screen
    data object Rights : Screen
    data object About : Screen
    data object Calls : Screen
    data object Ads : Screen
    data object Search : Screen
    data object Fill : Screen
    data object Usual : Screen
    data object Data : Screen
    data object Ease : Screen
    data object Keys : Screen
    data object Notices : Screen
    /** 설치한 웹앱들. */
    data object Apps : Screen
    data object Tongues : Screen
    data class Paper(val uri: android.net.Uri, val name: String) : Screen
    data object Bar : Screen
    data object Menu : Screen
    data object Scan : Screen
    data class Images(val all: List<com.timmnery.enso.Picture>) : Screen
    data object Welcome : Screen
}

@Stable
class Ui(val core: Core) {
    val browser: Browser get() = core.browser
    var sheet by mutableStateOf<Sheet?>(null)
    val screens = mutableStateListOf<Screen>()
    /** 좁은 화면에서 옆에서 나오는 사이드바. 넓은 화면의 축소 모드에서도 써요. */
    var drawer by mutableStateOf(false)
    var wide by mutableStateOf(false)
    /** 설정에서 배치를 고치는 화면. true면 펼친 화면이고, null이면 지금 화면이에요. */
    var desk by mutableStateOf<Boolean?>(null)
    /** 동영상 전체 화면. */
    var full by mutableStateOf(false)
    /** 플레이어로 보는 영상. 그동안 [full]도 켜져 있어요. */
    var player by mutableStateOf<Player?>(null)
    /** 설치한 웹앱의 창이면 그 창. 브라우저 화면이면 null이에요. */
    var solo: com.timmnery.enso.Solo? = null
    /** 폰을 가로로 반쯤 접었을 때 접힌 곳. [flat]이면 이번에는 조작판 없이 화면을 다 써요. */
    var hinge by mutableStateOf<android.graphics.Rect?>(null)
    var flat by mutableStateOf(false)
    /** 한 손 모드: 페이지의 위쪽을 엄지가 닿는 곳까지 내려요. */
    var low by mutableStateOf(false)
    /** 나눠 본 칸의 크기(가로, 세로 비율)와, 화면이 좁고 길어서 좌우를 위아래로 바꿔 보여 주는 중인지. */
    /** 링크를 나란히 보는 동안 사이드바가 비켜 있으면 그 나눠 보기. [firm]은 비키지 않기로 한 나눠 보기예요. */
    var tuck by mutableStateOf<String?>(null); var firm by mutableStateOf<String?>(null)
    val docked get() = wide && !browser.local.value.compact && tuck == null
    val ratios = mutableStateMapOf<String, androidx.compose.ui.geometry.Offset>()
    var tall by mutableStateOf(false)
    /** 뒤로 쓸기를 얼마나 당겼는지(0~1)와 어느 쪽에서 당기는지(왼쪽 1, 오른쪽 -1). */
    var pull by mutableFloatStateOf(0f)
    /** 작은 창으로 이어 보는 영상, 그 창이 붙어 있는 구석(0은 왼쪽과 위, 1은 오른쪽과 아래), 지금 보이는 탭들, 탭마다 마지막에 그려진 크기와 그 위에 겹친 막대의 높이. */
    var mini by mutableStateOf<Mini?>(null)
    var corner by mutableStateOf(androidx.compose.ui.geometry.Offset(1f, 1f))
    var showing = emptyList<String>()
    val stay = core.stay
    val panes = mutableMapOf<String, Pair<androidx.compose.ui.unit.IntSize, Int>>()
    /** 폰에 있는 파일을 열어 보는 중이면 그 파일. */
    var file by mutableStateOf<Opened?>(null)
    var edge by mutableIntStateOf(1)
    /** 아래 막대를 숨길지. [hide]는 움직이는 중간값으로, 0이면 다 보이고 1이면 숨어요. */
    var hidden by mutableStateOf(false)
    var hide by mutableFloatStateOf(0f)
    var reader: ReaderViewFeature? = null
    /** 화면을 켜 두는 중인지, 쓰다 만 메모, 번역할 때 직접 고른 원래 언어. */
    var awake by mutableStateOf(false)
    var jot by mutableStateOf("")
    var from by mutableStateOf<String?>(null)
    /** ‘페이지에서 찾기’를 열 때 미리 적어 둘 글자. */
    var seed = ""
    /** 단축키를 바꾸려고 방금 누른 키와, 쓸 수 없는 키를 눌렀는지. */
    var caught by mutableStateOf<com.timmnery.enso.core.Combo?>(null)
    var refused by mutableStateOf(false)
    val reading = Reading(this)
    /** 비밀번호 자동 입력에서 고를 계정들. */
    var logins by mutableStateOf<List<mozilla.components.concept.storage.Login>>(emptyList())
    var cards by mutableStateOf<List<mozilla.components.concept.storage.CreditCardEntry>>(emptyList())
    var places by mutableStateOf<List<mozilla.components.concept.storage.Address>>(emptyList())
    /** 화면 자판의 자리. */
    val board = Board()
    /** 지금 무엇이 위에 떠 있으면 true. */
    val covered get() = sheet != null || screens.isNotEmpty()
    /** 페이지를 보면서 쓰는 카드가 아니라, 페이지를 덮은 것이 자판을 쓰고 있어요. */
    val apart get() = covered && !(sheet == Sheet.Find && screens.isEmpty())

    /** 설정의 갈래에 들어갔다 나와도 목록은 보던 자리에 있어요. */
    var place = androidx.compose.foundation.ScrollState(0)

    fun show(s: Screen) { if (s == Screen.Settings) place = androidx.compose.foundation.ScrollState(0); desk = null; sheet = null; drawer = false; screens += s }
    fun address() { if (shut()) return door { address() }; val t = browser.current; sheet = Sheet.Command(t?.content?.url?.takeIf { it.startsWith("http") }.orEmpty(), newTab = t == null) }
    /** 새 탭을 열어요. 고정한 사이트를 보기로 했으면 그 화면이, 아니면 검색창이 바로 나와요. 이미 그 화면이거나 비밀 탭이면 검색창이에요. */
    fun newTab() {
        if (shut()) return door { newTab() }
        if (browser.local.value.mine.tab != "page" || browser.secret.value || browser.home.value && (browser.fresh.value || docked)) sheet = Sheet.Command("", newTab = true)
        else { sheet = null; drawer = false; low = false; browser.blank() }
    }
    /** 잠긴 비밀 탭을 보는 중이면 true. 그때는 지문을 확인하고 나서 주소창을 열어요. */
    private fun shut() = browser.secret.value && browser.veiled
    /** 비밀 탭이 잠겨 있으면 지문을 확인한 다음에 해요. 열려 있으면 바로 해요. */
    var door: (() -> Unit) -> Unit = { it() }
    fun newSecret() = door { browser.secret.value = true; browser.home.value = true; drawer = false; newTab() }
    fun picked() { drawer = false }
    /** 길게 누르거나 쓸었을 때 할 일로 고른 기능을 해요. 고른 게 없거나 지금 할 수 없으면 원래 일을 해요. */
    fun chosen(id: String, tab: String?, activity: com.timmnery.enso.MainActivity, usual: () -> Unit) { val t = BY_ID[id]; if (t == null || t.page && tab == null) usual() else t.run(this, tab.orEmpty(), activity) }
}

/** 읽기 모드의 글꼴·크기·배경. 값은 엔진 쪽 부품이 기억해요. */
class Reading(private val ui: Ui) : ReaderViewControlsView {
    override var listener: ReaderViewControlsView.Listener? = null
    var face by mutableStateOf(ReaderViewFeature.FontType.SANSSERIF); private set
    var size by mutableIntStateOf(3); private set
    var tone by mutableStateOf(ReaderViewFeature.ColorScheme.LIGHT); private set
    override fun setFont(font: ReaderViewFeature.FontType) { face = font }
    override fun setFontSize(size: Int) { this.size = size }
    override fun setColorScheme(scheme: ReaderViewFeature.ColorScheme) { tone = scheme }
    override fun showControls() { ui.sheet = Sheet.Reader }
    override fun hideControls() { if (ui.sheet == Sheet.Reader) ui.sheet = null }
    override fun tryInflate() = false
    override fun asView() = error(L("화면이 따로 없어요"))
    fun pick(f: ReaderViewFeature.FontType) { face = f; listener?.onFontChanged(f) }
    fun pick(c: ReaderViewFeature.ColorScheme) { tone = c; listener?.onColorSchemeChanged(c) }
    fun step(up: Boolean) { listener?.let { size = if (up) it.onFontSizeIncreased() else it.onFontSizeDecreased() } }
}

val LocalActivity = staticCompositionLocalOf<com.timmnery.enso.MainActivity> { error("no activity") }
/** 브라우저 화면과 웹앱 화면이 함께 쓰는 것만 필요할 때. */
val LocalStage = staticCompositionLocalOf<com.timmnery.enso.Stage> { error("no stage") }
val LocalUi = staticCompositionLocalOf<Ui> { error("no ui") }

@Composable
fun library(): Library { val ui = LocalUi.current; val s by ui.core.side.collectAsState(); return s.library }

/** 엔진 상태에서 필요한 부분만 지켜봐요. */
@Composable
fun <T> watch(vararg keys: Any?, pick: (BrowserState) -> T): T {
    val store = LocalUi.current.core.store
    val flow = remember(store, *keys) { store.stateFlow.map(pick).distinctUntilChanged() }
    val value by flow.collectAsState(remember(store, *keys) { pick(store.state) })
    return value
}

/** 지금 화면에 보이는 탭의 id. 첫 화면이면 null이에요. */
@Composable
fun currentId(): String? {
    val ui = LocalUi.current; ui.solo?.let { return it.top }
    val home by ui.browser.home.collectAsState(); val sealed by ui.core.guard.sealed.collectAsState()
    val id = watch(sealed) { s -> s.selectedTabId?.takeUnless { sealed && s.tab(it)?.content?.private == true } }
    return id.takeIf { !home }
}

/** 새 탭 화면을 보고 있으면 true. */
@Composable
fun blank(): Boolean { val b = LocalUi.current.browser; val home by b.home.collectAsState(); val fresh by b.fresh.collectAsState(); val secret by b.secret.collectAsState(); return home && fresh && !secret }

/** 비밀 탭이 잠겨서 가려져 있으면 true. */
@Composable
fun veiled(): Boolean { val sealed by LocalUi.current.core.guard.sealed.collectAsState(); return watch(sealed) { s -> sealed && s.tabs.any { it.content.private } } }

fun BrowserState.tab(id: String?) = id?.let { findTab(it) }
/** 웹앱 창의 페이지까지 찾아요. */
fun BrowserState.page(id: String?): mozilla.components.browser.state.state.SessionState? = id?.let { findTabOrCustomTab(it) }
