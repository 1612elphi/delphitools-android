package com.delphi.delphitools.tools.images

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.FloatBuffer

class BackgroundRemoveEngineTest {
    @Test
    fun planesAreRedGreenBlueCentredOnZero() {
        val planes = BackgroundRemoveEngine.planes(intArrayOf(0xffff0000.toInt(), 0xff0000ff.toInt()))
        assertArrayEquals(floatArrayOf(0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f), planes, 1e-6f)
    }

    @Test
    fun matteBecomesAlphaAndShare() {
        val (pixels, share) = BackgroundRemoveEngine.alpha(FloatBuffer.wrap(floatArrayOf(0f, 1f, 1.5f, -1f)))
        assertArrayEquals(intArrayOf(0, 0xff shl 24, 0xff shl 24, 0), pixels)
        assertEquals(0.5f, share, 1e-6f)
    }

    @Test
    fun matteSplitsIntoSubjectsBySize() {
        val side = 40
        fun matte(value: (x: Int, y: Int) -> Int) = IntArray(side * side) { value(it % side, it / side) shl 24 }
        val alpha = matte { x, y ->
            when {
                x in 2..11 && y in 2..11 -> 255
                x == 12 && y in 2..11 -> 60
                x in 20..37 && y in 10..37 -> 255
                x == 14 && y == 5 -> 255
                else -> 0
            }
        }
        val subjects = BackgroundRemoveEngine.subjects(alpha, side)
        assertEquals(2, subjects.count)
        assertEquals(2, subjects.at(5 / 40f, 5 / 40f))
        assertEquals(2, subjects.at(12 / 40f, 5 / 40f))
        assertEquals(2, subjects.at(14 / 40f, 5 / 40f))
        assertEquals(1, subjects.at(30 / 40f, 30 / 40f))
        assertEquals(null, subjects.at(0f, 0f))
        assertEquals(null, subjects.at(1.1f, 0f))
        val (large, share) = BackgroundRemoveEngine.keeping(alpha, subjects, setOf(1))
        assertEquals(0, large[5 * side + 5])
        assertEquals(255, large[30 * side + 30] ushr 24)
        assertEquals(18 * 28 / 1600f, share, 1e-6f)
        assertArrayEquals(alpha, BackgroundRemoveEngine.keeping(alpha, subjects, setOf(1, 2)).first)
        assertEquals(0, BackgroundRemoveEngine.subjects(matte { _, _ -> 40 }, side).count)
        assertEquals(1, BackgroundRemoveEngine.subjects(matte { x, y -> if (x == 3 && y == 3) 255 else 0 }, side).count)
    }
}
