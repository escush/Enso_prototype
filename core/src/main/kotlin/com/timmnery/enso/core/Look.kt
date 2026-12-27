package com.timmnery.enso.core

import kotlin.math.*
import kotlinx.serialization.json.*

/**
 * 스페이스의 배경색과 글자색. 젠의 `ZenGradientGenerator.mjs`(MPL 2.0) 계산을 옮긴 것이라 PC와 같은 색이 나와요.
 * 색은 0~255 범위의 [r, g, b]예요.
 */
class Look private constructor(private val colors: List<Color>, private val opacity: Double, val grain: Double, private val systemDark: Boolean) {
    private class Color(val rgb: DoubleArray, val custom: Boolean, val primary: Boolean)

    val dark: Boolean
    val accent: DoubleArray
    val text: DoubleArray
    val plain get() = colors.isEmpty()

    init {
        val main = (colors.firstOrNull { it.primary } ?: colors.getOrNull(colors.size / 2))
        if (main == null) {
            dark = systemDark
            val native = if (dark) blend(ZEN_ACCENT, BLACK, .4) else ZEN_ACCENT
            accent = uiAccent(native, dark, systemDark); text = title(native, dark)
        } else {
            // 직접 고른 색은 섞지 않고 그대로 칠하니까 그 색 위에서 읽기 쉬운 쪽을 골라요.
            val bg = if (main.custom) main.rgb else over(main.rgb, layerAlpha, underlay).map2(::roundHalfUp)
            dark = contrast(bg, blend(title(main.rgb, true), bg, TEXT_ALPHA)) > contrast(bg, blend(title(main.rgb, false), bg, TEXT_ALPHA))
            accent = uiAccent(main.rgb, dark, systemDark); text = title(main.rgb, dark)
        }
    }

    /** 색 아래에 깔리는 밑바탕은 테마가 아니라 기기의 밝은/어두운 모드를 따라가요. */
    private val underlay get() = if (systemDark) DARK else WHITE
    private val intensity get() = ((opacity - MIN_OPACITY) / (MAX_OPACITY - MIN_OPACITY)).coerceIn(0.0, 1.0)
    private val layerAlpha get() = MIN_LAYER + (MAX_LAYER - MIN_LAYER) * intensity.pow(2)

    private fun withUnderlay(c: DoubleArray): DoubleArray { val m = MAX_UNDERLAY_MIX * intensity.pow(2); return c.mix(underlay, m) }
    private fun paint(c: DoubleArray) = over(withUnderlay(c), layerAlpha, underlay)

    private val ordered = colors.sortedByDescending { it.primary }.map { it.rgb }

    /** 배경의 한 점. [u], [v]는 가로세로 0~1, [w], [h]는 화면 크기예요. */
    fun at(u: Double, v: Double, w: Double, h: Double): DoubleArray {
        if (colors.isEmpty()) return if (dark) doubleArrayOf(19.0, 19.0, 19.0) else doubleArrayOf(233.0, 233.0, 233.0)
        if (colors.size == 1) return if (colors[0].custom) colors[0].rgb else paint(colors[0].rgb)
        if (colors.any { it.custom }) {
            // 색을 직접 고른 그라데이션: 330도 방향으로 고르게.
            val a = Math.toRadians(-30.0); val dx = sin(a); val dy = -cos(a)
            val len = abs(w * dx) + abs(h * dy)
            val t = (((u - .5) * w * dx + (v - .5) * h * dy) / len + .5).coerceIn(0.0, 1.0) * (colors.size - 1)
            val i = min(t.toInt(), colors.size - 2)
            fun c(x: Color) = if (x.custom) x.rgb else paint(x.rgb)
            return c(colors[i]).mix(c(colors[i + 1]), t - i)
        }
        val base = paint(base(u, v, w, h))
        if (ordered.size < 3) return base
        // 세 번째 색은 위에서 아래로 짙어져요.
        val ref = base(u, v, 1.6, 1.0)
        val under = paint(ref); val target = paint(ref.mixLinear(ordered[2], v * OVERLAY_ALPHA))
        var alpha = v * OVERLAY_ALPHA
        for (i in 0..2) {
            if (target[i] < under[i] && under[i] > 0) alpha = max(alpha, (under[i] - target[i]) / under[i])
            else if (target[i] > under[i] && under[i] < 255) alpha = max(alpha, (target[i] - under[i]) / (255 - under[i]))
        }
        if (alpha <= 0) return base
        alpha = min(1.0, alpha)
        val top = DoubleArray(3) { ((target[it] - under[it] * (1 - alpha)) / alpha).coerceIn(0.0, 255.0) }
        return over(top, alpha, base)
    }

