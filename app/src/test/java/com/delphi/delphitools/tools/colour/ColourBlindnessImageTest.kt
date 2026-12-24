package com.delphi.delphitools.tools.colour

import com.delphi.delphitools.colour.ColourBlindness
import com.delphi.delphitools.colour.hex
import com.delphi.delphitools.colour.parseHex
import com.delphi.delphitools.colour.simulate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ColourBlindnessImageTest {
    private fun seen(code: String, type: ColourBlindness) = parseHex(code)!!.simulate(type).hex

    @Test
    fun matchesTheWeb() {
        // web colour-vision-test.ts
        assertEquals("#2E7D32", seen("2E7D32", ColourBlindness.Normal))
        assertEquals("#6E6E6E", seen("2E7D32", ColourBlindness.Achromatopsia))
        assertEquals("#6D5F00", seen("FF0000", ColourBlindness.Protanopia))
        assertEquals(8, ColourBlindness.entries.size)
    }

    @Test
    fun greysStay() {
        for (type in ColourBlindness.entries) {
            for (level in 0..255 step 17) {
                val grey = "%02X%02X%02X".format(level, level, level)
                assertEquals(type.name, "#$grey", seen(grey, type))
            }
        }
    }

    @Test
    fun pixelsKeepAlpha() {
        val out = ColourBlindnessImage.simulate(intArrayOf(0x80FF0000.toInt(), 0), ColourBlindness.Protanopia)
        assertArrayEquals(intArrayOf(0x806D5F00.toInt(), 0), out)
    }
}
