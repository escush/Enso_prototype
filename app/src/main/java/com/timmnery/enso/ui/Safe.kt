package com.timmnery.enso.ui

import com.timmnery.enso.Fills
import com.timmnery.enso.Note
import com.timmnery.enso.Step
import com.timmnery.enso.L
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.DNS
import com.timmnery.enso.Safe
import com.timmnery.enso.host
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.findTab
import mozilla.components.concept.engine.Engine as Gecko
import mozilla.components.concept.engine.EngineSession.TrackingProtectionPolicy.TrackingCategory
import mozilla.components.concept.engine.content.blocking.Tracker
import mozilla.components.concept.engine.content.blocking.TrackingProtectionException
import mozilla.components.concept.engine.permission.SitePermissions
import mozilla.components.concept.engine.permission.SitePermissions.AutoplayStatus
import mozilla.components.concept.engine.permission.SitePermissions.Status
import mozilla.components.concept.storage.Login
import mozilla.components.support.ktx.kotlin.getOrigin

private val SHIELDS = listOf("strict" to L("엄격"), "standard" to L("표준"), "off" to L("끄기"))
private val STAYS = listOf(false to L("비밀 탭 모두 닫기"), true to L("비밀 탭 유지 (사이트 로그인은 풀려요)"))
private val WIPES = listOf("cookies" to L("쿠키와 사이트 데이터"), "cache" to L("캐시된 파일"), "history" to L("방문 기록"))

