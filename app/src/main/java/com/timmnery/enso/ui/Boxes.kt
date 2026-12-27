package com.timmnery.enso.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.timmnery.enso.Browser
import com.timmnery.enso.L
import com.timmnery.enso.core.Library
import com.timmnery.enso.core.Rec
import com.timmnery.enso.core.json

/** 컨테이너의 색. 이름과 색은 파이어폭스와 같아야 PC 젠에서도 똑같이 보여요. */
private val COLORS = listOf(
    "blue" to Color(0xFF37ADFF), "turquoise" to Color(0xFF00C79A), "green" to Color(0xFF51CD00), "yellow" to Color(0xFFFFCB00),
    "orange" to Color(0xFFFF9F00), "red" to Color(0xFFFF613D), "pink" to Color(0xFFFF4BDA), "purple" to Color(0xFFAF51F5), "toolbar" to Color(0xFF7C7C7D),
)

/** 컨테이너의 아이콘. 이름은 파이어폭스와 같고 그림은 엔소의 선으로 그렸어요. */
private val ICONS = listOf(
    "fingerprint" to Glyph("M7 18c1-2 1.500-4 1.500-6a3.500 3.500 0 0 1 7 0c0 1.500-.1 3-.4 4.500M12 12c0 3-.7 5.500-2 8M5 14.500c.3-.8.5-1.700.5-2.500a6.500 6.500 0 0 1 13 0c0 2-.2 4-.7 5.500M8 4.700a8.500 8.500 0 0 1 8 0"),
    "briefcase" to Glyph("M4 8.500h16v10H4zM9 8.500V6h6v2.500M4 13h16"),
    "dollar" to Glyph("M12 4v16M16 8c-.5-1.500-2-2-4-2s-3.800 1-3.800 2.900c0 4 8 2 8 6.200 0 2-2 2.900-4.200 2.900s-3.800-.8-4.300-2.500"),
    "cart" to Glyph("M3.500 5h2.300l2.200 10h9.500L19.500 8H6.500M9 18.300a1 1 0 1 0 0 2 1 1 0 1 0 0-2zM16.500 18.300a1 1 0 1 0 0 2 1 1 0 1 0 0-2z"),
    "vacation" to Glyph("M12 3.500c1 0 1.500 1.200 1.500 2.500v3.500l7 4v2l-7-2v4l2 1.500v1.500L12 19.500 8.500 20.500V19l2-1.500v-4l-7 2v-2l7-4V6c0-1.300.5-2.500 1.500-2.500z"),
    "gift" to Glyph("M4.500 9h15v3h-15zM6 12v8h12v-8M12 9v11M12 9C10 9 7.500 8.300 7.500 6.300S11 4 12 9c1-5 4.500-4.700 4.500-2.700S14 9 12 9z"),
    "food" to Glyph("M7 4v6a2 2 0 0 0 4 0V4M9 4v16M16.500 4c-2 1-2.500 4-2.500 8h2.500zM16.500 4v16"),
    "fruit" to Glyph("M8 13.500a3 3 0 1 0 0 6 3 3 0 1 0 0-6zM16 14.500a2.800 2.800 0 1 0 0 5.600 2.800 2.800 0 1 0 0-5.600zM8 13.500C8.500 9.500 11 6 15 4.500M16 14.500c0-4-.5-7-1-10"),
    "pet" to Glyph("M12 12c-2.500 0-4.500 2.500-4.500 4.500 0 1.500 1 2.300 2.200 2.300 1 0 1.500-.5 2.300-.5s1.300.5 2.300.5c1.200 0 2.200-.8 2.200-2.300 0-2-2-4.500-4.500-4.500zM5.500 9a1.300 1.700 0 1 0 0 3.400 1.300 1.700 0 1 0 0-3.400zM9.500 5a1.300 1.700 0 1 0 0 3.400 1.300 1.700 0 1 0 0-3.400zM14.500 5a1.300 1.700 0 1 0 0 3.400 1.300 1.700 0 1 0 0-3.400zM18.500 9a1.300 1.700 0 1 0 0 3.400 1.300 1.700 0 1 0 0-3.400z"),
    "tree" to Glyph("M12 20v-5M12 3.500l5 6h-2.500l3.500 5.500H6l3.500-5.500H7z"),
    "chill" to Glyph("M3.500 9.500h17M4.500 9.500c0 3.500 1 5.500 3.500 5.500s3.500-2 3.500-5.500M12.500 9.500c0 3.500 1 5.500 3.500 5.500s3.500-2 3.500-5.500"),
    "circle" to Glyph("M12 5a7 7 0 1 0 0 14 7 7 0 1 0 0-14z"),
    "fence" to Glyph("M6 8l1.500-2.500L9 8v11H6zM15 8l1.500-2.500L18 8v11h-3zM3.500 11H6M9 11h6M18 11h2.500M3.500 15.500H6M9 15.500h6M18 15.500h2.500"),
)
private val BY = ICONS.toMap()


