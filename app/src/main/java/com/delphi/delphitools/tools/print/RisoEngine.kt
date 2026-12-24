package com.delphi.delphitools.tools.print

import android.graphics.Bitmap
import com.delphi.delphitools.colour.Rgb
import com.delphi.delphitools.colour.parseHex
import com.delphi.delphitools.tools.images.DitherAlgorithm
import com.delphi.delphitools.tools.images.DitherEngine
import com.delphi.delphitools.tools.images.PixelRows
import com.delphi.delphitools.tools.images.rowBands
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class RisoInk(val name: String, val hex: String) {
    val colour: Rgb get() = parseHex(hex) ?: Rgb.black
}

enum class RisoScreen(val label: String) { Solid("Solid"), Halftone("Halftone"), Dither("Dither") }

data class RisoLayer(
    val gamma: Double = 1.0,
    val screen: RisoScreen = RisoScreen.Halftone,
    val angle: Double = 15.0,
    val lpi: Double = 60.0,
    val algorithm: DitherAlgorithm = DitherAlgorithm.FloydSteinberg,
    val grain: Double = 0.0,
)

/** One byte per pixel, read and written in whole rows; different rows from different threads. */
interface PlaneRows {
    val width: Int
    val height: Int
    fun read(top: Int, rows: Int, into: ByteArray)
    fun write(top: Int, rows: Int, from: ByteArray)
}

class ArrayPlane(val data: ByteArray, override val width: Int, override val height: Int) : PlaneRows {
    override fun read(top: Int, rows: Int, into: ByteArray) {
        data.copyInto(into, 0, top * width, (top + rows) * width)
    }

    override fun write(top: Int, rows: Int, from: ByteArray) {
        from.copyInto(data, top * width, 0, rows * width)
    }
}

/** A plane in an alpha-only bitmap: its bytes are outside the Java heap, which four full-size planes would fill. */
class BitmapPlane(val bitmap: Bitmap) : PlaneRows {
    constructor(width: Int, height: Int) : this(Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8).apply { setHasMipMap(true) })

    override val width = bitmap.width
    override val height = bitmap.height

    override fun read(top: Int, rows: Int, into: ByteArray) {
        val argb = scratch(rows)
        bitmap.getPixels(argb, 0, width, 0, top, width, rows)
        for (i in 0 until rows * width) into[i] = (argb[i] ushr 24).toByte()
    }

    override fun write(top: Int, rows: Int, from: ByteArray) {
        val argb = scratch(rows)
        for (i in 0 until rows * width) argb[i] = from[i].toInt() shl 24
        bitmap.setPixels(argb, 0, width, 0, top, width, rows)
    }

    private fun scratch(rows: Int): IntArray =
        buffer.get()?.takeIf { it.size >= rows * width } ?: IntArray(rows * width).also(buffer::set)

    private companion object {
        val buffer = ThreadLocal<IntArray>()
    }
}

data class RisoJob(val inks: List<Rgb>, val paper: Rgb, val layers: List<RisoLayer>, val dpi: Int)

/**
 * dt-ios RisoEngine, the web's `riso-separator/inks.ts` and `separate.ts`: spot ink coverages solved per pixel through
 * a lattice over the sRGB cube, each plate screened (solid, halftone or dither), and the plates multiplied back over
 * the paper.
 */