@Composable
fun SafeScreen() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val ink = LocalInk.current; val activity = LocalActivity.current; val scope = rememberCoroutineScope()
    val local by b.local.collectAsState(); val s = local.safe
    fun set(change: (Safe) -> Safe) = b.set { it.copy(safe = change(it.safe)) }
    var total by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { core.guard.tracking.fetchTotalTrackersBlocked({ total = it }) }
    Frame(L("개인 정보 및 보안")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Head(L("추적 방지"))
            Item(L("추적 방지 기능"), when (s.shield) { "strict" -> L("엄격 · 추적기, 지문 추적, 추적용 주소까지 막아요"); "standard" -> L("표준 · 잘 알려진 추적기를 막아요"); else -> L("꺼짐") }, onClick = {
                ui.sheet = Sheet.Pick(L("추적 방지 기능"), SHIELDS.map { (k, n) -> Choice(n, on = k == s.shield) { set { it.copy(shield = k) } } })
            }) { total?.takeIf { it > 0 }?.let { Label(L("{0}개 막음", it), ink.cardFaint, size = 13.sp) } }
            Item(L("추적 거부 신호 보내기"), L("내 정보를 팔거나 공유하지 말라고 사이트에 알려요")) { Switch(s.signal) { on -> set { it.copy(signal = on) } } }
            Item(L("사이트별 설정"), L("권한을 정했거나 추적 방지를 끈 사이트"), onClick = { ui.show2(Screen.Sites) })
            Head(L("연결"))
            Item(L("HTTPS 전용 모드"), L("암호화되지 않은 사이트는 열기 전에 먼저 물어봐요")) { Switch(s.https) { on -> set { it.copy(https = on) } } }
            Item(L("보안 DNS"), if (s.dns == "off") L("폰 설정 따르기") else if (s.dns == "custom") s.dnsUrl else DNS.first { it.id == s.dns }.name, onClick = {
                ui.sheet = Sheet.Pick(L("보안 DNS"), listOf(Choice(L("폰 설정 따르기"), on = s.dns == "off") { set { it.copy(dns = "off") } }) + DNS.map { d -> Choice(d.name, on = d.id == s.dns) { set { it.copy(dns = d.id) } } } +
                    Choice(L("직접 입력"), on = s.dns == "custom") { ui.sheet = Sheet.Ask(L("보안 DNS 주소"), s.dnsUrl, "https://…/dns-query") { t ->
                        if (t.trim().startsWith("https://")) set { it.copy(dns = "custom", dnsUrl = t.trim()) } else b.note(L("https://로 시작하는 주소를 넣어 주세요")) } })
            })
            if (s.dns != "off") Item(L("보안 DNS만 쓰기"), L("연결되지 않으면 폰의 DNS로 넘어가지 않고 멈춰요")) { Switch(s.dnsOnly) { on -> set { it.copy(dnsOnly = on) } } }
            val names by produceState(emptyList<String>()) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { core.guard.roots() } }
            if (s.trust || names.isNotEmpty()) Item(L("폰에 설치한 인증서 믿기"), names.joinToString(", ").ifEmpty { L("설치한 인증서가 없어요") } + L(" · 유니콘 프로처럼 HTTPS 광고까지 걸러 주는 앱과 함께 쓸 때 켜요")) { Switch(s.trust) { on -> set { it.copy(trust = on) } } }
            Item(L("팝업"), POPUPS.first { it.first == s.popups }.second, onClick = { ui.sheet = Sheet.Pick(L("새 창과 팝업"), POPUPS.map { (k, n) -> Choice(n, on = k == s.popups) { set { it.copy(popups = k) } } }) })
            Item(L("다른 앱 열기"), if (s.apps == "off") L("페이지가 앱을 열지 못하게 막아요") else L("페이지가 앱을 열려고 하면 먼저 물어봐요")) { Switch(s.apps != "off") { on -> set { it.copy(apps = if (on) "ask" else "off") } } }
            Head(L("비밀 탭"))
            Item(L("비밀 탭 잠그기"), L("엔소를 나갔다 오면 지문이나 폰 비밀번호로 열어요")) { Switch(s.seal) { on -> activity.unlock(L("비밀 탭 잠그기")) { set { it.copy(seal = on) } } } }
            Item(L("엔소를 완전히 종료하면"), STAYS.first { it.first == s.stay }.second, onClick = { ui.sheet = Sheet.Pick(L("엔소를 완전히 종료하면"), STAYS.map { (k, n) -> Choice(n, on = k == s.stay) { set { it.copy(stay = k) } } }) })
            Head(L("이 폰에서"))
            Item(L("앱 잠금"), L("앱을 열 때 지문이나 폰 비밀번호를 확인해요")) { Switch(s.lock) { on -> activity.unlock(L("앱 잠금")) { set { it.copy(lock = on) } } } }
            if (!s.lock) Item(L("최근 앱 화면에서 가리기"), L("앱을 전환할 때 보던 페이지가 보이지 않아요")) { Switch(s.cover) { on -> set { it.copy(cover = on) } } }
            Item(L("앱을 닫으면 지우기"), WIPES.filter { it.first in s.wipe }.joinToString(", ") { it.second }.ifEmpty { L("지우지 않아요") }, onClick = { ui.sheet = Sheet.Wipe })
            Item(L("방문 기록 보관"), if (s.days == 0) L("지우지 않고 계속 둬요") else L("{0}일이 지나면 지워요", s.days), onClick = { ui.sheet = Sheet.Pick(L("방문 기록 보관"), listOf(0 to L("계속"), 7 to L("7일"), 30 to L("30일"), 90 to L("90일")).map { (d, n) -> Choice(n, on = d == s.days) { set { it.copy(days = d) } } }) })
            Item(L("인터넷 사용 기록 지우기"), L("쿠키를 지우면 사이트에서 로그아웃돼요"), onClick = {
                ui.sheet = Sheet.Pick(L("무엇을 지울까요?"), (WIPES.map { (k, n) -> n to setOf(k) } + (L("전부") to WIPES.map { it.first }.toSet())).map { (n, k) -> Choice(n) { scope.launch { core.guard.wipe(k); b.note(L("지웠어요")) } } })
            })
        }
    }
}