fun tint(rec: Rec): Color = COLORS.firstOrNull { it.first == rec.str("color") }?.second ?: COLORS.last().second
fun boxName(rec: Rec): String = rec.str("name")?.ifBlank { null } ?: named(rec.str("l10nId"))
private fun named(id: String?) = when { id == null -> L("컨테이너"); "personal" in id.lowercase() -> L("개인"); "work" in id.lowercase() -> L("업무"); "bank" in id.lowercase() -> L("은행"); "shopping" in id.lowercase() -> L("쇼핑"); else -> L("컨테이너") }

/** 컨테이너를 폰에서 정해 둔 차례대로. */
fun Browser.containers(): List<Rec> { val order = local.value.boxes; return lib.containers.sortedBy { c -> order.indexOf(c.id).let { if (it < 0) Int.MAX_VALUE else it } } }

@Composable
fun BoxIcon(rec: Rec, size: Dp) = Icon(BY[rec.str("icon")] ?: BY.getValue("circle"), tint(rec), size)

/** 어느 컨테이너에서 열지 고르기. 지금 쓰는 [except]는 빼요. */
fun boxes(ui: Ui, except: String?, pick: (String) -> Unit) = Sheet.Pick(L("어느 컨테이너에서 열까요?"),
    (if (except == null) emptyList() else listOf(Choice(L("컨테이너 없이"), Ic.globe) { pick("") })) + ui.browser.containers().filter { it.id != except }.map { c -> Choice(boxName(c), rec = c) { pick(c.id) } })

/** 컨테이너: 쿠키와 로그인을 따로 두는 칸. PC 젠과 함께 맞춰져요. */
@Composable
fun BoxesScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; library(); val local by b.local.collectAsState(); val haptic = LocalHapticFeedback.current
    val all = remember(b.lib, local.boxes) { b.containers() }
    var held by remember { mutableStateOf<String?>(null) }; var away by remember { mutableFloatStateOf(0f) }; var tall by remember { mutableIntStateOf(1) }
    Frame(L("컨테이너"), trailing = { IconButton(Ic.plus, L("컨테이너 추가"), ink.cardText) { ui.sheet = Sheet.Box(null) } }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Label(L("컨테이너마다 쿠키와 로그인이 따로예요. 길게 눌러서 끌면 순서가 바뀌어요."), ink.cardFaint, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), size = ONE, lines = 3)
            if (all.isEmpty()) Empty(L("아직 컨테이너가 없어요.\n오른쪽 위 +를 눌러 만들 수 있어요."))
            all.forEach { c -> key(c.id) {
                val mine by rememberUpdatedState(all.map { it.id })
                Box(Modifier.zIndex(if (held == c.id) 1f else 0f).graphicsLayer { translationY = if (held == c.id) away else 0f }.pointerInput(c.id) {
                    detectDragGesturesAfterLongPress(onDragStart = { held = c.id; away = 0f; tall = size.height; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, onDragEnd = { held = null; away = 0f }, onDragCancel = { held = null; away = 0f }) { change, by ->
                        change.consume(); away += by.y
                        val at = mine.indexOf(c.id); val step = if (away > tall * .6f) 1 else if (away < -tall * .6f) -1 else 0
                        if (step != 0 && at + step in mine.indices) { away -= step * tall; b.set { it.copy(boxes = mine.toMutableList().apply { add(at + step, removeAt(at)) }) }; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    }
                }.then(if (held == c.id) Modifier.background(ink.card) else Modifier)) {
                    Item(boxName(c), lead = { BoxIcon(c, 21.dp) }, onClick = { ui.sheet = Sheet.Box(c.id) }) { IconButton(Ic.trash, L("컨테이너 지우기"), ink.cardFaint, size = 19.dp) { ui.unbox(c) } }
                }
            } }
        }
    }
}

