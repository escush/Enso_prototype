package com.timmnery.enso.ui

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.timmnery.enso.core.Look
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonElement

/** 스페이스 색에서 나온 화면 색. 글자, 선, 눌린 자리 모두 여기서 가져와요. */
@Immutable
class Ink(val dark: Boolean, val text: Color, val accent: Color, card: Color? = null, on: Color? = null) {
    val faint = text.copy(alpha = .58f)
    val line = text.copy(alpha = .12f)
    val soft = text.copy(alpha = .08f)
    /** 고른 탭과 에센셜의 바탕. */
    val lifted = if (dark) Color.White.copy(alpha = .14f) else Color.White.copy(alpha = .72f)
    /** 메뉴와 주소창 카드. */
    val card = card ?: if (dark) Color(0xFF1F1F22) else Color(0xFFFCFCFC)
    val cardText = on ?: if (dark) Color(0xFFF1F1F1) else Color(0xFF1D1D1F)
    val cardFaint = cardText.copy(alpha = .56f)
    val cardSoft = cardText.copy(alpha = .06f)
    val danger = if (dark) Color(0xFFFF8A80) else Color(0xFFC62828)
}

val LocalInk = staticCompositionLocalOf { Ink(false, Color.Black, Color(0xFF7A5C3E)) }

private fun DoubleArray.color(alpha: Float = 1f) = Color(this[0].toFloat() / 255, this[1].toFloat() / 255, this[2].toFloat() / 255, alpha)

class Skin(val look: Look, tones: List<Color>? = null) {
    val ink = Ink(look.dark, look.text.color(.92f), tones?.get(0) ?: look.accent.color(), tones?.get(1), tones?.get(2))
    private var made: Pair<Int, ImageBitmap>? = null

    /** 배경을 작은 그림으로 만들어 부드럽게 늘려요. */
    fun image(w: Float, h: Float): ImageBitmap {
        val key = (w / h * 20).roundToInt()
        made?.let { if (it.first == key) return it.second }
        val n = if (look.plain) 1 else 48
        val px = IntArray(n * n) { i -> look.at((i % n + .5) / n, (i / n + .5) / n, w.toDouble(), h.toDouble()).color().toArgb() }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).asImageBitmap().also { made = key to it }
    }
}

/** 폰이 배경화면에서 색을 뽑아 줄 수 있으면 true. 안드로이드 12부터예요. */
val TONES = android.os.Build.VERSION.SDK_INT >= 31

/** @param phone 스페이스의 색 대신 폰 배경화면의 색(머티리얼 유)을 쓰면 true. */
@Composable
fun rememberSkin(theme: JsonElement?, dark: Boolean = isSystemInDarkTheme(), phone: Boolean = false): Skin {
    if (!phone || !TONES) return remember(theme, dark) { Skin(Look.of(theme, dark)) }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun c(id: Int) = context.getColor(id)
    val all = if (dark) listOf(android.R.color.system_neutral2_900, android.R.color.system_accent1_200, android.R.color.system_neutral1_800, android.R.color.system_neutral1_50).map(::c)
        else listOf(android.R.color.system_accent2_100, android.R.color.system_accent1_600, android.R.color.system_neutral1_10, android.R.color.system_neutral1_900).map(::c)
    return remember(all, dark) { Skin(Look.flat(all[0], dark), all.drop(1).map { Color(it) }) }
}

private val noise: ImageBitmap by lazy {
    val n = 160; val r = java.util.Random(7)
    Bitmap.createBitmap(IntArray(n * n) { val v = (128 + r.nextGaussian() * 60).toInt().coerceIn(0, 255); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
}
private val grain by lazy { ShaderBrush(ImageShader(noise, TileMode.Repeated, TileMode.Repeated)) }

/** 창 전체 크기를 기준으로 그려서, 어느 부분만 그려도 이어져 보여요. */
fun DrawScope.paintSkin(skin: Skin, full: Size = size, dx: Float = 0f, dy: Float = 0f) {
    drawImage(skin.image(full.width.coerceAtLeast(1f), full.height.coerceAtLeast(1f)), dstOffset = IntOffset(-dx.roundToInt(), -dy.roundToInt()),
        dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()), filterQuality = FilterQuality.High)
    if (skin.look.grain > 0) drawRect(grain, alpha = (skin.look.grain * .28).toFloat(), blendMode = BlendMode.Overlay)
}

@Composable
fun Backdrop(skin: Skin, modifier: Modifier = Modifier) {
    Crossfade(skin, modifier, tween(280), label = "space") { s -> Canvas(Modifier.fillMaxSize()) { paintSkin(s) } }
}

/** 웹페이지는 모서리를 깎을 수 없어서, 배경색으로 모서리를 덮어 둥글게 보이게 해요. */
@Composable
fun Corners(skin: Skin, full: Size, offset: () -> androidx.compose.ui.geometry.Offset, top: Dp, bottom: Dp) {
    Box(Modifier.fillMaxSize()) {
        // 자르지 않으면 바탕이 칸 밖까지 칠해져서, 나눠 보기의 옆 칸을 덮어요.
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val t = CornerRadius(top.toPx()); val b = CornerRadius(bottom.toPx())
            val hole = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), t, t, b, b)) }
            clipPath(hole, ClipOp.Difference) { val o = offset(); paintSkin(skin, full, o.x, o.y) }
        }
    }
}

/** 모서리 둥글기. 꾸미기에서 고른 값에 맞춰 함께 커지고 작아져요. */
@Composable fun rounded(base: Int): Dp = (base * LocalMine.current.corner / 14f).dp
@Composable fun round(base: Int) = RoundedCornerShape(rounded(base))

/** 고른 탭의 얇은 그림자. 바탕이 비치니까 칸 바깥쪽에만 그려요. */
fun Modifier.lift(corner: Dp) = drawBehind {
    val r = CornerRadius(corner.toPx()); val d = 1.dp.toPx()
    val hole = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), r)) }
    clipPath(hole, ClipOp.Difference) { drawRoundRect(Color.Black.copy(alpha = .08f), androidx.compose.ui.geometry.Offset(-d, 0f), Size(size.width + 2 * d, size.height + 2 * d), CornerRadius(corner.toPx() + d)) }
}
