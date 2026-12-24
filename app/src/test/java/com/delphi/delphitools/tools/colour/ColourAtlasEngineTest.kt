package com.delphi.delphitools.tools.colour

import com.delphi.delphitools.colour.ColourBlindness
import com.delphi.delphitools.colour.ColourStyle
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.hex
import com.delphi.delphitools.colour.hsb
import com.delphi.delphitools.colour.luminance
import com.delphi.delphitools.colour.parseHex
import com.delphi.delphitools.colour.simulate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColourAtlasEngineTest {
    private val blue = parseHex("3B82F6")!!

    @Test
    fun selfCheck() {
        assertArrayEquals(intArrayOf(235, 128, 128), ColourAtlasEngine.ycbcr(Rgb.white))
        assertEquals(1.0, Rgb.white.luminance, 1e-9)

        val rows = ColourAtlasEngine.notations(blue)
        assertEquals(10, rows.size)
        assertEquals("#3B82F6", rows[0].value)
        assertEquals("rgb(59, 130, 246)", rows[1].value)
        assertEquals(96.47, blue.hsb()[2] * 100, 0.05)

        assertTrue(ColourAtlasEngine.maxChroma(1.0, 264.0) < 0.001)
        assertTrue(ColourAtlasEngine.maxChroma(0.64, 264.0) > 0.1)

        assertEquals(9, ColourAtlasEngine.scale(blue, 1.0).size)
        assertEquals(2, ColourAtlasEngine.harmony(blue, listOf(0.0, 180.0)).size)
    }

    @Test
    fun harmonyAndScale() {
        val (base, complement) = ColourAtlasEngine.harmony(Rgb(1.0, 0.0, 0.0), listOf(0.0, 180.0))
        assertEquals("#FF0000", base.hex)
        assertEquals("#00FFFF", complement.hex)
        assertEquals("#555555", ColourAtlasEngine.scale(Rgb.black, 1.0, steps = 2)[1].hex)
        assertEquals("oklch(0.6231 0.1880 259.8)", ColourAtlasEngine.notations(blue)[7].value)
    }

    @Test
    fun notationsMatchTheWeb() {
        // web format-prefs-test.ts
        val pinned = mapOf(
            "000000" to listOf("#000000", "rgb(0, 0, 0)", "rgb(0.0000, 0.0000, 0.0000)", "hsl(0.0, 0.0%, 0.0%)", "hsv(0.0, 0.0%, 0.0%)",
                "lab(0.00 0.00 0.00)", "oklab(0.0000 0.0000 0.0000)", "oklch(0.0000 0.0000 0.0)", "ycbcr(16, 128, 128)"),
            "3B82F6" to listOf("#3B82F6", "rgb(59, 130, 246)", "rgb(0.2314, 0.5098, 0.9647)", "hsl(217.2, 91.2%, 59.8%)", "hsv(217.2, 76.0%, 96.5%)",
                "lab(55.63 17.54 -64.42)", "oklab(0.6231 -0.0332 -0.1851)", "oklch(0.6231 0.1880 259.8)", "ycbcr(121, 189, 89)"),
            "7F7F80" to listOf("#7F7F80", "rgb(127, 127, 128)", "rgb(0.4980, 0.4980, 0.5020)", "hsl(240.0, 0.4%, 50.0%)", "hsv(240.0, 0.8%, 50.2%)",
                "lab(53.22 0.20 -0.54)", "oklab(0.5968 0.0004 -0.0014)", "oklch(0.5968 0.0015 286.4)", "ycbcr(125, 128, 128)"),
        )
        for ((code, lines) in pinned) assertEquals(lines, ColourAtlasEngine.notations(parseHex(code)!!).map { it.value }.take(9))
        val whole = ColourAtlasEngine.notations(parseHex("FF0001")!!, ColourStyle("lower", hexHash = false, precision = 0)).map { it.value }
        assertEquals("ff0001", whole[0])
        assertEquals(listOf("rgb(1, 0, 0)", "hsl(0, 100%, 50%)", "hsv(0, 100%, 100%)"), whole.subList(2, 5))
    }

    @Test
    fun visionMatrices() {
        val grey = Rgb(0.4, 0.4, 0.4)
        for (type in ColourBlindness.entries) assertEquals(type.name, grey.hex, grey.simulate(type).hex)
        assertEquals("#7F7F7F", Rgb(1.0, 0.0, 0.0).simulate(ColourBlindness.Achromatopsia).hex)
    }
}
