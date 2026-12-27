package com.timmnery.enso.ui

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.core.Rec
import com.timmnery.enso.host
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.icons.IconRequest

@Composable
fun Label(text: String, color: Color, modifier: Modifier = Modifier, size: TextUnit = 15.sp, weight: FontWeight = FontWeight.Normal, lines: Int = 1, align: TextAlign = TextAlign.Start) =
    BasicText(text, modifier, TextStyle(color = color, fontSize = size, fontWeight = weight, textAlign = align, lineHeight = size * 1.42f), overflow = TextOverflow.Ellipsis, maxLines = lines)

@Composable
fun Modifier.tap(color: Color, shape: Shape = RoundedCornerShape(10.dp), enabled: Boolean = true, label: String? = null, onClick: () -> Unit): Modifier =
    clip(shape).clickable(remember { MutableInteractionSource() }, ripple(color = color), enabled, label, Role.Button, onClick)

@Composable
fun IconButton(glyph: Glyph, label: String, tint: Color, modifier: Modifier = Modifier, box: Dp = 44.dp, size: Dp = 22.dp, enabled: Boolean = true, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val press = if (onLong == null) Modifier.tap(tint, CircleShape, enabled, label, onClick) else Modifier.clip(CircleShape).combinedClickable(remember { MutableInteractionSource() }, ripple(color = tint), enabled, label, onLongClick = onLong, onClick = onClick)
    Box(modifier.size(box).then(press), Alignment.Center) { Icon(glyph, if (enabled) tint else tint.copy(alpha = tint.alpha * .3f), size, label) }
}

// ---- 사이트 아이콘 ----

private val icons = LruCache<String, ImageBitmap>(300)

