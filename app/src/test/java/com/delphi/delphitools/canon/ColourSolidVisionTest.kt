package com.delphi.delphitools.canon

import com.delphi.delphitools.colour.ColourBlindness
import com.delphi.delphitools.colour.hex
import com.delphi.delphitools.colour.parseHex
import com.delphi.delphitools.colour.simulate
import org.junit.Assert.assertEquals
import org.junit.Test

class ColourSolidVisionTest {
    @Test
    fun drawsWhatTheSimulationReturns() {
        val red = parseHex("FF0000")!!
        assertEquals("#6D5F00", CanonColourSolidState.seen(red, ColourBlindness.Protanopia.matrix).hex)
        val blue = parseHex("3B82F6")!!
        for (type in ColourBlindness.entries) assertEquals(type.name, blue.simulate(type).hex, CanonColourSolidState.seen(blue, type.matrix).hex)
    }
}