object RisoEngine {
    // screen values: community riso-colors list
    val inks: List<RisoInk> = listOf(
        "Black" to "#000000", "Burgundy" to "#914E72", "Blue" to "#0078BF", "Green" to "#00A95C",
        "Medium Blue" to "#3255A4", "Bright Red" to "#F15060", "Risofederal Blue" to "#3D5588", "Purple" to "#765BA7",
        "Teal" to "#00838A", "Flat Gold" to "#BB8B41", "Hunter Green" to "#407060", "Red" to "#FF665E",
        "Brown" to "#925F52", "Yellow" to "#FFE800", "Marine Red" to "#D2515E", "Orange" to "#FF6C2F",
        "Fluorescent Pink" to "#FF48B0", "Light Gray" to "#88898A", "Metallic Gold" to "#AC936E", "Crimson" to "#E45D50",
        "Fluorescent Orange" to "#FF7477", "Cornflower" to "#62A8E5", "Sky Blue" to "#4982CF", "Sea Blue" to "#0074A2",
        "Lake" to "#235BA8", "Indigo" to "#484D7A", "Midnight" to "#435060", "Mist" to "#D5E4C0",
        "Granite" to "#A5AAA8", "Charcoal" to "#70747C", "Smoky Teal" to "#5F8289", "Steel" to "#375E77",
        "Slate" to "#5E695E", "Turquoise" to "#00AA93", "Emerald" to "#19975D", "Grass" to "#397E58",
        "Forest" to "#516E5A", "Spruce" to "#4A635D", "Moss" to "#68724D", "Sea Foam" to "#62C2B1",
        "Kelly Green" to "#67B346", "Light Teal" to "#009DA5", "Ivy" to "#169B62", "Pine" to "#237E74",
        "Lagoon" to "#2F6165", "Violet" to "#9D7AD2", "Orchid" to "#AA60BF", "Plum" to "#845991",
        "Raisin" to "#775D7A", "Grape" to "#6C5D80", "Scarlet" to "#F65058", "Tomato" to "#D2515E",
        "Cranberry" to "#D1517A", "Maroon" to "#9E4C6E", "Raspberry Red" to "#D1517A", "Brick" to "#A75154",
        "Light Lime" to "#E3ED55", "Sunflower" to "#FFB511", "Melon" to "#FFAE3B", "Apricot" to "#F6A04D",
        "Paprika" to "#EE7F4B", "Pumpkin" to "#FF6F4C", "Bright Olive Green" to "#B49F29", "Bright Gold" to "#BA8032",
        "Copper" to "#BD6439", "Mahogany" to "#8E595A", "Bisque" to "#F2CDCF", "Bubble Gum" to "#F984CA",
        "Light Mauve" to "#E6B5C9", "Dark Mauve" to "#BD8CA6", "Wine" to "#914E72", "Gray" to "#928D88",
        "Coral" to "#FF8E91", "White" to "#FFFFFF", "Aqua" to "#5EC8E5", "Mint" to "#82D8D5",
        "Fluorescent Yellow" to "#FFE916", "Fluorescent Red" to "#FF4C65", "Fluorescent Green" to "#44D62C",
    ).map { (name, hex) -> RisoInk(name, hex) }

    val inksByHue by lazy { byHue(inks) }

    fun ink(name: String): RisoInk? = inks.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Hue from red round to violet, then the near greys from light to dark. */
    fun byHue(list: List<RisoInk>): List<RisoInk> = list.sortedBy { ink ->
        val (r, g, b) = ink.colour
        val top = max(r, max(g, b))
        val chroma = top - min(r, min(g, b))
        when {
            chroma < 0.08 -> 2 - (r + g + b) / 3
            top == r -> ((g - b) / chroma + 6) % 6 / 6
            top == g -> ((b - r) / chroma + 2) / 6
            else -> ((r - g) / chroma + 4) / 6
        }
    }

    const val MAX_INKS = 4

    /** Halftone angles, by the ink's place. */
    val angles = listOf(15.0, 75.0, 45.0, 0.0)

    /** Steps per axis of the separation lattice over the sRGB cube. */
    const val GRID = 33

    /** Thumbnail and dither preview side. */
    const val TILE = 96

    // javascript Math.round, nonnegative values
    private fun jsRound(v: Double) = (v + 0.5).toInt()
    private fun clamp01(v: Double) = if (v < 0) 0.0 else if (v > 1) 1.0 else v

