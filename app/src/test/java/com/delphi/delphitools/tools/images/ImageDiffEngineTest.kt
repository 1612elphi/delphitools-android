package com.delphi.delphitools.tools.images

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val BLUE = 0xFF3366CC.toInt()
private const val RED = 0xFFFF0000.toInt()

class ImageDiffEngineTest {
    private val e = ImageDiffEngine

    private fun solid(width: Int, height: Int, argb: Int, block: DiffRect? = null, ink: Int = RED) = ArrayPixels(
        IntArray(width * height) {
            val inside = block != null && it % width in block.x until block.x + block.width && it / width in block.y until block.y + block.height
            if (inside) ink else argb
        },
        width, height,
    )

    private fun compare(a: ArrayPixels, b: ArrayPixels, threshold: Int, align: DiffAlign = DiffAlign.TopLeft, out: ArrayPixels? = null) = runBlocking {
        e.diff(a, b, e.frame(a.width, a.height, b.width, b.height, align), threshold, out)
    }

    @Test
    fun changedRectangle() {
        val a = solid(20, 10, 0xFF0000FF.toInt())
        val b = solid(20, 10, 0xFF0000FF.toInt(), DiffRect(3, 2, 5, 4), 0xFFC800FF.toInt())
        val out = ArrayPixels(IntArray(200), 20, 10)
        val stats = compare(a, b, 10, out = out)
        assertEquals(DiffStats(20, 200, 200, DiffRect(3, 2, 5, 4)), stats)
        assertEquals("10%", e.share(stats))
        assertEquals(0xFFFF2F00.toInt(), out.data[2 * 20 + 3])
        assertEquals(85, out.data[0] ushr 24)
    }

    @Test
    fun thresholdIsExclusiveAndAlphaCounts() {
        val pair = ArrayPixels(packed(intArrayOf(10, 10, 10, 255, 10, 10, 10, 255)), 2, 1)
        val other = ArrayPixels(packed(intArrayOf(20, 10, 10, 255, 10, 10, 10, 0)), 2, 1)
        assertEquals(1, compare(pair, other, 10).changed)
        assertEquals(2, compare(pair, other, 9).changed)
        assertNull(compare(pair, other, 255).box)
        val quiet = compare(solid(4, 4, 0x04010203), solid(4, 4, 0x04010203), 0)
        assertEquals(DiffStats(0, 16, 0, null), quiet)
        assertEquals("0%", e.share(quiet))
    }

    @Test
    fun shares() {
        assertEquals("<0.01%", e.share(DiffStats(1, 1_000_000, 1, null)))
        assertEquals("0.13%", e.share(DiffStats(1, 800, 1, null)))
        assertEquals("12.5%", e.share(DiffStats(1, 8, 1, null)))
    }

    @Test
    fun frames() {
        assertEquals(DiffFrame(100, 80, DiffRect(0, 0, 100, 50), DiffRect(0, 0, 41, 80)), e.frame(100, 50, 41, 80, DiffAlign.TopLeft))
        assertEquals(DiffFrame(100, 80, DiffRect(0, 15, 100, 50), DiffRect(29, 0, 41, 80)), e.frame(100, 50, 41, 80, DiffAlign.Centre))
        assertEquals(DiffFrame(100, 50, DiffRect(0, 0, 100, 50), DiffRect(0, 0, 100, 50)), e.frame(100, 50, 41, 80, DiffAlign.Scale))
        assertTrue(e.stacks(200, 100) && e.stacks(100, 100))
        assertFalse(e.stacks(100, 200))
        assertEquals(1.0, e.sideAspect(200, 100), 0.0)
        assertEquals(1.0, e.sideAspect(100, 200), 0.0)
        assertEquals(1.5, e.sideAspect(300, 100), 0.0)
    }

    @Test
    fun webFixtures() {
        val blue = solid(200, 100, BLUE)
        val blocked = solid(200, 100, BLUE, DiffRect(40, 30, 50, 20))
        val small = solid(100, 50, BLUE)
        val known = compare(blue, blocked, 10)
        assertEquals(1000, known.changed)
        assertEquals("5%", e.share(known))
        assertEquals(DiffRect(40, 30, 50, 20), known.box)
        assertEquals(0, compare(blue, blocked, 254).changed)
        val uncovered = compare(blue, small, 10)
        assertEquals(15000, uncovered.changed)
        assertEquals("75%", e.share(uncovered))
        assertEquals(DiffRect(0, 0, 200, 100), uncovered.box)
        assertEquals(15000, compare(blue, small, 10, DiffAlign.Centre).changed)
    }
}