/** 로그인과 자동 입력: 비밀번호 앱, 엔소에 저장한 비밀번호, 카드와 주소. */
@Composable
fun FillScreen() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val activity = LocalActivity.current; val local by b.local.collectAsState(); val s = local.safe
    fun set(change: (Safe) -> Safe) = b.set { it.copy(safe = change(it.safe)) }
    Frame(L("로그인과 자동 입력")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Head(L("비밀번호 앱"))
            val helper by core.fills.helper.collectAsState(); val step by core.fills.step.collectAsState()
            val said = when (step) {
                Step.NONE -> null; Step.SHOWN -> L("목록이 떴고, 아직 받은 로그인 정보는 없어요"); Step.EMPTY -> L("고른 뒤에 받은 로그인 정보가 없어요")
                Step.GOT -> L("로그인 정보를 받았어요"); Step.DONE -> L("로그인 칸을 채웠어요"); Step.LOST -> L("로그인 정보는 받았지만 칸을 다 채우지 못했어요")
            }
            val best = helper?.id == Fills.BEST
            Item(L("비트워든"), if (best) listOfNotNull(L("로그인을 맡고 있어요"), said).joinToString(" · ") else L("로그인과 패스키를 맡기는 걸 권장해요"), onClick = { ui.sheet = Sheet.Vault })
            if (!best) helper?.let { h ->
                Item(L("폰의 비밀번호 앱"), listOfNotNull(h.name, said).joinToString(" · "), onClick = {
                    fun way(id: String) = set { it.copy(fill = it.fill + (h.id to id)) }
                    ui.sheet = Sheet.Pick(L("{0}에 로그인 칸을 알려 주는 방식", h.name), listOf(Choice(L("사이트 주소와 함께"), on = s.fill[h.id] != "app") { way("site") }, Choice(L("일반 앱의 로그인 칸처럼"), on = s.fill[h.id] == "app") { way("app") }))
                })
            }
            if (helper != null) Item(L("채우고 바로 로그인"), L("고른 뒤에 로그인 버튼이나 다음 버튼까지 눌러 줘요")) { Switch(s.go) { on -> set { it.copy(go = on) } } }
            Head(L("엔소에 저장"))
            Item(L("비밀번호 저장"), L("로그인할 때 저장할지 물어봐요")) { Switch(s.passwords) { on -> set { it.copy(passwords = on) }; if (!on) advise(ui) } }
            Item(L("채우기 전에 확인"), L("저장한 비밀번호를 넣기 전에 지문을 확인해요")) { Switch(s.askFill) { on -> if (on) set { it.copy(askFill = true) } else activity.unlock(L("비밀번호 확인")) { set { it.copy(askFill = false) } } } }
            Item(L("저장한 비밀번호"), null, onClick = { activity.unlock(L("저장한 비밀번호")) { ui.show2(Screen.Passwords) } })
            Head(L("카드와 주소"))
            Item(L("카드 저장하고 채우기"), L("결제할 때 저장할지 물어보고, 다음에 넣어 줘요. 보안 코드는 저장하지 않아요")) { Switch(s.cards) { on -> set { it.copy(cards = on) } } }
            if (s.cards) Item(L("카드를 넣기 전에 확인"), L("지문이나 폰 비밀번호를 확인해요")) { Switch(s.askCard) { on -> if (on) set { it.copy(askCard = true) } else activity.unlock(L("카드 확인")) { set { it.copy(askCard = false) } } } }
            Item(L("저장한 카드"), null, onClick = { activity.unlock(L("저장한 카드")) { ui.show2(Screen.Cards) } })
            Item(L("주소 저장하고 채우기"), L("주문서에 이름, 전화번호, 주소를 한 번에 넣어요")) { Switch(s.addresses) { on -> set { it.copy(addresses = on) } } }
            Item(L("저장한 주소"), null, onClick = { ui.show2(Screen.Places) })
        }
    }
}

/** 앱을 닫으면 지울 것 고르기. */
@Composable
fun ColumnScope.WipeCard() {
    val ui = LocalUi.current; val b = ui.browser; val local by b.local.collectAsState(); val now = local.safe.wipe
    CardTitle(L("앱을 닫으면 지우기"), L("최근 앱에서 밀어서 닫은 뒤 다시 열 때 지워져 있어요. PC와 동기화한 탭은 그대로예요"))
    Column(Modifier.padding(horizontal = 8.dp)) {
        WIPES.forEach { (k, n) -> MenuRow(n, on = k in now) { b.set { it.copy(safe = it.safe.copy(wipe = if (k in now) now - k else now + k)) } } }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.End) { Button(L("완료")) { ui.sheet = null } }
}

// ---- 사이트 하나 ----

private val POPUPS = listOf("block" to L("저절로 뜨는 팝업 막기"), "ask" to L("새 창마다 물어보기"), "allow" to L("모두 허용"))

private class Right(val name: String, val get: (SitePermissions) -> Status, val set: (SitePermissions, Status) -> SitePermissions)

