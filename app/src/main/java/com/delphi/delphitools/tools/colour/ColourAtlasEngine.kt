package com.delphi.delphitools.tools.colour

import com.delphi.delphitools.colour.ColourStyle
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.fromHsl
import com.delphi.delphitools.colour.hsb
import com.delphi.delphitools.colour.hsl
import com.delphi.delphitools.colour.lab
import com.delphi.delphitools.colour.luminance
import com.delphi.delphitools.colour.oklab
import com.delphi.delphitools.colour.oklabToLinear
import com.delphi.delphitools.colour.oklch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** dt-ios ColourAtlasEngine. */
object ColourAtlasEngine {
    data class Notation(val label: String, val value: String)

    private fun bytes(colour: Rgb) = colour.clamped.let { intArrayOf((it.r * 255).roundToInt(), (it.g * 255).roundToInt(), (it.b * 255).roundToInt()) }

    fun notations(colour: Rgb, style: ColourStyle = ColourStyle.current): List<Notation> {
        val (r, g, b) = bytes(colour).toList()
        val hsl = colour.hsl()
        val hsv = colour.hsb()
        val (y, cb, cr) = ycbcr(colour).toList()
        fun decimal(byte: Int) = style.number(byte / 255.0, 4)
        fun lab(name: String, v: DoubleArray, own: Int) = "$name(${v.joinToString(" ") { style.number(it, own) }})"
        val oklch = colour.oklch()
        return listOf(
            Notation("HEX", style.hex(colour)),
            Notation("RGB", "rgb($r, $g, $b)"),
            Notation("Decimal RGB", "rgb(${decimal(r)}, ${decimal(g)}, ${decimal(b)})"),
            Notation("HSL", "hsl(${style.hue(hsl[0], 1)}, ${style.number(hsl[1], 1)}%, ${style.number(hsl[2], 1)}%)"),
            Notation("HSV", "hsv(${style.hue(hsv[0], 1)}, ${style.number(hsv[1] * 100, 1)}%, ${style.number(hsv[2] * 100, 1)}%)"),
            Notation("LAB", lab("lab", colour.lab(), 2)),
            Notation("OKLAB", lab("oklab", colour.oklab(), 4)),
            Notation("OKLCH", "oklch(${style.number(oklch[0], 4)} ${style.number(oklch[1], 4)} ${style.hue(oklch[2], 1)})"),
            Notation("YCbCr", "ycbcr($y, $cb, $cr)"),
            Notation("Luminance", ColourStyle.fixed(colour.luminance, 3)),
        )
    }

    /** BT.601 studio range, from the 8-bit channels. */
    fun ycbcr(colour: Rgb): IntArray {
        val (r, g, b) = bytes(colour).map { it.toDouble() }
        return intArrayOf(
            (16 + (65.481 * r + 128.553 * g + 24.966 * b) / 255).roundToInt(),
            (128 + (-37.797 * r - 74.203 * g + 112.0 * b) / 255).roundToInt(),
            (128 + (112.0 * r - 93.786 * g - 18.214 * b) / 255).roundToInt(),
        )
    }

    /** The largest OKLCH chroma inside sRGB at lightness `l` and hue `h`, by bisection. */
    fun maxChroma(l: Double, h: Double): Double {
        val angle = Math.toRadians(h)
        var lo = 0.0
        var hi = 0.5
        repeat(24) {
            val mid = (lo + hi) / 2
            val inside = oklabToLinear(l, mid * cos(angle), mid * sin(angle)).all { it >= -1e-5 && it <= 1 + 1e-5 }
            if (inside) lo = mid else hi = mid
        }
        return lo
    }

    /** The base colour followed by `steps` mixes towards `target` (0 or 1). */
    fun scale(colour: Rgb, target: Double, steps: Int = 8): List<Rgb> = listOf(colour) + (1..steps).map { i ->
        val t = i.toDouble() / (steps + 1)
        Rgb(colour.r + (target - colour.r) * t, colour.g + (target - colour.g) * t, colour.b + (target - colour.b) * t)
    }

    /** Hue rotations in HSL, as the web atlas does them. */
    fun harmony(colour: Rgb, offsets: List<Double>): List<Rgb> {
        val (h, s, l) = colour.hsl().toList()
        return offsets.map { fromHsl(ColourStyle.wrapped(h + it), s, l) }
    }
}
