package com.delphi.delphitools.tools.images

import com.delphi.delphitools.tools.ZipArchive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RGBA bytes packed as straight ARGB. */
internal fun packed(rgba: IntArray) = IntArray(rgba.size / 4) {
    (rgba[it * 4 + 3] shl 24) or (rgba[it * 4] shl 16) or (rgba[it * 4 + 1] shl 8) or rgba[it * 4 + 2]
}

internal fun unpacked(argb: IntArray) = IntArray(argb.size * 4) {
    val p = argb[it / 4]
    when (it % 4) {
        0 -> p shr 16 and 0xFF
        1 -> p shr 8 and 0xFF
        2 -> p and 0xFF
        else -> p ushr 24
    }
}

/** The sum, and the web check's running hash. */
internal fun hashed(bytes: IntArray): Pair<Int, Long> =
    bytes.sum() to (bytes.fold(0) { hash, byte -> hash * 31 + byte }.toLong() and 0xFFFFFFFFL)

class DitherEngineTest {
    private fun dithered(rgba: IntArray, width: Int, height: Int, options: DitherOptions): IntArray = runBlocking {
        val pixels = ArrayPixels(packed(rgba), width, height)
        DitherEngine.dither(pixels, pixels, options)
        unpacked(pixels.data)
    }

    @Test
    fun matrix() {
        assertArrayEquals(intArrayOf(0, 2), DitherEngine.bayerMatrix(2)[0])
        assertArrayEquals(intArrayOf(3, 1), DitherEngine.bayerMatrix(2)[1])
        assertEquals((0 until 16).toList(), DitherEngine.bayerMatrix(4).flatMap { it.toList() }.sorted())
    }

    /** Expected values from the web's `lib/dither.ts` run under node. */
    @Test
    fun webValues() {
        val expected = mapOf(
            DitherAlgorithm.FloydSteinberg to Triple(2052, 59107, 1_231_633_019L), DitherAlgorithm.Atkinson to Triple(2048, 59621, 4_154_267_381L),
            DitherAlgorithm.Jarvis to Triple(2055, 59619, 2_069_896_195L), DitherAlgorithm.Stucki to Triple(2053, 59619, 2_069_896_195L),
            DitherAlgorithm.Burkes to Triple(2053, 59871, 914_871_807L), DitherAlgorithm.Sierra to Triple(2056, 59623, 2_325_129_087L),
            DitherAlgorithm.SierraLite to Triple(2052, 59491, 3_093_436_411L), DitherAlgorithm.Bayer2 to Triple(2048, 58961, 802_652_853L),
            DitherAlgorithm.Bayer4 to Triple(2048, 59977, 3_636_883_901L), DitherAlgorithm.Bayer8 to Triple(2048, 58953, 1_800_367_549L),
        )
        for (algorithm in DitherAlgorithm.entries) {
            val flat = dithered(IntArray(64 * 64 * 4) { if (it % 4 == 3) 200 else 128 }, 64, 64, DitherOptions(algorithm))
            val (white, sum, hash) = expected.getValue(algorithm)
            assertTrue("$algorithm two levels", flat.indices.all { if (it % 4 == 3) flat[it] == 200 else flat[it] == 0 || flat[it] == 255 })
            assertEquals("$algorithm white", white, (flat.indices step 4).count { flat[it] == 255 })
            // three levels, odd size, cells
            val gradient = IntArray(13 * 9 * 4) { (it * 37 + (it shr 2) * 11) % 256 }
            assertEquals("$algorithm gradient", sum to hash, hashed(dithered(gradient, 13, 9, DitherOptions(algorithm, colour = true, levels = 3, scale = 2))))
        }
        val cells = dithered(IntArray(8 * 8 * 4) { it * 37 % 256 }, 8, 8, DitherOptions(DitherAlgorithm.Bayer4, colour = true, levels = 4, scale = 4))
        assertEquals(31376 to 2_428_612_528L, hashed(cells))
        assertEquals(listOf(85, 85, 85, 111, 85, 85, 85, 3), cells.take(8))
    }

    @Test
    fun bandsJoin() {
        // more rows than one band
        val rgba = IntArray(50 * 200 * 4) { if (it % 4 == 3) 255 else it * 31 % 256 }
        val out = dithered(rgba, 50, 200, DitherOptions(levels = 3))
        assertTrue(out.indices.all { if (it % 4 == 3) out[it] == 255 else out[it] in setOf(0, 128, 255) })
        val mean = (out.indices.filter { it % 4 == 0 }.sumOf { out[it] }) / (50.0 * 200)
        val source = (0 until 50 * 200).sumOf { 0.2126 * rgba[it * 4] + 0.7152 * rgba[it * 4 + 1] + 0.0722 * rgba[it * 4 + 2] } / (50 * 200)
        assertEquals(source, mean, 1.5)
    }

    @Test
    fun sweep() {
        assertTrue((0 until 8).all { column -> (0 until 8).none { sweepTurned(column, it, 8, 0.0) } })
        assertTrue((0 until 8).all { column -> (0 until 8).all { sweepTurned(column, it, 8, 1.0) } })
        assertTrue(sweepTurned(0, 0, 8, 0.1))
        assertFalse(sweepTurned(0, 7, 8, 0.1))
    }

    @Test
    fun zipNames() {
        assertEquals("a (3).png", ZipArchive.uniqueName("a.png", setOf("a.png", "a (2).png")))
        assertEquals("readme (2)", ZipArchive.uniqueName("readme", setOf("readme")))
        assertEquals("etc/passwd", ZipArchive.safePath("../../etc/passwd"))
        assertEquals("a/b/c.png", ZipArchive.safePath("a\\b//./c.png"))
        assertEquals("file", ZipArchive.safePath(".."))
        val out = ByteArrayOutputStream()
        ZipArchive(out).use { zip ->
            zip.entry("a.txt", byteArrayOf(1, 2))
            zip.entry("./a.txt", byteArrayOf(3))
        }
        val read = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name to zip.readBytes().toList() }.toList()
        }
        assertEquals(listOf("a.txt" to listOf<Byte>(1, 2), "a (2).txt" to listOf<Byte>(3)), read)
    }
}
