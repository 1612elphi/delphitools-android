package com.delphi.delphitools.tools.print

import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.toLinear
import com.delphi.delphitools.tools.images.ArrayPixels
import com.delphi.delphitools.tools.images.DitherAlgorithm
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

class RisoEngineTest {
    private val e = RisoEngine
    private val pair = listOf(Rgb(0.0, 120 / 255.0, 191 / 255.0), Rgb(1.0, 72 / 255.0, 176 / 255.0))

    private fun ints(plane: ByteArray) = IntArray(plane.size) { plane[it].toInt() and 0xFF }
    private fun rgba(argb: IntArray) = IntArray(argb.size * 4) {
        val p = argb[it / 4]
        listOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF, p ushr 24)[it % 4]
    }

    private fun argb(rgba: IntArray) = IntArray(rgba.size / 4) {
        (rgba[it * 4 + 3] shl 24) or (rgba[it * 4] shl 16) or (rgba[it * 4 + 1] shl 8) or rgba[it * 4 + 2]
    }

    private fun hash(data: IntArray) = data.sum() to (data.fold(0) { hash, byte -> hash * 31 + byte }.toLong() and 0xFFFFFFFFL)

    private fun screen(coverage: ByteArray, width: Int, height: Int, layer: RisoLayer, seed: Int = 0) = runBlocking {
        ByteArray(coverage.size).also { e.screen(ArrayPlane(coverage, width, height), ArrayPlane(it, width, height), layer, 300, seed) }
    }

    private fun separate(argb: IntArray, width: Int, paper: Rgb, inks: List<Rgb>, table: FloatArray) = runBlocking {
        val height = argb.size / width
        List(inks.size) { ByteArray(argb.size) }.also { planes ->
            e.separate(ArrayPixels(argb, width, height), table, paper, planes.map { ArrayPlane(it, width, height) })
        }
    }

    private fun composite(plates: List<ByteArray>, width: Int, paper: Rgb, inks: List<Rgb>) = runBlocking {
        val height = plates[0].size / width
        IntArray(plates[0].size).also { e.composite(plates.map { p -> ArrayPlane(p, width, height) }, ArrayPixels(it, width, height), paper, inks) }
    }

    private fun share(plate: ByteArray) = ints(plate).sum() / (255.0 * plate.size)

    @Test
    fun solves() {
        val white = doubleArrayOf(1.0, 1.0, 1.0)
        val black = doubleArrayOf(0.0, 0.0, 0.0)
        for (grey in listOf(0.0, 0.2, 0.5, 0.9, 1.0)) assertEquals(1 - grey, e.solve(DoubleArray(3) { grey }, white, listOf(black))[0], 1e-4)
        val blue = doubleArrayOf(0.0, 0.18, 0.52)
        val pink = doubleArrayOf(1.0, 0.06, 0.43)
        val two = e.solve(DoubleArray(3) { (1 - 0.35 * (1 - blue[it])) * (1 - 0.7 * (1 - pink[it])) }, white, listOf(blue, pink))
        assertEquals(0.35, two[0], 1e-3)
        assertEquals(0.7, two[1], 1e-3)
        val yellow = doubleArrayOf(1.0, 0.8, 0.0)
        assertEquals(1, e.solve(black, white, listOf(yellow))[0].roundToInt())
        assertEquals(0.0, e.solve(white, white, listOf(yellow))[0], 0.0)
        assertEquals(0.0, e.solve(white, doubleArrayOf(0.9, 0.85, 0.7), listOf(black))[0], 0.0)
    }

    @Test
    fun transparencyIsPaper() {
        val table = e.separationTable(Rgb.white, listOf(Rgb.black))
        val four = ints(separate(intArrayOf(-1, 0xFF000000.toInt(), 0xFF808080.toInt(), 0), 4, Rgb.white, listOf(Rgb.black), table)[0])
        val mid = (255 * (1 - toLinear(128 / 255.0))).roundToInt()
        assertEquals(listOf(0, 255, 0), listOf(four[0], four[1], four[3]))
        assertTrue(abs(four[2] - mid) <= 2)
    }

    @Test
    fun curvesAndSpots() {
        assertArrayEquals(IntArray(256) { it }, e.curve(1.0))
        assertEquals(listOf(64, 128, 52, 43), listOf(e.curve(2.0)[128], e.curve(0.5)[64], e.curve(1.7)[100], e.curve(0.4)[3]))
        val spots = e.spotThresholds
        assertEquals(listOf(0.0001220703125f, 0.4534912109375f, 0.9998779296875f, 0.0008544921875f), listOf(spots[0], spots[100], spots[2080], spots[4095]))
    }

    @Test
    fun screens() {
        for (value in listOf(0, 64, 128, 191, 255)) {
            val plate = screen(ByteArray(300 * 300) { value.toByte() }, 300, 300, RisoLayer())
            assertTrue(plate.all { it == 0.toByte() || it == (-1).toByte() })
            assertEquals("halftone $value", value / 255.0, share(plate), 0.03)
        }
        val dithered = screen(ByteArray(200 * 200) { 77 }, 200, 200, RisoLayer(screen = RisoScreen.Dither))
        assertTrue(dithered.all { it == 0.toByte() || it == (-1).toByte() })
        assertEquals(77 / 255.0, share(dithered), 0.01)
        val flat = ByteArray(200 * 200) { 128.toByte() }
        val solid = RisoLayer(screen = RisoScreen.Solid)
        val plain = screen(flat, 200, 200, solid)
        val grain = screen(flat, 200, 200, solid.copy(grain = 0.5))
        assertTrue(plain.all { it == 128.toByte() })
        assertTrue(grain.toSet().size > 20)
        assertEquals(share(plain), share(grain), 0.01)
        assertFalse(grain.contentEquals(screen(flat, 200, 200, solid.copy(grain = 0.5), seed = 1)))
    }

    @Test
    fun overprints() {
        val out = composite(
            listOf(byteArrayOf(0, -1, -1), byteArrayOf(0, 0, -1)), 3, Rgb(1.0, 230 / 255.0, 204 / 255.0), listOf(Rgb(0.0, 120 / 255.0, 191 / 255.0), Rgb.black),
        )
        assertEquals(listOf(255, 230, 204, 255, 0, 108, 152, 255, 0, 0, 0, 255), rgba(out).toList())
    }

    @Test
    fun greyPng() {
        val png = e.greyPng(ArrayPlane(byteArrayOf(0, -1, -128, 64, -56, 10), 3, 2), 600)
        val data = ByteBuffer.wrap(png)
        val chunks = mutableMapOf<String, ByteArray>()
        data.position(8)
        while (data.hasRemaining()) {
            val body = ByteArray(data.getInt())
            val name = ByteArray(4).also(data::get)
            data.get(body)
            data.getInt()
            chunks[String(name)] = body
        }
        assertEquals(listOf("IHDR", "pHYs", "IDAT", "IEND"), chunks.keys.toList())
        assertEquals(listOf(0, 0, 0, 3, 0, 0, 0, 2, 8, 0, 0, 0, 0), chunks.getValue("IHDR").map { it.toInt() })
        assertEquals(23622, ByteBuffer.wrap(chunks.getValue("pHYs")).getInt())
        val rows = InflaterInputStream(chunks.getValue("IDAT").inputStream()).readBytes()
        assertEquals(listOf(0, 255, 0, 127, 0, 191, 55, 245), ints(rows).toList())
    }

    @Test
    fun namesAndOrder() {
        assertEquals("1-fluorescent-pink.png", e.plateName(0, "Fluorescent Pink"))
        assertEquals("3-3a7bd5.png", e.plateName(2, "#3A7BD5"))
        assertEquals("4-ink.png", e.plateName(3, "!!"))
        val list = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), e.moved(list, 0, 2))
        assertEquals(listOf("a", "d", "b", "c"), e.moved(list, 3, 1))
        assertEquals(list, e.moved(list, 1, 1))
        for ((from, to) in listOf(0 to 2, 3 to 1, 2 to 2)) {
            val next = e.moved(list, from, to)
            assertEquals(list, list.indices.map { next[e.movedIndex(it, from, to)] })
        }
        val order = e.byHue(
            listOf("black" to "#000000", "blue" to "#0078BF", "white" to "#FFFFFF", "pink" to "#FF48B0", "red" to "#FF665E", "grey" to "#88898A", "yellow" to "#FFE800")
                .map { (name, hex) -> RisoInk(name, hex) },
        )
        assertEquals(listOf("red", "yellow", "blue", "pink", "white", "grey", "black"), order.map { it.name })
        assertEquals(79, e.inks.size)
        assertEquals(listOf("Red", "Crimson", "Pumpkin", "Brown", "Orange", "Paprika"), e.inksByHue.take(6).map { it.name })
        assertEquals(listOf("Light Gray", "Charcoal", "Slate", "Black"), e.inksByHue.takeLast(4).map { it.name })
    }

    @Test
    fun shrinks() {
        val plane = ArrayPlane(byteArrayOf(0, 10, 30, -1, 0, 50, 70, -1), 4, 2)
        assertEquals(listOf(40), ints(e.shrinkSquare(plane, 1)).toList())
        assertEquals(listOf(10, 10, 30, 30, 10, 10, 30, 30, 50, 50, 70, 70, 50, 50, 70, 70), ints(e.shrinkSquare(plane, 4)).toList())
    }

    /** Hashes of the web's `separate.ts` run under node: the default inks over a 24 x 16 gradient. */
    @Test
    fun webValues() {
        val table = e.separationTable(Rgb.white, pair)
        for ((point, d0, d1) in listOf(
            Triple(listOf(16, 8, 24), 0.793403, 0.580009), Triple(listOf(32, 0, 16), 0.047022, 1.0), Triple(listOf(5, 30, 12), 0.798239, 0.030059),
        )) {
            val at = ((point[0] * e.GRID + point[1]) * e.GRID + point[2]) * 2
            assertEquals(d0, table[at].toDouble(), 1e-6)
            assertEquals(d1, table[at + 1].toDouble(), 1e-6)
        }
        val gradient = argb(IntArray(24 * 16 * 4) { (it * 37 + (it shr 2) * 11) % 256 })
        val planes = separate(gradient, 24, Rgb.white, pair, table)
        assertEquals(listOf(45250 to 3_036_874_352L, 27432 to 2_663_090_800L), planes.map { hash(ints(it)) })
        val halftone = screen(planes[0], 24, 16, RisoLayer(lpi = 30.0))
        val dither = screen(planes[1], 24, 16, RisoLayer(gamma = 1.5, screen = RisoScreen.Dither, algorithm = DitherAlgorithm.Atkinson), seed = 1)
        val grain = screen(planes[0], 24, 16, RisoLayer(gamma = 0.7, screen = RisoScreen.Solid, grain = 0.3), seed = 1)
        assertEquals(45390 to 1_094_130_696L, hash(ints(halftone)))
        assertEquals(14280 to 2_019_397_022L, hash(ints(dither)))
        assertEquals(52110 to 1_153_168_144L, hash(ints(grain)))
        assertEquals(8_994_105 to 2_640_905_871L, hash(ints(screen(ByteArray(300 * 300) { 100 }, 300, 300, RisoLayer(angle = 45.0)))))
        val print = composite(listOf(halftone, dither), 24, Rgb(1.0, 244 / 255.0, 224 / 255.0), pair)
        assertEquals(283_803 to 701_380_497L, hash(rgba(print)))
    }
}
