package com.delphi.delphitools.tools.audiovideo

import com.delphi.delphitools.tools.audiovideo.VideoToneMap.Transfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoToneMapTest {
    private fun grey(value: Double) = doubleArrayOf(value, value, value)
    private fun nits(value: Double, transfer: Transfer) = VideoToneMap.nits(grey(value), transfer)[1]
    private fun sdr(value: Double, transfer: Transfer) = VideoToneMap.sdr(grey(value), transfer)

    @Test
    fun displayLight() {
        for (transfer in Transfer.entries) assertEquals(0.0, nits(0.0, transfer), 1e-6)
        // bt.2408 reference white
        assertEquals(203.0, nits(0.75, Transfer.Hlg), 0.5)
        assertEquals(203.0, nits(0.5807, Transfer.Pq), 0.5)
        assertEquals(1000.0, nits(1.0, Transfer.Hlg), 0.5)
        assertEquals(1000.0, nits(0.7518, Transfer.Pq), 1.0)
        assertEquals(10_000.0, nits(1.0, Transfer.Pq), 0.5)
        assertEquals(nits(0.4999999, Transfer.Hlg), nits(0.5000001, Transfer.Hlg), 0.01)
    }

    @Test
    fun knownPoints() {
        for (transfer in Transfer.entries) {
            sdr(0.0, transfer).forEach { assertEquals(0.0, it, 1e-6) }
            sdr(1.0, transfer).forEach { assertEquals(1.0, it, 0.001) }
        }
        sdr(0.75, Transfer.Hlg).forEach { assertEquals(0.868, it, 0.002) }
        sdr(0.5807, Transfer.Pq).forEach { assertEquals(0.868, it, 0.002) }
        sdr(0.7518, Transfer.Pq).forEach { assertEquals(1.0, it, 0.001) }
    }

    @Test
    fun brighterStaysBrighter() {
        for (transfer in Transfer.entries) {
            val ramp = (0..100).map { sdr(it / 100.0, transfer)[1] }
            assertTrue(ramp.zipWithNext().all { (a, b) -> b >= a - 1e-9 })
        }
    }

    @Test
    fun coloursStayInRangeAndKeepTheirOrder() {
        val steps = listOf(0.0, 0.25, 0.5, 0.75, 1.0)
        for (transfer in Transfer.entries) for (r in steps) for (g in steps) for (b in steps) {
            assertTrue(VideoToneMap.sdr(doubleArrayOf(r, g, b), transfer).all { it in 0.0..1.0001 })
        }
        val (r, g, b) = VideoToneMap.sdr(doubleArrayOf(0.7, 0.5, 0.3), Transfer.Hlg)
        assertTrue(r > g && g > b)
    }

    @Test
    fun shaderNumbersAreGlslFloats() {
        for (transfer in Transfer.entries) {
            val shader = VideoToneMap.shader(transfer)
            assertTrue("vec3 toSdr(vec3 signal)" in shader)
            // glsl converts no integers
            assertFalse(Regex("""(?<![\w.])\d+(?![\w.])""").containsMatchIn(shader))
            assertFalse(Regex("""\dE-?\d""").containsMatchIn(shader))
        }
    }
}
