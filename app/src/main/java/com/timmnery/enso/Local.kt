package com.timmnery.enso

import kotlinx.serialization.Serializable

/** 이 폰에만 있는 설정과 상태. 동기화하지 않아요. */
@Serializable
data class Local(
    val space: String? = null,
    /** 스페이스마다 마지막으로 보던 탭. */
    val last: Map<String, String> = emptyMap(),
    val collapsed: Set<String> = emptySet(),
    val compact: Boolean = true,
    val sidebarWidth: Int = 248,
    val closed: List<Closed> = emptyList(),
    val boosts: Map<String, Boost> = emptyMap(),
    val routes: List<Route> = emptyList(),
    val locked: Set<String> = emptySet(),
    val engine: String = "google",
    val finders: List<Finder> = emptyList(),
    val suggest: Boolean = true,
    /** 주소창에 전에 본 페이지와 검색한 말 보이기. */
    val past: Boolean = true,
    val desktop: Set<String> = emptySet(),
    val adblock: Boolean = false,
    val ads: Ads = Ads(),
    val welcomed: Boolean = false,
    /** 라이브 폴더가 마지막으로 가져온 글. */
    val feeds: Map<String, Feed> = emptyMap(),
    val dark: Boolean? = null,
    val safe: Safe = Safe(),
    val mine: Mine = Mine(),
    val memos: List<Memo> = emptyList(),
    /** 자바스크립트나 이미지를 꺼 둔 사이트. */
    val blocks: Map<String, Block> = emptyMap(),
    /** 팝업을 늘 열거나 늘 막기로 한 사이트. */
    val popups: Map<String, Boolean> = emptyMap(),
    /** 사이트마다 크게 보거나 작게 보는 정도(%). */
    val zooms: Map<String, Int> = emptyMap(),
    /** 와이파이를 기다리는 다운로드. */
    val waiting: List<Wait> = emptyList(),
    /** 한 번 물어본 것은 다시 묻지 않아요. */
    val offered: Set<String> = emptySet(),
) {
    /** 앱에 들어 있는 가벼운 광고 차단을 쓰는지. */
    val light get() = adblock && ads.strong == false
}

@Serializable data class Memo(val id: String, val text: String, val at: Long = 0, val url: String? = null)
@Serializable data class Wait(val url: String, val name: String? = null, val type: String? = null, val page: String? = null, val size: Long? = null)
@Serializable data class Block(val js: Boolean = false, val img: Boolean = false)

/** 앱의 생김새와 손놀림. */
@Serializable data class Mine(
    /** 하단 바 버튼. 이름은 ui의 Tool에 있어요. */
    val left: List<String> = listOf("list"), val right: List<String> = listOf("menu"),
    /** 바의 모양: one(한 줄), two(주소창 아래에 버튼 줄). two일 때는 [second]를 써요. */
    val bar: String = "one", val second: List<String> = listOf("back", "forward", "list", "plus", "menu"),
    /** 버튼을 길게 누르면 할 일. */
    val holds: Map<String, String> = emptyMap(),
    /** 메뉴에 보일 것과 순서. */
    val menu: List<String> = MENU,
    val hideBar: Boolean = true,
    /** 바를 옆으로 쓸 때: tab, space, none */
    val swipe: String = "tab",
    /** 바에 보일 글자: site, title, url */
    val label: String = "site",
    /** 목록의 줄 높이와 모서리 둥글기. */
    val row: Int = 41, val corner: Int = 14,
    /** 에센셜을 한 줄에 몇 개. 0이면 알아서. */
    val perRow: Int = 0,
    /** 웹페이지 글자 크기. 0이면 폰 설정을 따라요. */
    val text: Int = 100,
    /** 앱을 열 때: last, home */
    val start: String = "last",
    /** 새 탭을 누르면: search는 바로 검색창, page는 고정한 사이트를 모은 화면 */
    val tab: String = "search",
    /** 화면 필터의 어둡기(0~80)와 따뜻한 색. */
    val filter: Int = 0, val warm: Boolean = false,
    /** 화면 맨 위까지 채우기: [fill]은 시계를 보이는 채로 페이지를 그 뒤까지, [clean]은 시계도 숨기고 꽉 채워요. */
    val fill: Boolean = false, val clean: Boolean = false,
    /** 음량 버튼으로 페이지 넘기기, 백그라운드 재생. */
    val keys: Boolean = false, val play: Boolean = false,
    /** 번역할 언어. 비어 있으면 폰의 언어예요. */
    val lang: String = "",
    /** 저절로 번역할 언어, 권하지 않을 언어, 번역하지 않을 사이트. */
    val always: Set<String> = emptySet(), val never: Set<String> = emptySet(), val still: Set<String> = emptySet(),
    /** 접근성: 영상 자동 재생, 소리 나는 영상도 자동 재생, 움직임 줄이기. */
    val auto: Boolean = false, val loud: Boolean = false, val calm: Boolean = false,
    /** 주소창을 위로 쓸 때와 길게 누를 때 할 일. 비어 있으면 원래대로예요. */
    val up: String = "", val hold: String = "",
    /** 와이파이에서만 받기, 받기 전에 이름 확인하기. */
    val wifi: Boolean = false, val ask: Boolean = true,
    /** 받을 폴더의 주소. 비어 있으면 폰의 다운로드 폴더예요. */
    val folder: String = "",
    /** 두 손가락으로 확대하면 글줄을 화면 폭에 맞추기. */
    val wrap: Boolean = false,
    /** 웹페이지에 쓸 내 글꼴의 이름. */
    val face: String = "",
    /** 앱을 닫아도 웹사이트 알림을 바로 받기. */
    val live: Boolean = false,
    /** 당겨서 새로고침, 다른 탭을 볼 때 영상을 작은 창으로 이어 보기. */
    val tug: Boolean = true, val mini: Boolean = true,
    /** 손으로 바꾼 작은 창의 크기. 1이 처음 크기예요. */
    val scale: Float = 1f,
    /** 직접 바꾼 단축키. 빈 글자면 없앤 거예요. */
    val shortcuts: Map<String, String> = emptyMap(),
)