private val RIGHTS = listOf(
    Right(L("위치"), { it.location }) { p, s -> p.copy(location = s) },
    Right(L("카메라"), { it.camera }) { p, s -> p.copy(camera = s) },
    Right(L("알림"), { it.notification }) { p, s -> p.copy(notification = s) },
    Right(L("마이크"), { it.microphone }) { p, s -> p.copy(microphone = s) },
    Right(L("내 네트워크의 기기"), { it.localNetworkAccess }) { p, s -> p.copy(localNetworkAccess = s, localDeviceAccess = s) },
)

private fun Status.word() = when (this) { Status.ALLOWED -> L("허용"); Status.BLOCKED -> L("차단"); else -> L("물어보기") }

private fun kind(t: Tracker) = when {
    TrackingCategory.FINGERPRINTING in t.trackingCategories -> L("지문 추적")
    TrackingCategory.CRYPTOMINING in t.trackingCategories -> L("몰래 채굴")
    TrackingCategory.MOZILLA_SOCIAL in t.trackingCategories || TrackingCategory.SOCIAL in t.trackingCategories -> L("소셜 추적")
    TrackingCategory.AD in t.trackingCategories -> L("광고 추적")
    else -> L("추적 도구")
}

@Composable
fun ColumnScope.SiteCard(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val ink = LocalInk.current; val scope = rememberCoroutineScope()
    val tab = watch(id) { it.findTab(id) } ?: return
    val url = tab.content.url; val origin = url.getOrigin() ?: url; val private = tab.content.private; val info = tab.content.securityInfo
    val block = tab.trackingProtection; val off = block.ignoredOnTrackingProtection
    var rights by remember(origin) { mutableStateOf<SitePermissions?>(null) }
    LaunchedEffect(origin) { rights = core.permissions.findSitePermissionsBy(origin, private = private) }
    fun save(change: (SitePermissions) -> SitePermissions, reload: Boolean = false) {
        val old = rights
        // 처음 적는 사이트는 엔진의 기본값이 ‘소리 없는 영상은 자동 재생’이에요. 위치만 허용해도 영상이 저절로 켜지지 않게 설정을 따라요.
        val play = if (b.local.value.mine.auto) AutoplayStatus.ALLOWED else AutoplayStatus.BLOCKED
        val new = change(old ?: SitePermissions(origin, autoplayInaudible = play)); rights = new
        scope.launch { if (old == null) core.permissions.save(new, private = private) else core.permissions.update(new, private); if (new.autoplayInaudible != (old?.autoplayInaudible ?: play)) core.boosts.autoplay(url, new.autoplayInaudible == AutoplayStatus.ALLOWED); if (reload) core.sessions.reload(id) }
    }
    val local = host(url) == "localhost" || host(url).endsWith(".localhost")
    CardTitle(host(url), when { info.isSecure -> L("연결이 안전해요") + (info.issuer.takeIf { it.isNotBlank() }?.let { L(" · {0} 인증", it) } ?: ""); local -> L("이 폰 안의 페이지예요"); else -> L("연결이 암호화되지 않았어요. 비밀번호나 카드 번호를 넣지 마세요") })
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
        val found = block.blockedTrackers.groupBy(::kind).map { (k, v) -> "$k ${v.size}" }
        val light = b.local.collectAsState().value.light
        Item(if (light) L("광고와 추적 차단") else L("추적 방지"), when { off -> L("이 사이트에서는 꺼져 있어요"); found.isEmpty() -> L("막은 것이 없어요"); light -> L("{0}개 막음", block.blockedTrackers.size); else -> found.joinToString(" · ") + L("개 막음") }, Ic.shield) {
            Switch(!off) { on -> if (on) core.guard.tracking.removeException(id) else core.guard.tracking.addException(id); core.sieve.spare { core.sessions.reload(id) } }
        }
        RIGHTS.forEach { r ->
            val now = rights?.let(r.get) ?: Status.NO_DECISION
            if (now != Status.NO_DECISION || r.name != L("내 네트워크의 기기")) Item(r.name, onClick = { save({ r.set(it, when (now) { Status.NO_DECISION -> Status.ALLOWED; Status.ALLOWED -> Status.BLOCKED; else -> Status.NO_DECISION }) }) }) {
                Label(now.word(), if (now == Status.NO_DECISION) ink.cardFaint else ink.cardText, size = 14.sp)
            }
        }
        val pop = b.local.collectAsState().value.popups[host(url)]
        if (url.startsWith("http")) Item(L("팝업"), onClick = { b.set { l -> l.copy(popups = when (pop) { null -> l.popups + (host(url) to true); true -> l.popups + (host(url) to false); else -> l.popups - host(url) }) } }) {
            Label(when (pop) { null -> L("설정대로"); true -> L("허용"); else -> L("차단") }, if (pop == null) ink.cardFaint else ink.cardText, size = 14.sp)
        }
        val play = rights?.autoplayInaudible == AutoplayStatus.ALLOWED
        Item(L("영상 자동 재생"), onClick = { val to = if (play) AutoplayStatus.BLOCKED else AutoplayStatus.ALLOWED; save({ it.copy(autoplayAudible = to, autoplayInaudible = to) }, reload = true) }) { Label(if (play) L("허용") else L("차단"), if (play) ink.cardText else ink.cardFaint, size = 14.sp) }
        if (url.startsWith("http")) {
            val stop = b.local.collectAsState().value.blocks[host(url)]
            Item(L("자바스크립트"), L("끄면 팝업과 가림막이 줄지만, 안 되는 기능이 생겨요")) { Switch(stop?.js != true) { ui.block(id, host(url)) { it.copy(js = !it.js) } } }
            Item(L("이미지")) { Switch(stop?.img != true) { ui.block(id, host(url)) { it.copy(img = !it.img) } } }
        }
        Item(L("쿠키와 사이트 데이터 지우기"), L("이 사이트에서 로그아웃돼요"), Ic.trash, onClick = {
            ui.sheet = null
            core.scope.launch { val ok = core.guard.clear(Gecko.BrowsingData.select(Gecko.BrowsingData.ALL_SITE_DATA), host(url)); core.sessions.reload(id); b.note(if (ok) L("{0}의 데이터를 지웠어요", host(url)) else L("지우지 못했어요")) }
        })
    }
}

