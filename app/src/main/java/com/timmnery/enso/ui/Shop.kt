package com.timmnery.enso.ui

import com.timmnery.enso.L
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.RACKS
import com.timmnery.enso.SWAPS
import com.timmnery.enso.Ware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.concept.engine.webextension.WebExtension

internal val art = android.util.LruCache<String, ImageBitmap>(80)

@Composable
private fun WareIcon(url: String?) {
    val core = LocalUi.current.core
    val i by produceState(url?.let(art::get), url) { if (value == null && url != null) value = withContext(Dispatchers.IO) { runCatching { val b = core.shelf.bytes(url, null, false).first; BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull() }?.also { art.put(url, it) } }
    val now = i; if (now != null) Image(now, null, Modifier.size(30.dp).clip(RoundedCornerShape(7.dp))) else Icon(Ic.puzzle, LocalInk.current.cardFaint, 28.dp)
}

@Composable
private fun OwnIcon(e: WebExtension) {
    val i by produceState<ImageBitmap?>(null, e.id) { value = runCatching { e.loadIcon(96)?.asImageBitmap() }.getOrNull() }
    val now = i; if (now != null) Image(now, null, Modifier.size(30.dp)) else Icon(Ic.puzzle, LocalInk.current.cardFaint, 28.dp)
}

/** 확장 프로그램: 폰에서 잘 되는 것을 골라 두었고, PC 젠에서 쓰던 것도 가져올 수 있어요. */
@Composable
fun AddonsScreen() {
    val ui = LocalUi.current; val shop = ui.core.shop; val ink = LocalInk.current; val b = ui.browser; val scope = rememberCoroutineScope(); val account by ui.core.account.view.collectAsState()
    var mine by remember { mutableStateOf<List<WebExtension>?>(null) }; var round by remember { mutableIntStateOf(0) }
    /** 골라 둔 확장과 설치한 확장을 상점에서 찾은 것. */
    var racks by remember { mutableStateOf<Map<String, Ware>?>(null) }; var own by remember { mutableStateOf<Map<String, Ware>>(emptyMap()) }
    /** PC에 있는 확장. null은 아직 모름, 빈 목록은 없음. */
    var pc by remember { mutableStateOf<List<Ware>?>(null) }; var off by remember { mutableStateOf(false) }; var lost by remember { mutableIntStateOf(0) }
    var picks by remember { mutableStateOf<List<Ware>?>(null) }; var more by remember { mutableStateOf(false) }; var fail by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf(TextFieldValue()) }; var wide by remember { mutableStateOf(false) }; var found by remember { mutableStateOf<List<Ware>?>(null) }; var again by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(setOf<String>()) }
    val installed = watch { s -> s.extensions.filterValues { !it.isBuiltIn }.mapValues { it.value.enabled } }
    LaunchedEffect(round, installed) { mine = shop.mine() }
    LaunchedEffect(again) { runCatching { shop.racks() }.onSuccess { l -> racks = l.associateBy { it.id }; fail = false }.onFailure { fail = true } }
    LaunchedEffect(installed.keys, again) { if (installed.isNotEmpty()) runCatching { shop.find(installed.keys.toList()) }.onSuccess { l -> own = l.associateBy { it.id } } }
    LaunchedEffect(more, again) { if (more && picks == null) runCatching { shop.picks() }.onSuccess { picks = it }.onFailure { fail = true } }
    LaunchedEffect(account.signedIn, again) {
        if (!account.signedIn) return@LaunchedEffect
        val ids = ui.core.account.addons()?.filter { it.on }?.map { it.id }; if (ids == null) { off = true; return@LaunchedEffect }
        off = false; runCatching { shop.find(ids) }.onSuccess { pc = it; lost = ids.size - it.size }.onFailure { fail = true }
    }
    LaunchedEffect(q.text, wide) { val t = q.text.trim(); if (t.isEmpty()) { found = null; wide = false; return@LaunchedEffect }; delay(350); found = runCatching { shop.search(t, wide) }.onSuccess { fail = false }.onFailure { fail = true }.getOrDefault(emptyList()) }

    suspend fun put(w: Ware) { busy = busy + w.id; val wrong = shop.install(w.file); busy = busy - w.id; round++; if (wrong != null && w.id !in shop.trusted && wrong !is java.util.concurrent.CancellationException && "canceled" !in wrong.toString().lowercase()) b.note(L("‘{0}’을 설치하지 못했어요", w.name)) }
    fun every(all: List<Ware>) = ui.core.scope.launch {
        shop.trusted = all.map { it.id }.toSet(); all.forEach { put(it) }
        val now = shop.mine().map { it.id }.toSet(); shop.trusted = emptySet(); val bad = all.filter { it.id !in now }
        b.note(if (bad.isEmpty()) L("확장 {0}개를 설치했어요", all.size) else L("{0}은 폰에 설치되지 않아요", bad.joinToString(", ") { it.name }))
    }
    /** PC용 확장 대신 쓸 것을 알려 주는 말. */
    fun instead(id: String): String { val s = SWAPS[id] ?: return L("PC용이라 폰에서는 일부만 되거나 안 될 수 있어요"); return s.id?.let { racks?.get(it) }?.let { L("PC용이에요. 폰에서는 ‘{0}’을 추천해요", it.short) } ?: s.say.ifEmpty { L("PC용이라 폰에서는 일부만 되거나 안 될 수 있어요") } }
    fun swap(id: String) = SWAPS[id]?.id?.let { racks?.get(it) }?.takeIf { it.id !in installed }

    @Composable fun WareRow(w: Ware, about: String? = null) {
        val have = w.id in installed
        /** PC용이면 대신 쓸 것부터 권해요. */
        fun add() { val other = if (w.phone) null else swap(w.id); if (w.phone) scope.launch { put(w) } else ui.sheet = Sheet.Pick(w.name, listOfNotNull(other?.let { o -> Choice(L("대신 ‘{0}’ 설치", o.short), Ic.phone) { ui.core.scope.launch { put(o) } } }, Choice(L("그래도 이걸 설치"), Ic.puzzle) { ui.core.scope.launch { put(w) } })) }
        Item(if (about != null) w.short else w.name, if (w.phone) about ?: w.about.ifBlank { null } else instead(w.id), lead = { WareIcon(w.icon) }) {
            if (w.id in busy) Label(L("설치 중"), ink.cardFaint, Modifier.padding(vertical = 13.dp), size = 13.sp) else if (have) Icon(Ic.check, ink.accentOnCard, 20.dp) else IconButton(Ic.plus, L("설치"), ink.cardText) { add() }
        }
    }

    Frame(L("확장 프로그램")) {
        Field(q, { q = it }, L("폰에서 되는 확장 찾기"), Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        val list = rememberLazyListState(); val count = mine?.size ?: 0; val had = remember { intArrayOf(-1) }
        // 새로 설치한 것은 맨 위에 생기니까, 보이게 올려요.
        LaunchedEffect(count) { if (mine != null) { if (had[0] in 0..<count && found == null) list.animateScrollToItem(0); had[0] = count } }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) {
            found?.let { hits ->
                if (hits.isEmpty()) item { Empty(if (fail) L("상점에 연결하지 못했어요.\n인터넷 연결을 확인해 주세요.") else L("찾는 확장이 없어요")) }
                items(hits, key = { it.id }) { WareRow(it) }
                if (!wide && !fail) item { Item(L("PC용 확장도 함께 찾기"), L("폰에서는 일부만 되거나 안 될 수 있어요"), Ic.desktop, onClick = { wide = true }) }
                return@LazyColumn
            }
            val have = mine.orEmpty()
            if (have.isNotEmpty()) item("h1") { Head(L("설치함")) }
            items(have, key = { "m" + it.id }) { e ->
                val m = e.getMetadata(); val name = m?.name ?: e.id; val on = installed[e.id] ?: e.isEnabled(); val page = m?.optionsPageUrl; val old = own[e.id]?.phone == false; val other = if (old) swap(e.id) else null
                Item(name, if (old) instead(e.id) else m?.version?.let { L("버전 {0}", it) }, lead = { OwnIcon(e) }, onClick = {
                    ui.sheet = Sheet.Pick(name, listOfNotNull(
                        other?.let { o -> Choice(L("대신 ‘{0}’ 설치", o.short), Ic.phone) { ui.core.scope.launch { put(o) } } },
                        if (page != null && on) Choice(L("확장 설정"), Ic.gear) { ui.screens.clear(); b.glance(page, null) } else null,
                        Choice(if (e.isAllowedInPrivateBrowsing()) L("비밀 탭에서 끄기") else L("비밀 탭에서도 쓰기"), Ic.mask) { ui.core.engine.setAllowedInPrivateBrowsing(e, !e.isAllowedInPrivateBrowsing(), onSuccess = { round++ }) },
                        Choice(L("삭제"), Ic.trash) { ui.core.scope.launch { if (shop.remove(e)) { if (e.id == com.timmnery.enso.Blocker.ID) ui.core.blocker.gone(); b.note(L("‘{0}’을 지웠어요", name)) } else b.note(L("지우지 못했어요")); round++ } }))
                }) { Switch(on) { v -> scope.launch { if (!shop.turn(e, v)) b.note(L("바꾸지 못했어요")) else if (e.id == com.timmnery.enso.Blocker.ID) ui.core.blocker.turned(v); round++ } } }
            }
            // 폰에서 되는 확장만 쓰임새별로 보여줘요.
            for (r in RACKS) {
                val all = r.all.mapNotNull { (id, about) -> racks?.get(id)?.takeIf { it.phone && id !in installed }?.let { it to about } }
                if (all.isNotEmpty()) item("r" + r.name) { Head(r.name) }
                items(all, key = { "r" + it.first.id }) { (w, about) -> WareRow(w, about) }
            }
            if (racks == null) item { if (fail) { Empty(L("확장 상점에 연결하지 못했어요.\n인터넷 연결을 확인해 주세요.")); Row(Modifier.fillMaxWidth(), Arrangement.Center) { Button(L("다시 시도"), strong = false) { fail = false; again++ } } } else Empty(L("확장을 불러오고 있어요")) }
            val known = RACKS.flatMap { r -> r.all.map { it.first } }.toSet(); val rest = picks.orEmpty().filter { it.id !in installed && it.id !in known }
            if (racks != null && picks == null) item("more") { Item(L("폰에서 되는 확장 더 보기"), L("모질라가 직접 살펴보고 추천하는 확장이에요"), Ic.puzzle, onClick = { more = true }) }
            if (rest.isNotEmpty()) item("h2") { Head(L("모질라 추천")) }
            items(rest, key = { "k" + it.id }) { WareRow(it) }
            // PC에서 쓰던 확장. 폰에서도 되는 것만 한 번에 설치하고, PC용은 대신 쓸 것을 알려 줘요.
            val gone = pc.orEmpty().filter { it.id !in installed }; val ready = gone.filter { it.phone }
            item("pc") {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp).fillMaxWidth().background(ink.cardSoft, RoundedCornerShape(20.dp)).padding(18.dp)) {
                    Label(L("PC 젠의 확장"), ink.cardText, size = 16.sp, weight = FontWeight.SemiBold)
                    Label(when {
                        !account.signedIn -> L("PC 젠과 연결하면 PC에서 쓰던 확장 가운데 폰에서도 되는 것을 한 번에 설치할 수 있어요")
                        off -> L("PC 젠의 설정 → 동기화에서 ‘부가 기능’을 켜면 여기에 나와요")
                        pc == null -> if (fail) L("확장 상점에 연결하지 못했어요. 인터넷 연결을 확인해 주세요") else L("PC의 확장 목록을 불러오고 있어요")
                        pc!!.isEmpty() -> L("PC 젠에 설치한 확장이 없어요")
                        gone.isEmpty() -> L("PC에서 쓰는 확장 {0}개를 모두 갖췄어요", pc!!.size)
                        ready.isEmpty() -> L("폰에서도 되는 확장은 모두 갖췄어요. 아래는 PC용이에요")
                        else -> L("폰에서도 되는 확장이 {0}개 있어요", ready.size)
                    } + if (lost > 0 && pc != null) L(". {0}개는 상점에 없어서 가져올 수 없어요", lost) else "", ink.cardFaint, Modifier.padding(top = 3.dp), size = 13.5.sp, lines = 3)
                    if (!account.signedIn) Button(L("PC 젠과 연결하기"), Modifier.padding(top = 14.dp).fillMaxWidth(), strong = false) { ui.show2(Screen.Connect) }
                    else if (fail && pc == null) Button(L("다시 시도"), Modifier.padding(top = 14.dp).fillMaxWidth(), strong = false) { fail = false; again++ }
                    else if (ready.isNotEmpty()) Button(if (busy.isNotEmpty()) L("설치하는 중") else L("모두 설치"), Modifier.padding(top = 14.dp).fillMaxWidth(), strong = false, enabled = busy.isEmpty()) {
                        ui.sheet = Sheet.Confirm(L("확장 {0}개를 설치할까요?", ready.size), ready.joinToString("\n") { "· ${it.name}" } + L("\n\nPC에서와 같은 권한을 받아요. 그중에는 방문하는 페이지를 읽거나 바꾸는 것도 있을 수 있어요."), L("설치")) { every(ready) }
                    }
                }
            }
            items(gone.sortedBy { !it.phone }, key = { "p" + it.id }) { WareRow(it) }
        }
    }
}