    private fun base(u: Double, v: Double, w: Double, h: Double): DoubleArray {
        val dx = min(1.0, w / h); val dy = min(1.0, h / w)
        val vx = dx * w; val vy = dy * h
        val t = (((u - .5 + dx / 2) * w * vx + (v - .5 + dy / 2) * h * vy) / (vx * vx + vy * vy)).coerceIn(0.0, 1.0)
        return oklabMix(ordered[0], ordered[1], (t / BASE_END).coerceIn(0.0, 1.0))
    }

    companion object {
        private const val MIN_LAYER = .2; private const val MAX_LAYER = .88
        private const val MIN_OPACITY = .3; private const val MAX_OPACITY = .8
        private const val MAX_UNDERLAY_MIX = .18; private const val TEXT_ALPHA = .9; private const val TEXT_TINT = .14
        private const val BASE_END = .75; private const val OVERLAY_ALPHA = .9
        private val DARK = doubleArrayOf(19.0, 19.0, 19.0); private val WHITE = doubleArrayOf(255.0, 255.0, 255.0); private val BLACK = DoubleArray(3)
        private val ZEN_ACCENT = doubleArrayOf(255.0, 184.0, 124.0)

        fun of(theme: JsonElement?, systemDark: Boolean): Look {
            val o = theme as? JsonObject ?: JsonObject(emptyMap())
            val list = (o["gradientColors"] as? JsonArray).orEmpty().mapNotNull { e ->
                val c = e as? JsonObject ?: return@mapNotNull null
                val rgb = when (val v = c["c"]) {
                    is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }.takeIf { it.size >= 3 }?.take(3)?.toDoubleArray()
                    is JsonPrimitive -> hex(v.content)
                    else -> null
                } ?: return@mapNotNull null
                Color(rgb.map2 { it.coerceIn(0.0, 255.0) }, c.bool("isCustom"), c.bool("isPrimary"))
            }
            fun num(k: String, d: Double) = (o[k] as? JsonPrimitive)?.doubleOrNull ?: d
            return Look(list, num("opacity", .5), num("texture", .0).coerceIn(0.0, 1.0), systemDark)
        }

        /** 한 가지 색으로 고르게. [rgb]는 0xRRGGBB예요. */
        fun flat(rgb: Int, dark: Boolean) = Look(listOf(Color(doubleArrayOf((rgb shr 16 and 255).toDouble(), (rgb shr 8 and 255).toDouble(), (rgb and 255).toDouble()), true, true)), .5, .0, dark)

        private fun hex(s: String): DoubleArray? {
            val h = s.removePrefix("#").let { if (it.length == 3) it.map { c -> "$c$c" }.joinToString("") else it }
            return if (h.length >= 6) runCatching { DoubleArray(3) { h.substring(it * 2, it * 2 + 2).toInt(16).toDouble() } }.getOrNull() else null
        }