// ---- 사이트별 설정 목록 ----

@Composable
fun SitesScreen() {
    val ui = LocalUi.current; val core = ui.core; val ink = LocalInk.current; val scope = rememberCoroutineScope()
    var rights by remember { mutableStateOf<List<SitePermissions>?>(null) }; var free by remember { mutableStateOf<List<TrackingProtectionException>>(emptyList()) }; var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) { core.guard.tracking.fetchExceptions { free = it }; rights = core.permissions.all().filter { p -> words(p).isNotEmpty() } }
    Frame(L("사이트별 설정")) {
        val all = rights ?: return@Frame
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (all.isEmpty() && free.isEmpty()) item { Empty(L("따로 정한 사이트가 없어요.\n주소창 옆 메뉴의 ‘사이트 정보’에서 정할 수 있어요.")) }
            if (free.isNotEmpty()) item { Head(L("추적 방지를 끈 사이트")) }
            items(free, key = { "t" + it.url }) { e -> Item(host(e.url).ifEmpty { e.url }) { IconButton(Ic.close, L("다시 켜기"), ink.cardFaint, size = 18.dp) { core.guard.tracking.removeException(e); round++ } } }
            if (all.isNotEmpty()) item { Head(L("권한")) }
            items(all, key = { it.origin }) { p -> Item(host(p.origin).ifEmpty { p.origin }, words(p).joinToString(" · ")) { IconButton(Ic.close, L("권한 지우기"), ink.cardFaint, size = 18.dp) { scope.launch { core.permissions.remove(p, private = false); round++ } } } }
        }
    }
}

private fun words(p: SitePermissions) = RIGHTS.mapNotNull { r -> r.get(p).takeIf { it != Status.NO_DECISION }?.let { "${r.name} ${it.word()}" } } + if (p.autoplayAudible == AutoplayStatus.ALLOWED) listOf(L("영상 자동 재생 허용")) else emptyList()

// ---- 저장한 비밀번호 ----

