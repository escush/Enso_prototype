package com.timmnery.enso.ui

import com.timmnery.enso.L
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.core.*
import kotlin.math.*
import kotlinx.serialization.json.*

/** 젠의 색 고르기 판과 같은 규칙. 자리는 358칸 정사각형 위의 점이고, 방향이 색조, 가운데에서 떨어진 정도가 옅음이에요. */
private const val PAD = 358.0
private const val EXPLICIT = "explicit-lightness"

private data class Dot(val x: Double, val y: Double, val rgb: List<Int>)

private fun color(x: Double, y: Double, light: Double): List<Int> {
    val c = (PAD + 60) / 2; val dx = x + 29 - c; val dy = y + 29 - c
    val near = 1 - min((sqrt(dx * dx + dy * dy) - .2) / ((PAD + 30) / 2), 1.0)
    val hue = (Math.toDegrees(atan2(dy, dx)) + 360) % 360
    val v = light / 100; val ch = v * near.coerceIn(0.0, 1.0); val h = hue / 60; val m = v - ch; val k = ch * (1 - abs(h % 2 - 1))
    val (r, g, b) = when (h.toInt()) { 0 -> Triple(ch, k, 0.0); 1 -> Triple(k, ch, 0.0); 2 -> Triple(0.0, ch, k); 3 -> Triple(0.0, k, ch); 4 -> Triple(k, 0.0, ch); else -> Triple(ch, 0.0, k) }
    return listOf(r, g, b).map { ((it + m) * 255).roundToInt().coerceIn(0, 255) }
}

private val ANGLES = mapOf(1 to emptyList(), 2 to listOf(310.0), 3 to listOf(50.0, 310.0))
private val ALGO = mapOf(1 to "floating", 2 to "singleAnalogous", 3 to "analogous")

/** 첫 점에서 어울리는 색의 자리를 계산해요. */
private fun friends(x: Double, y: Double, n: Int): List<Pair<Double, Double>> {
    val c = PAD / 2; val a = atan2(y - c, x - c); val d = min(hypot(x - c, y - c), c)
    return ANGLES[n]!!.map { off -> val t = a + Math.toRadians(off); c + d * cos(t) to c + d * sin(t) }
}

private class Preset(val x: Double, val y: Double, val light: Double, val r: Int, val g: Int, val b: Int)
/** 젠에 들어 있는 색들. */
private val PRESETS = """330,248,95,242,234,228 282,127,95,242,155,187 255,75,65,166,114,157 244,165,95,242,94,107 234,190,100,255,133,88 217,220,97,248,213,88 135,191,91,52,232,149 84,145,85,108,186,217 99,54,54,102,103,137
349,219,100,254,251,250 323,94,100,255,233,243 274,47,95,241,209,236 319,154,100,255,203,209 319,219,100,255,224,211 288,292,100,255,249,229 38,265,99,222,253,235 17,125,99,220,243,252 88,36,90,197,198,229
188,53,35,78,58,90 244,111,41,105,53,88 255,170,56,143,64,66 233,199,69,177,109,64 232,226,84,215,179,93 250,299,80,205,204,164 85,275,66,122,169,130 112,197,38,34,97,73 117,136,42,38,69,107"""
    .split(' ', '\n').filter { it.isNotBlank() }.map { p -> p.split(',').map { it.toInt() }.let { Preset(it[0].toDouble(), it[1].toDouble(), it[2].toDouble(), it[3], it[4], it[5]) } }

