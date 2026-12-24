package com.delphi.delphitools.colour

import com.delphi.delphitools.settings.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Canon ColourStyle.selfCheck: vectors from the web's `format-prefs-test.ts` and `inv-colour-test.ts`. */
class ColourStyleTest {
    private val blue = parseHex("3B82F6")!!
    private val nearRed = parseHex("FF0001")!!

    @After
    fun reset() = AppSettings.all.forEach { it.reset() }

    @Test
    fun hexCaseAndHash() {
        assertEquals("#3b82f6", ColourStyle().hex("#3b82f6"))
        assertEquals("#3B82F6", ColourStyle("upper").hex("#3b82f6"))
        assertEquals("3B82F6", ColourStyle("upper", hexHash = false).hex("#3b82f6"))
        assertEquals("#3b82f6", ColourStyle("lower").hex("3B82F6"))
        assertEquals("3b82f6", ColourStyle("lower", hexHash = false).hex("3b82f6"))
    }

    @Test
    fun precision() {
        val whole = ColourStyle(precision = 0)
        assertEquals("hsl(217, 91%, 60%)", blue.formatted(ColourFormat.HSL, whole))
        assertEquals("lab(56 18 -64)", blue.formatted(ColourFormat.LAB, whole))
        assertEquals("oklab(1 0 0)", blue.formatted(ColourFormat.OKLAB, whole))
        assertEquals("oklch(1 0 260)", blue.formatted(ColourFormat.OKLCH, whole))
        assertEquals("rgb(59, 130, 246)", blue.formatted(ColourFormat.RGB, whole))
        assertEquals("hsl(217.219, 91.220%, 59.804%)", blue.formatted(ColourFormat.HSL, ColourStyle(precision = 3)))
        assertEquals("oklab(0.60 0.00 0.00)", parseHex("7F7F80")!!.formatted(ColourFormat.OKLAB, ColourStyle(precision = 2)))
    }

    @Test
    fun hueOf360IsZero() {
        assertEquals("hsl(0, 100%, 50%)", nearRed.formatted(ColourFormat.HSL))
        assertEquals("hsl(359.8, 100.0%, 50.0%)", nearRed.formatted(ColourFormat.HSL, ColourStyle(precision = 1)))
        assertEquals("oklch(0.1740 0.0705 0.0)", parseHex("26000F")!!.formatted(ColourFormat.OKLCH))
    }

    @Test
    fun fixedAndWrapped() {
        val rounded = listOf(-0.004 to 2, -0.006 to 2, -0.0 to 1, 22.5 to 0, -22.5 to 0, 0.125 to 2, 1.005 to 2, 1.45 to 1)
        assertEquals(listOf("0.00", "-0.01", "0.0", "23", "-23", "0.13", "1.00", "1.4"), rounded.map { (value, places) -> ColourStyle.fixed(value, places) })
        assertEquals(listOf(0.0, 0.0, 330.0, 5.0, 359.5), listOf(-1e-14, 720.0, -30.0, 1085.0, 359.5).map(ColourStyle::wrapped))
    }

    @Test
    fun followsTheSettings() {
        AppSettings.hexCase.value = "lower"
        AppSettings.hexHash.value = false
        AppSettings.colourPrecision.value = 1
        assertEquals("3b82f6", blue.hexText)
        assertEquals("3b82f6", blue.formatted(ColourFormat.HEX))
        assertEquals("hsl(217.2, 91.2%, 59.8%)", blue.formatted(ColourFormat.HSL))
        // stored and handed-on hexes
        assertEquals("#3B82F6", blue.hex)
    }
}