/** 느린 가상 폰에서 시험할 때만, 잠깐 떴다 사라지는 것을 더 오래 둬요. */
val SLOW = if (BuildConfig.TEST) 5L else 1L

/** 처음 메뉴. 많이 쓰는 것만 18개예요. 펼친 화면(6칸)에서는 한 쪽, 접은 화면(4칸)에서는 앞의 12개가 첫 쪽이에요. */
val MENU = listOf(
    "plus", "secret", "forward", "reload",
    "bookmark", "bookmarks", "library", "downloads",
    "share", "scrap", "translate", "find",
    "split", "addons", "desktop", "dark", "reader", "shortcut",
)

/** 직접 추가한 검색 엔진. */
@Serializable data class Finder(val id: String, val name: String, val url: String)

@Serializable data class Closed(val url: String, val title: String, val space: String?, val container: String?, val at: Long)

/** 사이트 하나의 모습을 바꾸는 설정. 젠의 부스트와 같은 항목이에요. */
@Serializable data class Boost(
    val name: String = L("내 부스트"), val on: Boolean = true,
    val color: String? = null, val strength: Float = .5f, val invert: Boolean = false,
    val brightness: Float = 1f, val contrast: Float = 1f, val saturation: Float = 1f,
    val font: String = "", val size: Int = 100, val case: String = "none",
    val zap: List<String> = emptyList(), val css: String = "",
)

@Serializable data class Route(val id: String, val match: String = "contains", val text: String = "", val space: String? = null)
@Serializable data class FeedItem(val url: String, val title: String, val at: Long = 0)
@Serializable data class Feed(val at: Long = 0, val items: List<FeedItem> = emptyList(), val error: String? = null)

class Engine(val id: String, val name: String, val url: String, val suggest: String)

val SEARCH = listOf(
    Engine("google", "Google", "https://www.google.com/search?q=%s", "https://suggestqueries.google.com/complete/search?client=firefox&q=%s"),
    Engine("naver", L("네이버"), "https://search.naver.com/search.naver?query=%s", "https://ac.search.naver.com/nx/ac?q=%s&st=100&r_format=json&r_enc=UTF-8&q_enc=UTF-8"),
    Engine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/ac/?type=list&q=%s"),
    Engine("bing", "Bing", "https://www.bing.com/search?q=%s", "https://api.bing.com/osjson.aspx?query=%s"),
)

/** 고를 수 있는 검색 엔진 전부. */
val Local.searches: List<Engine> get() = SEARCH + finders.map { Engine(it.id, it.name, it.url, "") }
val Local.search: Engine get() = searches.firstOrNull { it.id == engine } ?: SEARCH.first()
