package com.delphi.delphitools.colour

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.truncate

/** dt-ios Apca: lightness contrast (APCA-W3 0.0.98G-4g), with the web's uses, marks and suggestion targets. */
object Apca {
    private fun y(colour: Rgb): Double {
        val argb = colour.toArgb()
        fun power(shift: Int) = ((argb shr shift and 0xFF) / 255.0).pow(2.4)
        val y = 0.2126729 * power(16) + 0.7151522 * power(8) + 0.072175 * power(0)
        return if (y > 0.022) y else y + (0.022 - y).pow(1.414)
    }

    /** Lc, about -108 to 106; positive is dark text on a light ground. */
    fun contrast(text: Rgb, ground: Rgb): Double {
        val ink = y(text)
        val paper = y(ground)
        if (abs(paper - ink) < 0.0005) return 0.0
        if (paper > ink) {
            val sapc = (paper.pow(0.56) - ink.pow(0.57)) * 1.14
            return if (sapc < 0.1) 0.0 else (sapc - 0.027) * 100
        }
        val sapc = (paper.pow(0.65) - ink.pow(0.62)) * 1.14
        return if (sapc > -0.1) 0.0 else (sapc + 0.027) * 100
    }

    /** [Hidden] is content meant to stay unseen, met below its mark. */
    enum class Use(val title: String, val lc: Double) {
        Body("Body text", 75.0), Large("Large text", 60.0), Controls("Controls", 45.0), Decoration("Decoration", 30.0), Hidden("Hidden", 15.0);

        val threshold get() = if (this == Hidden) "Lc <15" else "Lc ${lc.toInt()}+"

        /** The sign of `lc` is only its polarity. */
        fun isMet(lc: Double) = if (this == Hidden) abs(lc) < this.lc else abs(lc) >= this.lc
    }

    /** The first use an Lc meets; null below Decoration. */
    fun grade(lc: Double): Use? = Use.entries.firstOrNull { it != Use.Hidden && it.isMet(lc) }

    const val SCALE_END = 106.0
    val marks = listOf(15.0, 30.0, 45.0, 60.0, 75.0, 90.0)

    /** Lc 75 is the least for body text, Lc 90 preferred. */
    val targets = listOf(75.0, 90.0)

    /** One decimal, cut towards zero so it never reads past a threshold. */
    fun figure(lc: Double): String {
        val cut = truncate(abs(lc) * 10) / 10
        return (if (lc < 0 && cut > 0) "\u2212" else "") + ColourStyle.fixed(cut, 1)
    }

    fun text(lc: Double) = "Lc " + figure(lc)
}