private val ONE = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp)

private fun Ui.unbox(c: Rec) {
    val b = browser; val tabs = b.lib.inContainer(c.id)
    sheet = Sheet.Confirm(L("‘{0}’ 컨테이너를 지울까요?", boxName(c)), if (tabs.isEmpty()) L("이 컨테이너의 쿠키와 로그인이 지워져요") else L("이 컨테이너의 탭 {0}개가 닫히고, 쿠키와 로그인이 지워져요", tabs.size), L("지우기")) {
        core.tabs.removeTabs(tabs.map { it.id }.filter { b.live(it) != null }); b.edit { it.removeContainer(c.id) }; b.set { it.copy(boxes = it.boxes - c.id) }; core.forget(c.id)
    }
}

/** 컨테이너를 만들거나 이름, 색, 아이콘을 바꿔요. */
@Composable
fun ColumnScope.BoxCard(id: String?) {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val rec = remember(id) { id?.let(b.lib::get) }; val focus = remember { FocusRequester() }
    var name by remember { val n = rec?.let(::boxName).orEmpty(); mutableStateOf(TextFieldValue(n, TextRange(n.length))) }
    var color by remember { mutableStateOf(rec?.str("color") ?: "blue") }; var icon by remember { mutableStateOf(rec?.str("icon") ?: "fingerprint") }
    val now = COLORS.firstOrNull { it.first == color }?.second ?: COLORS.last().second
    LaunchedEffect(Unit) { if (id == null) focus.requestFocus() }
    CardTitle(if (id == null) L("컨테이너 추가") else L("컨테이너 편집"), lead = { Icon(BY[icon] ?: BY.getValue("circle"), now, 24.dp) })
    Field(name, { name = it }, L("컨테이너 이름"), Modifier.padding(horizontal = 18.dp), focus)
    @OptIn(ExperimentalLayoutApi::class)
    @Composable fun Grid(content: @Composable FlowRowScope.() -> Unit) = FlowRow(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), content = content)
    Spacer(Modifier.height(8.dp))
    Grid { COLORS.forEach { (k, c) -> Box(Modifier.size(40.dp).tap(ink.cardText, CircleShape) { color = k }.then(if (k == color) Modifier.border(2.dp, ink.cardText.copy(alpha = .7f), CircleShape) else Modifier), Alignment.Center) { Box(Modifier.size(27.dp).background(c, CircleShape)) } } }
    Grid { ICONS.forEach { (k, g) -> Box(Modifier.size(44.dp).background(if (k == icon) ink.cardSoft else Color.Transparent, CircleShape).tap(ink.cardText, CircleShape) { icon = k }, Alignment.Center) { Icon(g, if (k == icon) now else ink.cardText.copy(alpha = .75f), 22.dp) } } }
    Buttons(L("취소"), if (id == null) L("만들기") else L("저장"), enabled = name.text.isNotBlank(), no = { ui.sheet = null }) {
        ui.sheet = null; val n = name.text.trim()
        b.edit { if (id == null) it.addContainer(n, icon, color) else it.edit(id, "name" to n.json(), "icon" to icon.json(), "color" to color.json()) }
    }
}