@Composable
fun ColumnScope.ThemeEditor(id: String) {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val lib = library(); val space = lib[id] ?: return
    val before = remember { space.data["theme"] ?: JsonNull }
    val old = before as? JsonObject
    val start = remember {
        (old?.get("gradientColors") as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val rgb = (o["c"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.roundToInt() }?.takeIf { it.size >= 3 }?.take(3) ?: return@mapNotNull null
            val p = o.obj("position"); Dot((p?.get("x") as? JsonPrimitive)?.doubleOrNull ?: (PAD / 2), (p?.get("y") as? JsonPrimitive)?.doubleOrNull ?: (PAD / 2), rgb)
        }.take(3)
    }
    var dots by remember { mutableStateOf(start) }
    var light by remember { mutableFloatStateOf(((old?.get("gradientColors") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("lightness")?.let { (it as? JsonPrimitive)?.doubleOrNull ?: (it as? JsonPrimitive)?.content?.toDoubleOrNull() }?.toFloat() ?: 90f) }
    var opacity by remember { mutableFloatStateOf((old?.get("opacity") as? JsonPrimitive)?.floatOrNull ?: .5f) }
    var grain by remember { mutableFloatStateOf((old?.get("texture") as? JsonPrimitive)?.floatOrNull ?: 0f) }
    var saved by remember { mutableStateOf(false) }

    fun apply() = b.edit { l ->
        val colors = dots.mapIndexed { i, d -> buildJsonObject {
            putJsonArray("c") { d.rgb.forEach { add(it) } }; put("isCustom", false); put("algorithm", ALGO[dots.size]); put("isPrimary", i == 0); put("lightness", light.roundToInt())
            putJsonObject("position") { put("x", d.x.roundToInt()); put("y", d.y.roundToInt()) }; put("type", EXPLICIT)
        } }
        l.edit(id, "theme" to buildJsonObject { put("type", "gradient"); put("gradientColors", JsonArray(colors)); put("opacity", (opacity * 100).roundToInt() / 100.0); put("texture", (grain * 16).roundToInt() / 16.0); put("textureType", old?.str("textureType") ?: "grain") })
    }
    fun place(x: Double, y: Double, n: Int, exact: List<Int>? = null) {
        val l = light.toDouble()
        dots = listOf(Dot(x, y, exact ?: color(x, y, l))) + friends(x, y, n).map { (a, c) -> Dot(a, c, color(a, c, l)) }; apply()
    }
    // 완료를 누르지 않고 닫으면 처음 색으로 돌아가요.
    DisposableEffect(Unit) { onDispose { if (!saved) b.edit { l -> if (l[id] != null) l.edit(id, "theme" to before) else l } } }

    CardTitle(L("테마 편집"), space.str("name"))
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(38.dp).background(ink.cardSoft, CircleShape).tap(ink.cardText, CircleShape, label = L("색 없음")) { dots = emptyList(); apply() }, Alignment.Center) { Icon(Ic.close, ink.cardFaint, 15.dp) }
            PRESETS.forEach { p -> Box(Modifier.size(38.dp).background(Color(p.r, p.g, p.b), CircleShape).border(1.dp, ink.cardText.copy(.08f), CircleShape).clip(CircleShape).clickable { light = p.light.toFloat(); place(p.x, p.y, dots.size.coerceAtLeast(1), listOf(p.r, p.g, p.b)) }) }
        }
        val px = LocalDensity.current
        BoxWithConstraints(Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(max = 250.dp).aspectRatio(1.35f, matchHeightConstraintsFirst = true).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(18.dp))) {
            val w = with(px) { maxWidth.toPx() }; val h = with(px) { maxHeight.toPx() }
            val dotSize = 34.dp; val n by rememberUpdatedState(dots.size.coerceAtLeast(1))
            Canvas(Modifier.fillMaxSize().pointerInput(id) {
                fun put(o: Offset) = place((o.x / size.width).coerceIn(0f, 1f) * PAD, (o.y / size.height).coerceIn(0f, 1f) * PAD, n)
                awaitEachGesture { val d = awaitFirstDown(); d.consume(); put(d.position); drag(d.id) { it.consume(); put(it.position) } }
            }) {
                val g = 26; val l = light.toDouble().coerceAtLeast(35.0)
                for (i in 0 until g) for (j in 0 until g) { val c = color((i + .5) / g * PAD, (j + .5) / g * PAD, l); drawRect(Color(c[0], c[1], c[2]), Offset(i * size.width / g, j * size.height / g), androidx.compose.ui.geometry.Size(size.width / g + 1, size.height / g + 1)) }
            }
            dots.asReversed().forEachIndexed { r, d ->
                val main = r == dots.lastIndex; val s = if (main) dotSize else 24.dp; val half = with(px) { s.toPx() } / 2
                Box(Modifier.offset { IntOffset((d.x / PAD * w - half).roundToInt(), (d.y / PAD * h - half).roundToInt()) }.size(s).shadow(4.dp, CircleShape).background(Color(d.rgb[0], d.rgb[1], d.rgb[2]), CircleShape).border(3.dp, Color.White, CircleShape))
            }
            if (dots.isEmpty()) Label(L("눌러서 색을 고르세요"), Color.Black.copy(.6f), Modifier.align(Alignment.Center), size = 14.sp)
        }
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Chips(listOf(1 to L("한 색"), 2 to L("두 색"), 3 to L("세 색")), dots.size) { n -> val d = dots.firstOrNull() ?: Dot(217.0, 220.0, listOf(248, 213, 88)); place(d.x, d.y, n, d.rgb) } }
        Line(L("밝기"), light / 100f) { light = (it * 100).coerceAtLeast(5f); dots.firstOrNull()?.let { d -> place(d.x, d.y, dots.size) } }
        Line(L("진하기"), (opacity - .3f) / .5f) { opacity = .3f + it * .5f; apply() }
        Line(L("질감"), grain) { grain = it; apply() }
    }
    Buttons(L("취소"), L("완료"), no = { ui.sheet = null }) { saved = true; ui.sheet = null }
}

@Composable
private fun Line(name: String, value: Float, change: (Float) -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Label(name, LocalInk.current.cardFaint, Modifier.width(56.dp), size = 14.sp); Slider(value, change, Modifier.weight(1f))
}