    fun toLinear(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    private fun toEncoded(v: Double) = if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - 0.055
    private fun linear(c: Rgb) = doubleArrayOf(toLinear(c.r), toLinear(c.g), toLinear(c.b))

    private const val ENCODE_STEPS = 65535
    private val encoded8 by lazy { ByteArray(ENCODE_STEPS + 1) { jsRound(clamp01(toEncoded(it.toDouble() / ENCODE_STEPS)) * 255).toByte() } }

    /**
     * Ink coverages, 0 to 1, whose overprint on [paper] comes closest to [target]; every colour linear. An ink at
     * coverage d passes 1 - d (1 - ink) of the light, so the print is multilinear in the coverages and each one has a
     * closed-form best value with the others held: cyclic coordinate descent, clamped to the box. [d] is the start and
     * takes the result.
     */
    fun solve(target: DoubleArray, paper: DoubleArray, inks: List<DoubleArray>, d: DoubleArray = DoubleArray(inks.size)): DoubleArray {
        val count = inks.size
        for (pass in 0 until 200) {
            var moved = 0.0
            for (k in 0 until count) {
                var num = 0.0
                var den = 0.0
                for (c in 0 until 3) {
                    var rest = paper[c]
                    for (j in 0 until count) if (j != k) rest *= 1 - d[j] * (1 - inks[j][c])
                    val pull = rest * (1 - inks[k][c])
                    num += pull * (rest - target[c])
                    den += pull * pull
                }
                val next = if (den > 1e-12) clamp01(num / den) else 0.0
                moved = max(moved, abs(next - d[k]))
                d[k] = next
            }
            if (moved < 1e-6) break
        }
        return d
    }

    /** [solve] at every lattice point, `inks.size` coverages per point, b fastest. */
    fun separationTable(paper: Rgb, inks: List<Rgb>, check: () -> Unit = {}): FloatArray {
        val count = inks.size
        val flat = linear(paper)
        val lit = inks.map(::linear)
        val axis = DoubleArray(GRID) { toLinear(it.toDouble() / (GRID - 1)) }
        val table = FloatArray(GRID * GRID * GRID * count)
        val target = DoubleArray(3)
        // each point starts from the last
        val d = DoubleArray(count)
        var at = 0
        for (r in 0 until GRID) {
            check()
            target[0] = axis[r]
            for (g in 0 until GRID) {
                target[1] = axis[g]
                for (b in 0 until GRID) {
                    target[2] = axis[b]
                    solve(target, flat, lit, d)
                    for (k in 0 until count) table[at++] = d[k].toFloat()
                }
            }
        }
        return table
    }

    private val corner = IntArray(256) { min(it * (GRID - 1) / 255, GRID - 2) }
    private val fraction = DoubleArray(256) { ((it * (GRID - 1)).toDouble() / 255 - corner[it]).toFloat().toDouble() }

    /** Coverages, 0 to 255, of every pixel, one plane per ink, by trilinear reads of [table]. Transparency shows the paper. */
    suspend fun separate(source: PixelRows, table: FloatArray, paper: Rgb, planes: List<PlaneRows>, progress: (Double) -> Unit = {}) {
        val count = planes.size
        val width = source.width
        val under = doubleArrayOf(paper.r * 255, paper.g * 255, paper.b * 255)
        val strideR = GRID * GRID * count
        val strideG = GRID * count
        rowBands(source.height, progress) { maxRows ->
            val pixels = IntArray(width * maxRows)
            val out = Array(count) { ByteArray(width * maxRows) }
            val sums = FloatArray(count);
            { top, rows ->
                source.read(top, rows, pixels)
                for (p in 0 until width * rows) {
                    val argb = pixels[p]
                    var r = argb shr 16 and 0xFF
                    var g = argb shr 8 and 0xFF
                    var b = argb and 0xFF
                    val a = argb ushr 24
                    if (a < 255) {
                        val k = a / 255.0
                        r = jsRound(r * k + under[0] * (1 - k))
                        g = jsRound(g * k + under[1] * (1 - k))
                        b = jsRound(b * k + under[2] * (1 - k))
                    }
                    val tr = fraction[r]
                    val tg = fraction[g]
                    val tb = fraction[b]
                    val base = corner[r] * strideR + corner[g] * strideG + corner[b] * count
                    sums.fill(0f)
                    for (c in 0 until 8) {
                        val dr = c shr 2
                        val dg = c shr 1 and 1
                        val db = c and 1
                        val w = (if (dr == 1) tr else 1 - tr) * (if (dg == 1) tg else 1 - tg) * (if (db == 1) tb else 1 - tb)
                        if (w == 0.0) continue
                        val at = base + dr * strideR + dg * strideG + db * count
                        // Float32Array stores partial sums
                        for (k in 0 until count) sums[k] = (sums[k] + w * table[at + k]).toFloat()
                    }
                    for (k in 0 until count) out[k][p] = jsRound(clamp01(sums[k].toDouble()) * 255).toByte()
                }
                for (k in 0 until count) planes[k].write(top, rows, out[k])
            }
        }
    }

    /** Coverage through a gamma: above 1 thins the mid tones. */
    fun curve(gamma: Double) = IntArray(256) { jsRound(255 * (it / 255.0).pow(gamma)) }

    /** lowbias32 */
    fun noise(i: Int): Double {
        var x = i
        x = x xor (x ushr 16)
        x *= 0x7FEB352D
        x = x xor (x ushr 15)
        x *= 0x846CA68B.toInt()
        x = x xor (x ushr 16)
        return (x.toLong() and 0xFFFFFFFFL) / 4_294_967_296.0
    }

    private const val SPOT = 64

    /**
     * Thresholds over one halftone cell, ranked from the Euclidean spot function so a coverage of d inks exactly the
     * share d of the cell.
     */
    val spotThresholds: FloatArray by lazy {
        val n = SPOT * SPOT
        val value = FloatArray(n) { i ->
            (cos(2 * PI * (i % SPOT + 0.5) / SPOT) + cos(2 * PI * (i / SPOT + 0.5) / SPOT)).toFloat()
        }
        val out = FloatArray(n)
        (0 until n).sortedWith(compareByDescending { value[it] }).forEachIndexed { rank, i -> out[i] = ((rank + 0.5) / n).toFloat() }
        out
    }

    /**
     * One plate's coverage, 0 to 255, after its curve, grain and screen. Halftone and dither give 0 or 255; [dpi] sets
     * the halftone cell from its lines per inch.
     */
    suspend fun screen(coverage: PlaneRows, plate: PlaneRows, layer: RisoLayer, dpi: Int, seed: Int, progress: (Double) -> Unit = {}) {
        val width = coverage.width
        val height = coverage.height
        val shaped = curve(layer.gamma)
        val grain = layer.grain
        val salt = (seed + 1) * 0x9E3779B9.toInt()
        fun density(value: Byte, i: Int): Double {
            val d = shaped[value.toInt() and 0xFF] / 255.0
            return if (grain != 0.0) clamp01(d + grain * (noise(i xor salt) - 0.5)) else d
        }
        when (layer.screen) {
            RisoScreen.Solid -> rowBands(height, progress) { maxRows ->
                val bytes = ByteArray(width * maxRows);
                { top, rows ->
                    coverage.read(top, rows, bytes)
                    for (i in 0 until width * rows) bytes[i] = jsRound(density(bytes[i], top * width + i) * 255).toByte()
                    plate.write(top, rows, bytes)
                }
            }
            RisoScreen.Dither -> withContext(Dispatchers.Default) {
                val bytes = ByteArray(width)
                DitherEngine.ditherPlane(
                    width, height, layer.algorithm, 2,
                    load = { y, row ->
                        ensureActive()
                        coverage.read(y, 1, bytes)
                        for (x in 0 until width) row[x + DitherEngine.PAD] = (density(bytes[x], y * width + x) * 255).toFloat()
                    },
                    store = { y, row ->
                        for (x in 0 until width) bytes[x] = if (row[x + DitherEngine.PAD] >= 128) -1 else 0
                        plate.write(y, 1, bytes)
                        if (y % 64 == 0) progress(y.toDouble() / height)
                    },
                )
            }
            RisoScreen.Halftone -> {
                val thresholds = spotThresholds
                val cell = max(2.0, dpi / max(1.0, layer.lpi))
                val turn = layer.angle * PI / 180
                val cosine = cos(turn) / cell
                val sine = sin(turn) / cell
                rowBands(height, progress) { maxRows ->
                    val bytes = ByteArray(width * maxRows);
                    { top, rows ->
                        coverage.read(top, rows, bytes)
                        for (y in 0 until rows) {
                            val cy = top + y + 0.5
                            for (x in 0 until width) {
                                val cx = x + 0.5
                                val u = cx * cosine + cy * sine
                                val v = cy * cosine - cx * sine
                                val fu = min(SPOT - 1, ((u - floor(u)) * SPOT).toInt())
                                val fv = min(SPOT - 1, ((v - floor(v)) * SPOT).toInt())
                                val i = y * width + x
                                bytes[i] = if (density(bytes[i], top * width + i) > thresholds[fv * SPOT + fu]) -1 else 0
                            }
                        }
                        plate.write(top, rows, bytes)
                    }
                }
            }
        }
    }

    /** The plates multiplied over the paper, opaque. */
    suspend fun composite(plates: List<PlaneRows>, sink: PixelRows, paper: Rgb, inks: List<Rgb>, progress: (Double) -> Unit = {}) {
        val width = sink.width
        val p = linear(paper)
        val passes = inks.map { ink ->
            val lit = linear(ink)
            DoubleArray(256 * 3) { (1 - (it / 3 / 255.0) * (1 - lit[it % 3])).toFloat().toDouble() }
        }
        val encoded = encoded8
        rowBands(sink.height, progress) { maxRows ->
            val planes = Array(plates.size) { ByteArray(width * maxRows) }
            val out = IntArray(width * maxRows);
            { top, rows ->
                for (k in plates.indices) plates[k].read(top, rows, planes[k])
                for (i in 0 until width * rows) {
                    var r = p[0]
                    var g = p[1]
                    var b = p[2]
                    for (k in planes.indices) {
                        val pass = passes[k]
                        val at = (planes[k][i].toInt() and 0xFF) * 3
                        r *= pass[at]
                        g *= pass[at + 1]
                        b *= pass[at + 2]
                    }
                    out[i] = (0xFF shl 24) or
                        (encoded[(r * ENCODE_STEPS + 0.5).toInt()].toInt() and 0xFF shl 16) or
                        (encoded[(g * ENCODE_STEPS + 0.5).toInt()].toInt() and 0xFF shl 8) or
                        (encoded[(b * ENCODE_STEPS + 0.5).toInt()].toInt() and 0xFF)
                }
                sink.write(top, rows, out)
            }
        }
    }

    /** An 8-bit greyscale PNG of a plate, black where it inks fully, at [dpi]. */
    fun greyPng(plate: PlaneRows, dpi: Int, check: () -> Unit = {}): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        fun chunk(type: String, body: ByteArray) {
            val name = type.toByteArray(Charsets.US_ASCII)
            data.writeInt(body.size)
            data.write(name)
            data.write(body)
            data.writeInt(CRC32().apply { update(name); update(body) }.value.toInt())
        }
        fun fields(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()
        data.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        // 8 bit, grey, not interlaced
        chunk("IHDR", fields { writeInt(plate.width); writeInt(plate.height); write(byteArrayOf(8, 0, 0, 0, 0)) })
        val perMetre = (dpi / 0.0254).roundToInt()
        chunk("pHYs", fields { writeInt(perMetre); writeInt(perMetre); writeByte(1) })
        val pixels = ByteArrayOutputStream()
        val deflater = Deflater()
        try {
            DeflaterOutputStream(pixels, deflater, 1 shl 16).use { zlib ->
                val row = ByteArray(plate.width)
                for (y in 0 until plate.height) {
                    check()
                    plate.read(y, 1, row)
                    for (x in row.indices) row[x] = (255 - (row[x].toInt() and 0xFF)).toByte()
                    // filter type none
                    zlib.write(0)
                    zlib.write(row)
                }
            }
        } finally {
            deflater.end()
        }
        chunk("IDAT", pixels.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    /** A plate's file name: its place, then the ink. */
    fun plateName(index: Int, ink: String): String {
        val slug = ink.lowercase().replace(Regex("[^a-z0-9]+"), "-").removePrefix("-").removeSuffix("-")
        return "${index + 1}-${slug.ifEmpty { "ink" }}.png"
    }

    /** The centre square of a plane, averaged down to [side] by [side]. */
    fun shrinkSquare(plane: PlaneRows, side: Int): ByteArray {
        val s = min(plane.width, plane.height)
        val left = plane.width - s shr 1
        val top = plane.height - s shr 1
        val row = ByteArray(plane.width)
        if (s < side) {
            val out = ByteArray(side * side)
            for (y in 0 until side) {
                plane.read(top + y * s / side, 1, row)
                for (x in 0 until side) out[y * side + x] = row[left + x * s / side]
            }
            return out
        }
        val sums = LongArray(side * side)
        val counts = IntArray(side * side)
        val columns = IntArray(s) { it * side / s }
        for (y in 0 until s) {
            plane.read(top + y, 1, row)
            val start = y * side / s * side
            for (x in 0 until s) {
                val i = start + columns[x]
                sums[i] += (row[left + x].toInt() and 0xFF).toLong()
                counts[i]++
            }
        }
        return ByteArray(side * side) { jsRound(sums[it].toDouble() / max(1, counts[it])).toByte() }
    }

    /** The list with the item at [from] taken out and put back at [to]. */
    fun <T> moved(list: List<T>, from: Int, to: Int): List<T> = list.toMutableList().apply { add(to, removeAt(from)) }

    /** Where the item at [index] sits after `moved(list, from, to)`. */
    fun movedIndex(index: Int, from: Int, to: Int): Int = when {
        index == from -> to
        index in (from + 1)..to -> index - 1
        index in to until from -> index + 1
        else -> index
    }
}