private fun dataIcon(uri: String): ImageBitmap? = runCatching {
    val bytes = Base64.decode(uri.substringAfter(','), Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()

@Composable
fun Favicon(url: String, icon: String?, live: android.graphics.Bitmap?, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    val core = LocalUi.current.core
    val key = host(url).ifEmpty { url }
    val image by produceState(live?.asImageBitmap() ?: icons.get(key), key, icon, live) {
        live?.let { value = it.asImageBitmap(); icons.put(key, value!!); return@produceState }
        if (value != null) return@produceState
        val found = withContext(Dispatchers.IO) {
            icon?.takeIf { it.startsWith("data:image") && "svg" !in it.take(20) }?.let(::dataIcon)
                ?: if (!url.startsWith("http")) null else withTimeoutOrNull(8_000) {
                    val more = listOfNotNull(icon?.takeIf { it.startsWith("http") }, "https://${host(url)}/favicon.ico").map { IconRequest.Resource(it, IconRequest.Resource.Type.FAVICON) }
                    runCatching { core.icons.loadIcon(IconRequest(url, resources = more)).await().takeIf { it.source != mozilla.components.browser.icons.Icon.Source.GENERATOR }?.bitmap?.asImageBitmap() }.getOrNull()
                }
        }
        if (found != null) { icons.put(key, found); value = found }
    }
    val now = image
    if (now != null) Image(now, null, modifier.size(size).clip(RoundedCornerShape(size * .22f)), filterQuality = FilterQuality.High)
    else {
        // 아이콘이 없는 사이트는 첫 글자로 보여줘요.
        val ink = LocalInk.current; val letter = host(url).removePrefix("www.").removePrefix("m.").firstOrNull { it.isLetterOrDigit() }
        if (letter == null) Box(modifier.size(size), Alignment.Center) { Icon(Ic.globe, ink.faint, size) }
        else Box(modifier.size(size).clip(RoundedCornerShape(size * .28f)).background(ink.accent.copy(alpha = .2f)), Alignment.Center) { Label(letter.uppercase(), ink.text, size = (size.value * .56f).sp, weight = FontWeight.SemiBold) }
    }
}

/** 스페이스와 폴더의 아이콘: 그림 문자거나 젠 아이콘이에요. */
@Composable
fun SpaceIcon(icon: String?, tint: Color, size: Dp, fallback: Glyph? = null, name: String = "") {
    val context = LocalContext.current
    val glyph = icon?.let(ZenIcons::name)?.let { ZenIcons.load(context)[it] }
    when {
        // 모바일 스페이스의 기본 아이콘은 다른 아이콘과 어울리게 선으로 그려요.
        icon == com.timmnery.enso.core.Library.MOBILE_ICON -> Icon(Ic.phone, tint, size)
        glyph != null -> ZenIcon(glyph, tint, size * .92f)
        !icon.isNullOrBlank() && !icon.startsWith("chrome:") && !icon.startsWith("data:") && icon.length <= 14 -> Label(icon, tint, size = (size.value * .82f).sp)
        fallback != null -> Icon(fallback, tint, size)
        else -> Box(Modifier.size(size), Alignment.Center) { Box(Modifier.size(size * .42f).background(tint, CircleShape)) }
    }
}

@Composable
fun RecIcon(rec: Rec, size: Dp = 18.dp) {
    val live = watch(rec.id) { it.tab(rec.id)?.content?.icon }
    Favicon(rec.str("url").orEmpty(), rec.str("icon"), live, size)
}

// ---- 떠 있는 카드 ----

/** 뒤를 어둡게 하고 카드를 띄워요. 좁은 화면에서는 아래에서 올라오고, 넓은 화면에서는 가운데에 떠요. */
@Composable
fun Card(open: Boolean, onClose: () -> Unit, wide: Boolean, top: Boolean = false, width: Dp = 420.dp, low: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val ink = LocalInk.current
    val state = remember { MutableTransitionState(false) }.apply { targetState = open }
    if (!state.currentState && !state.targetState) return
    // 카드가 내려가기 시작할 때 자판도 같이 내려요. 카드가 다 사라진 뒤에야 내려가면 두 번 움직이는 것처럼 보여요.
    var inside by remember { mutableStateOf(false) }; val keys = LocalSoftwareKeyboardController.current; val focus = LocalFocusManager.current
    LaunchedEffect(open) { if (!open && inside) { keys?.hide(); focus.clearFocus() } }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(state, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (ink.dark) .45f else .22f)).pointerInput(Unit) { detectTapGestures { onClose() } })
        }
        val at = if (!wide || low) Alignment.BottomCenter else if (top) Alignment.TopCenter else Alignment.Center
        AnimatedVisibility(state, Modifier.align(at).pulled(open, low = !wide || low),
            enter = if (wide && !low) fadeIn(tween(140)) + scaleIn(tween(160), .97f) else slideInVertically(tween(220)) { it } + fadeIn(tween(120)),
            exit = if (wide && !low) fadeOut(tween(110)) + scaleOut(tween(120), .98f) else slideOutVertically(tween(180)) { it } + fadeOut(tween(160))) {
            Column(
                Modifier.over(if (!wide || low) 1f else if (top) 0f else .5f).onFocusChanged { inside = it.hasFocus }.padding(horizontal = 10.dp, vertical = if (top && wide) 56.dp else 10.dp)
                    .widthIn(max = width).fillMaxWidth().shadow(28.dp, RoundedCornerShape(22.dp), ambientColor = Color.Black.copy(.3f), spotColor = Color.Black.copy(.3f))
                    .background(ink.card, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).pointerInput(Unit) { detectTapGestures { } },
                content = content,
            )
        }
    }
}

@Composable
fun MenuRow(label: String, glyph: Glyph? = null, danger: Boolean = false, on: Boolean = false, hint: String? = null, lead: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val ink = LocalInk.current
    val color = if (danger) ink.danger else ink.cardText
    Row(Modifier.fillMaxWidth().tap(color, RoundedCornerShape(12.dp), onClick = onClick).heightIn(min = 46.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { Box(Modifier.width(34.dp)) { lead() } } else if (glyph != null) Icon(glyph, if (danger) color else ink.cardText.copy(alpha = .8f), 20.dp, modifier = Modifier.padding(end = 0.dp)).also { Spacer(Modifier.width(14.dp)) }
        Label(label, color, Modifier.weight(1f))
        if (hint != null) Label(hint, ink.cardFaint, size = 13.sp)
        if (on) Icon(Ic.check, ink.accentOnCard, 18.dp)
    }
}

/** 카드 위에서도 읽히는 강조색. */
val Ink.accentOnCard: Color get() = if (dark == (accent.lum() > .35f)) accent else cardText
fun Color.lum() = .2126f * red + .7152f * green + .0722f * blue

@Composable
fun CardTitle(text: String, sub: String? = null, lead: (@Composable () -> Unit)? = null) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { lead(); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Label(text, ink.cardText, size = 17.sp, weight = FontWeight.SemiBold, lines = 2)
            if (sub != null) Label(sub, ink.cardFaint, size = 13.sp, lines = 6)
        }
    }
}