@Composable
fun PasswordsScreen() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val ink = LocalInk.current; val context = LocalContext.current; val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<Login>?>(null) }; var shown by remember { mutableStateOf<String?>(null) }; var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) { all = runCatching { core.logins.value.list() }.getOrDefault(emptyList()).sortedBy { host(it.origin) } }
    fun copy(text: String, hide: Boolean) {
        val clip = ClipData.newPlainText(L("엔소"), text)
        if (hide) clip.description.extras = PersistableBundle().apply { putBoolean(if (android.os.Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip); b.note(L("복사했어요"))
    }
    Frame(L("저장한 비밀번호")) {
        val list = all ?: return@Frame
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (list.isEmpty()) item { Empty(L("아직 저장한 비밀번호가 없어요.\n로그인할 때 저장하면 여기에 모여요.")) }
            items(list, key = { it.guid }) { l ->
                Item(host(l.origin).ifEmpty { l.origin }, l.username.ifBlank { L("사용자 이름 없음") } + if (shown == l.guid) "\n${l.password}" else "", lead = { Favicon(l.origin, null, null, 22.dp) }, onClick = {
                    ui.sheet = Sheet.Pick(host(l.origin), listOf(
                        Choice(if (shown == l.guid) L("비밀번호 숨기기") else L("비밀번호 보기"), Ic.eye) { shown = if (shown == l.guid) null else l.guid },
                        Choice(L("비밀번호 복사"), Ic.copy) { copy(l.password, true) }, Choice(L("사용자 이름 복사"), Ic.copy) { copy(l.username, false) },
                        Choice(L("삭제"), Ic.trash) { ui.sheet = Sheet.Confirm(L("이 비밀번호를 지울까요?"), L("PC와 동기화하고 있으면 PC에서도 지워져요"), L("삭제")) { scope.launch { core.logins.value.delete(l.guid); round++ } } }))
                })
            }
        }
    }
}

// ---- 비트워든 ----

/** 엔소에 비밀번호를 저장하지 않기로 하면, 대신 맡길 비트워든을 떠 있는 알림으로 권해요. */
private fun advise(ui: Ui) {
    val fills = ui.core.fills
    ui.browser.notes.tryEmit(
        if (fills.helper.value?.id == Fills.BEST) Note(L("비밀번호는 비트워든이 맡아요"))
        else Note(L("비밀번호는 비트워든에 맡기는 걸 권장해요"), { ui.sheet = Sheet.Vault }, if (fills.has(Fills.BEST)) L("켜기") else L("설치"), ms = 9_000))
}

/** 비트워든을 설치하고 켜는 순서. 끝난 것에는 표시가 붙어요. */
@Composable
fun ColumnScope.VaultCard() {
    val ui = LocalUi.current; val fills = ui.core.fills; val activity = LocalActivity.current; val helper by fills.helper.collectAsState(); val ink = LocalInk.current
    // 설치하고 돌아오면 다시 확인해요.
    var here by remember { mutableStateOf(fills.has(Fills.BEST)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { here = fills.has(Fills.BEST); fills.look(); onPauseOrDispose { } }
    val id = android.net.Uri.parse("package:" + Fills.BEST)
    fun go(vararg all: android.content.Intent): Boolean = all.any { i -> try { activity.startActivity(i); true } catch (e: android.content.ActivityNotFoundException) { false } catch (e: SecurityException) { false } }
    fun open(action: String) { if (!go(android.content.Intent(action, id), android.content.Intent(action), android.content.Intent(android.provider.Settings.ACTION_SETTINGS))) ui.browser.note(L("폰 설정을 열지 못했어요")) }
    CardTitle(L("비트워든"), L("로그인 정보와 패스키를 안전하게 맡아 주는 앱이에요"))
    MenuRow(L("비트워든 설치"), Ic.download, on = here) {
        val store = "details?id=" + Fills.BEST
        val i = activity.packageManager.getLaunchIntentForPackage(Fills.BEST).takeIf { here } ?: android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://$store"))
        if (!go(i)) { ui.sheet = null; ui.screens.clear(); ui.browser.open("https://play.google.com/store/apps/$store") }
    }
    MenuRow(L("로그인 칸 채우기 켜기"), Ic.text, on = helper?.id == Fills.BEST) { if (here) open(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE) else ui.browser.note(L("비트워든을 먼저 설치해 주세요")) }
    if (android.os.Build.VERSION.SDK_INT >= 34) MenuRow(L("패스키 켜기"), Ic.keys) { if (here) open(android.provider.Settings.ACTION_CREDENTIAL_PROVIDER) else ui.browser.note(L("비트워든을 먼저 설치해 주세요")) }
    Label(L("패스키를 처음 쓸 때 비트워든이 엔소를 믿을지 물어보면 ‘신뢰’를 눌러 주세요"), ink.cardFaint, Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp), size = 13.sp, lines = 3)
}
