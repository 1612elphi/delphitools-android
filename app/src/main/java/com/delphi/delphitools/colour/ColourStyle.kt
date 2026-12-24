package com.delphi.delphitools.colour

import com.delphi.delphitools.settings.AppSettings
import java.math.BigDecimal
import java.math.RoundingMode

/** Canon ColourStyle: how colours are written, the colour settings over each notation's own form. */
data class ColourStyle(
    /** `auto` keeps the hex's own case; `lower` or `upper` sets it. */
    val hexCase: String = "auto",
    val hexHash: Boolean = true,
    /** Decimals of every fractional notation; null keeps each one's own. */
    val precision: Int? = null,
) {
    fun hex(colour: Rgb) = hex(colour.hex)

    /** `code` is hex digits with or without `#`. */
    fun hex(code: String): String {
        val digits = code.removePrefix("#").let {
            when (hexCase) {
                "lower" -> it.lowercase()
                "upper" -> it.uppercase()
                else -> it
            }
        }
        return if (hexHash) "#$digits" else digits
    }

    /** `value` with [precision] decimals, or `own` without one. */
    fun number(value: Double, own: Int) = fixed(value, precision ?: own)

    /** [number] for a hue in 0...360; one that rounds to 360 is 0. */
    fun hue(degrees: Double, own: Int) = hueText(degrees, precision ?: own)

    companion object {
        /** The colour settings. Reads Compose state. */
        val current get() = ColourStyle(AppSettings.hexCase.value, AppSettings.hexHash.value, AppSettings.colourPrecision.value)

        fun hueText(degrees: Double, decimals: Int): String {
            val text = fixed(degrees, decimals)
            return if (text.toDouble() >= 360) fixed(0.0, decimals) else text
        }

        /** `decimals` places, ties away from zero as JavaScript's `toFixed`, without a minus on zero. */
        fun fixed(value: Double, decimals: Int): String {
            if (!value.isFinite()) return value.toString()
            // string.format misrounds ties
            return BigDecimal(value).setScale(decimals, RoundingMode.HALF_UP).toPlainString()
        }

        /** A hue in 0..<360. */
        fun wrapped(degrees: Double): Double {
            val turn = degrees % 360
            // tiny negatives reach 360
            return if (turn < 0) (turn + 360) % 360 else turn
        }
    }
}

/** The hex under the colour settings; [hex] is the fixed form. */
val Rgb.hexText get() = ColourStyle.current.hex(this)

/** [hexText], always with `#`, for CSS and Tailwind code. */
val Rgb.cssText get() = ColourStyle.current.copy(hexHash = true).hex(this)