@Composable fun Gap() = Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 14.dp).height(1.dp).background(LocalInk.current.cardText.copy(alpha = .08f)))

@Composable
fun Button(text: String, modifier: Modifier = Modifier, strong: Boolean = true, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = LocalInk.current
    val back = when { danger -> ink.danger; strong -> ink.accentOnCard; else -> ink.cardSoft }
    val text1 = when { !strong && !danger -> ink.cardText; back.lum() > .55f -> Color(0xFF1A1A1A); else -> Color.White }
    Box(modifier.heightIn(min = 46.dp).background(back.copy(alpha = back.alpha * if (enabled) 1f else .4f), RoundedCornerShape(14.dp)).tap(text1, RoundedCornerShape(14.dp), enabled, onClick = onClick).padding(horizontal = 20.dp), Alignment.Center) {
        Label(text, text1, weight = FontWeight.Medium)
    }
}

/** 설정 한 줄. 안에 스위치가 있으면 줄 어디를 눌러도 스위치가 바뀌어요. */
class Pressed { var on by mutableStateOf(false); var go: () -> Unit = {} }
val LocalPressed = staticCompositionLocalOf<Pressed?> { null }

@Composable
fun Switch(on: Boolean, onChange: (Boolean) -> Unit) {
    val ink = LocalInk.current
    LocalPressed.current?.let { line -> SideEffect { line.go = { onChange(!on) } }; DisposableEffect(line) { line.on = true; onDispose { line.on = false } } }
    val x by androidx.compose.animation.core.animateDpAsState(if (on) 18.dp else 0.dp, tween(150), label = "switch")
    Box(Modifier.size(44.dp, 26.dp).clip(CircleShape).background(if (on) ink.accentOnCard else ink.cardText.copy(alpha = .18f)).toggle(on, onChange).padding(3.dp)) {
        Box(Modifier.offset(x).size(20.dp).background(if (on && ink.accentOnCard.lum() > .7f) Color(0xFF1A1A1A) else Color.White, CircleShape))
    }
}

private fun Modifier.toggle(on: Boolean, change: (Boolean) -> Unit) = this.then(Modifier.clickable(interactionSource = null, indication = null, role = Role.Switch) { change(!on) })

@Composable
fun Slider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, onDone: () -> Unit = {}) {
    val ink = LocalInk.current
    val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
    BoxWithConstraints(modifier.height(40.dp).pointerInput(Unit) {
        awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); val c = e.changes.first(); if (c.pressed) { change((c.position.x / size.width).coerceIn(0f, 1f)); c.consume() } else if (c.previousPressed) done() } }
    }, Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(ink.cardText.copy(alpha = .12f), CircleShape))
        Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(6.dp).background(ink.accentOnCard, CircleShape))
        Box(Modifier.offset((maxWidth - 22.dp) * value.coerceIn(0f, 1f)).size(22.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape))
    }
}

/** 뒤로 쓸 때 손가락을 따라 살짝 작아지고 밀려요. 손을 떼면 닫히고, 되돌리면 제자리로 와요. */
@Composable
fun Modifier.pulled(on: Boolean, low: Boolean = false, round: Dp = 0.dp): Modifier {
    val ui = LocalUi.current
    return graphicsLayer {
        val p = if (on) ui.pull else 0f; if (p == 0f) return@graphicsLayer
        val s = 1f - .08f * p; scaleX = s; scaleY = s; translationX = ui.edge * 14.dp.toPx() * p
        if (low) { translationY = 46.dp.toPx() * p; alpha = 1f - .25f * p }
        if (round > 0.dp) { clip = true; shape = RoundedCornerShape(round * p) }
    }
}