        private inline fun DoubleArray.map2(f: (Double) -> Double) = DoubleArray(size) { f(this[it]) }
        private fun roundHalfUp(x: Double) = floor(x + .5)
        private fun DoubleArray.mix(o: DoubleArray, t: Double) = DoubleArray(3) { this[it] * (1 - t) + o[it] * t }
        private fun over(c: DoubleArray, alpha: Double, under: DoubleArray) = under.mix(c, alpha)
        private fun blend(a: DoubleArray, b: DoubleArray, p: Double) = b.mix(a, p).map2(::roundHalfUp)
        private fun title(c: DoubleArray, dark: Boolean) = blend(c, if (dark) WHITE else BLACK, TEXT_TINT)

        private fun toLinear(v: Double) = (v / 255).let { if (it <= .04045) it / 12.92 else ((it + .055) / 1.055).pow(2.4) }
        private fun toSrgb(v: Double) = ((if (v <= .0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - .055) * 255).coerceIn(0.0, 255.0)
        private fun DoubleArray.mixLinear(o: DoubleArray, t: Double) = DoubleArray(3) { toSrgb(toLinear(this[it]).let { a -> a + (toLinear(o[it]) - a) * t }) }

        private fun oklab(c: DoubleArray): DoubleArray {
            val r = toLinear(c[0]); val g = toLinear(c[1]); val b = toLinear(c[2])
            val l = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
            val m = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
            val s = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
            return doubleArrayOf(.2104542553 * l + .793617785 * m - .0040720468 * s, 1.9779984951 * l - 2.428592205 * m + .4505937099 * s, .0259040371 * l + .7827717662 * m - .808675766 * s)
        }

        private fun oklabMix(a: DoubleArray, b: DoubleArray, t: Double): DoubleArray {
            val x = oklab(a); val y = oklab(b); val (l0, a0, b0) = DoubleArray(3) { x[it] + (y[it] - x[it]) * t }.toList()
            val l = (l0 + .3963377774 * a0 + .2158037573 * b0).pow(3); val m = (l0 - .1055613458 * a0 - .0638541728 * b0).pow(3); val s = (l0 - .0894841775 * a0 - 1.291485548 * b0).pow(3)
            return doubleArrayOf(toSrgb(4.0767416621 * l - 3.3077115913 * m + .2309699292 * s), toSrgb(-1.2684380046 * l + 2.6097574011 * m - .3413193965 * s), toSrgb(-.0041960863 * l - .7034186147 * m + 1.707614701 * s))
        }

        private fun luminance(c: DoubleArray): Double { val (r, g, b) = c.map { (it / 255).let { v -> if (v <= .03928) v / 12.92 else ((v + .055) / 1.055).pow(2.4) } }; return .2126 * r + .7152 * g + .0722 * b }
        private fun contrast(a: DoubleArray, b: DoubleArray): Double { val x = luminance(a); val y = luminance(b); return (max(x, y) + .05) / (min(x, y) + .05) }

        private fun uiAccent(c: DoubleArray, dark: Boolean, systemDark: Boolean): DoubleArray {
            if (dark || (c[0] == c[1] && c[1] == c[2])) return c
            val r = c[0] / 255; val g = c[1] / 255; val b = c[2] / 255
            val hi = maxOf(r, g, b); val lo = minOf(r, g, b); val d = hi - lo; val l0 = (hi + lo) / 2
            val s0 = if (l0 > .5) d / (2 - hi - lo) else d / (hi + lo)
            val h = (when (hi) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 }) / 6
            val s = min(1.0, s0 + .3); val l = l0 * .4 + (if (systemDark) .62 else .42) * .6
            val q = if (l < .5) l * (1 + s) else l + s - l * s; val p = 2 * l - q
            fun ch(t0: Double): Double { val t = (t0 + 1) % 1; return when { t < 1.0 / 6 -> p + (q - p) * 6 * t; t < .5 -> q; t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6; else -> p } }
            return doubleArrayOf(ch(h + 1.0 / 3), ch(h), ch(h - 1.0 / 3)).map2 { roundHalfUp(it * 255) }
        }
    }
}
