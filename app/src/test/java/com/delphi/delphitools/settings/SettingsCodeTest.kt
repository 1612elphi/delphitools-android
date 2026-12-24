package com.delphi.delphitools.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsCodeTest {
    private val json = """{"v":1,"values":{"home.greatestHits":false,"output.imageQuality":80}}"""

    /** The code's modules at [scale] px each with a quiet zone of four, as dark flags. */
    private fun picture(json: String, scale: Int): Pair<Int, (Int, Int) -> Boolean> {
        val modules = SettingsCode.modules(json)!!
        val side = (modules.size + 8) * scale
        return side to { x, y -> modules.getOrNull(y / scale - 4)?.getOrNull(x / scale - 4) == true }
    }

    @Test
    fun aPictureOfTheCodeReadsBack() {
        for (scale in listOf(1, 3, 8)) {
            val (side, dark) = picture(json, scale)
            val pixels = IntArray(side * side) { if (dark(it % side, it / side)) 0xFF000000.toInt() else -1 }
            assertEquals(json, SettingsCode.inPicture(pixels, side, side))
        }
    }

    @Test
    fun aSidewaysFrameWithPaddedRowsReadsBack() {
        val (side, dark) = picture(json, 4)
        val stride = side + 24
        // last row lacks padding
        val luma = ByteArray(stride * (side - 1) + side) { index ->
            val x = index % stride
            val y = index / stride
            if (x < side && dark(y, side - 1 - x)) 20 else 230.toByte()
        }
        assertEquals(json, SettingsCode.inFrame(luma, stride, side, side))
    }

    @Test
    fun otherPicturesAndLongPayloadsAreNull() {
        assertNull(SettingsCode.inPicture(IntArray(100 * 100) { -1 }, 100, 100))
        val random = java.util.Random(1)
        assertNull(SettingsCode.modules(String(CharArray(20_000) { (' '.code + random.nextInt(90)).toChar() })))
    }

    @Test
    fun belowTheRangeIsAutomatic() {
        assertNull(sliderValue(0f, 5..100))
        assertEquals(5, sliderValue(5f, 5..100))
        assertNull(sliderValue(-1f, 0..6))
        assertEquals(0, sliderValue(0f, 0..6))
    }

    @Test
    fun aDraggedRowStaysInItsList() {
        assertEquals(0, dragSteps(20f, 53f, 2, 10))
        assertEquals(1, dragSteps(30f, 53f, 2, 10))
        assertEquals(-2, dragSteps(-900f, 53f, 2, 10))
        assertEquals(8, dragSteps(900f, 53f, 2, 10))
        assertEquals(0, dragSteps(900f, 0f, 2, 10))
    }
}
