package com.delphi.delphitools.colour

import kotlin.math.roundToInt

/** dt-ios ColourVision's types: a 3×3 matrix per vision type in linear sRGB, row-major (Machado 2009, anomaly 0.6). */
enum class ColourBlindness(val displayName: String, val severity: String, val shortDescription: String, val matrix: DoubleArray) {
    Normal("Normal Vision", "None", "Full colour vision", doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)),
    Protanopia(
        "Protanopia", "Full", "Red-blind (~1% AMAB)",
        doubleArrayOf(0.152286, 1.052583, -0.204868, 0.114503, 0.786281, 0.099216, -0.003882, -0.048116, 1.051998),
    ),
    Deuteranopia(
        "Deuteranopia", "Full", "Green-blind (~1% AMAB)",
        doubleArrayOf(0.367322, 0.860646, -0.227968, 0.280085, 0.672501, 0.047413, -0.01182, 0.04294, 0.968881),
    ),
    Tritanopia(
        "Tritanopia", "Full", "Blue-blind (~0.003%)",
        doubleArrayOf(1.255528, -0.076749, -0.178779, -0.078411, 0.930809, 0.147602, 0.004733, 0.691367, 0.3039),
    ),
    Protanomaly(
        "Protanomaly", "Partial", "Red-weak (~1% AMAB)",
        doubleArrayOf(0.38545, 0.769005, -0.154455, 0.100526, 0.829802, 0.069673, -0.007442, -0.02219, 1.029632),
    ),
    Deuteranomaly(
        "Deuteranomaly", "Partial", "Green-weak (~5% AMAB)",
        doubleArrayOf(0.498864, 0.674741, -0.173604, 0.205199, 0.754872, 0.039929, -0.011131, 0.030969, 0.980162),
    ),
    Tritanomaly(
        "Tritanomaly", "Partial", "Blue-weak (~0.01%)",
        doubleArrayOf(1.104996, -0.046633, -0.058363, -0.032137, 0.971635, 0.060503, 0.001336, 0.317922, 0.680742),
    ),

    // bt.709 relative luminance
    Achromatopsia(
        "Achromatopsia", "Full", "Total colour blindness (~0.003%)",
        doubleArrayOf(0.2126, 0.7152, 0.0722, 0.2126, 0.7152, 0.0722, 0.2126, 0.7152, 0.0722),
    ),
}

/** This colour as 8-bit sRGB, seen as `type`. */
fun Rgb.simulate(type: ColourBlindness): Rgb = rgbOf(ColourVision.simulate(toArgb(), type))

/** dt-ios ColourVision: the vision matrices over 8-bit sRGB through lookup tables, with the web's numbers. */
object ColourVision {
    private const val STEPS = 65535

    private fun toByte(linear: Double) = (fromLinear(linear) * 255).coerceIn(0.0, 255.0).roundToInt()

    private val decode = DoubleArray(256) { toLinear(it / 255.0) }
    private val coarse = ByteArray(STEPS + 1) { toByte(it.toDouble() / STEPS).toByte() }

    /** The least linear value that encodes to each byte. */
    private val lowest = DoubleArray(256) { byte ->
        var low = 0.0
        var high = 1.0
        while (true) {
            val mid = (low + high) / 2
            if (mid == low || mid == high) break
            if (toByte(mid) < byte) low = mid else high = mid
        }
        high
    }

    private fun encoded(linear: Double): Int {
        val v = linear.coerceIn(0.0, 1.0)
        val n = coarse[(v * STEPS).toInt()].toInt() and 0xFF
        return if (n < 255 && v >= lowest[n + 1]) n + 1 else n
    }

    /** One ARGB pixel, not premultiplied; alpha kept. */
    fun simulate(pixel: Int, type: ColourBlindness): Int {
        if (type == ColourBlindness.Normal) return pixel
        val m = type.matrix
        val r = decode[pixel shr 16 and 0xFF]
        val g = decode[pixel shr 8 and 0xFF]
        val b = decode[pixel and 0xFF]
        return (pixel and 0xFF000000.toInt()) or
            (encoded(m[0] * r + m[1] * g + m[2] * b) shl 16) or
            (encoded(m[3] * r + m[4] * g + m[5] * b) shl 8) or
            encoded(m[6] * r + m[7] * g + m[8] * b)
    }
}
