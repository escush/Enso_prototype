package com.timmnery.enso.ui

import com.timmnery.enso.L
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Mine
import com.timmnery.enso.host
import kotlinx.coroutines.launch
import mozilla.components.concept.engine.permission.SitePermissions
import mozilla.components.concept.engine.permission.SitePermissions.Status

/** 접근성: 보고 듣기 편하게 바꾸는 것들. 영상 자동 재생은 여기서 켜기 전까지 꺼져 있어요. */
@Composable
fun EaseScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val m = local.mine
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    /** 이미 열린 페이지에도 바로 적용해요. */
    fun again() { b.current?.id?.let { id -> ui.core.scope.launch { kotlinx.coroutines.delay(250); ui.core.sessions.reload(id) } } }
    Frame(L("접근성")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Head(L("영상"))
            Item(L("영상 자동 재생"), if (m.auto) L("페이지를 열면 영상이 저절로 재생돼요") else L("직접 누르기 전에는 영상이 재생되지 않아요"), Ic.play) { Switch(m.auto) { on -> set { it.copy(auto = on, loud = on && it.loud) }; again() } }
            if (m.auto) Item(L("소리 나는 영상도"), L("꺼 두면 소리 없는 영상만 저절로 재생돼요"), Ic.sound) { Switch(m.loud) { on -> set { it.copy(loud = on) }; again() } }
            Head(L("보기"))
            Item(L("글자 크기"), null, Ic.size, onClick = { ui.sheet = Sheet.Size }) { Label(if (m.text == 0) L("폰 설정") else "${m.text}%", ink.cardFaint, size = 14.sp) }
            Item(L("움직임 줄이기"), L("페이지의 움직이는 효과를 줄여 달라고 사이트에 알려요"), Ic.still) { Switch(m.calm) { on -> set { it.copy(calm = on) }; again() } }
            Item(L("화면 필터"), if (m.filter > 0 || m.warm) L("켜짐") else L("화면을 더 어둡게 하거나 따뜻한 색으로 바꿔요"), Ic.drop, onClick = { ui.sheet = Sheet.Filter })
        }
    }
}

/** 웹사이트 알림. */
@Composable
fun NoticesScreen() {
    val ui = LocalUi.current; val b = ui.browser; val core = ui.core; val ink = LocalInk.current; val local by b.local.collectAsState(); val activity = LocalActivity.current; val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<SitePermissions>>(emptyList()) }; var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) { all = core.permissions.all().filter { it.notification != Status.NO_DECISION }.sortedBy { host(it.origin) } }
    val free = remember { activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName) }
    fun set(p: SitePermissions, s: Status) { scope.launch { core.permissions.update(p.copy(notification = s), false); round++ }; if (s != Status.ALLOWED) core.push.drop { host(it.scope) == host(p.origin) } }
    Frame(L("웹사이트 알림")) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Item(L("알림 받기"), if (local.safe.notices) L("사이트가 알림을 보내고 싶어 하면 먼저 물어봐요") else L("묻지 않고 모두 막아요"), Ic.bell) { Switch(local.safe.notices) { on -> b.set { it.copy(safe = it.safe.copy(notices = on)) }; if (on) activity.notices() } } }
            if (local.safe.notices) item { Item(L("앱을 닫아도 바로 받기"), if (local.mine.live) L("연결을 계속 붙잡아 둬서 배터리를 조금 더 써요") else L("지금은 앱을 닫은 동안 15분쯤마다 모아서 와요")) { Switch(local.mine.live) { on -> b.set { it.copy(mine = it.mine.copy(live = on)) } } } }
            if (local.safe.notices && !free) item { Item(L("배터리 제한 풀기"), L("폰이 앱을 재우면 알림이 늦게 와요. 배터리를 ‘제한 없음’으로 바꿔 주세요"), onClick = {
                runCatching { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))) }
            }) }
            item { Head(L("사이트")) }
            if (all.isEmpty()) item { Empty(L("아직 알림을 정한 사이트가 없어요")) }
            items(all, key = { it.origin }) { p ->
                Item(host(p.origin).ifEmpty { p.origin }, if (p.notification == Status.ALLOWED) L("알림을 보내요") else L("막아 뒀어요"), lead = { Favicon(p.origin, null, null, 20.dp) }) { Switch(p.notification == Status.ALLOWED) { on -> set(p, if (on) Status.ALLOWED else Status.BLOCKED) } }
            }
        }
    }
}
