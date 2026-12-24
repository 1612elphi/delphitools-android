package com.delphi.delphitools.tools.images

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** Straight (not premultiplied) sRGB ARGB, read and written in whole rows; different rows from different threads. */
interface PixelRows {
    val width: Int
    val height: Int
    val opaque: Boolean
    fun read(top: Int, rows: Int, into: IntArray)
    fun write(top: Int, rows: Int, from: IntArray)
}

class ArrayPixels(val data: IntArray, override val width: Int, override val height: Int) : PixelRows {
    override val opaque get() = false
    override fun read(top: Int, rows: Int, into: IntArray) {
        data.copyInto(into, 0, top * width, (top + rows) * width)
    }

    override fun write(top: Int, rows: Int, from: IntArray) {
        from.copyInto(data, top * width, 0, rows * width)
    }
}

class BitmapPixels(val bitmap: Bitmap) : PixelRows {
    override val width = bitmap.width
    override val height = bitmap.height
    override val opaque get() = !bitmap.hasAlpha()
    override fun read(top: Int, rows: Int, into: IntArray) = bitmap.getPixels(into, 0, width, 0, top, width, rows)
    override fun write(top: Int, rows: Int, from: IntArray) = bitmap.setPixels(from, 0, width, 0, top, width, rows)

    companion object {
        /** [drawn] false keeps straight alpha for an encoder; such a bitmap cannot be drawn. */
        fun blank(width: Int, height: Int, opaque: Boolean, drawn: Boolean = true): BitmapPixels {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, !opaque)
            if (!opaque) bitmap.isPremultiplied = drawn
            if (drawn) bitmap.setHasMipMap(true)
            return BitmapPixels(bitmap)
        }
    }
}

private const val BAND_ROWS = 32

/**
 * Runs bands of rows on every core until [height] is done; cancellation is checked between bands. [worker] makes one
 * thread's body, so each thread keeps its own buffers.
 */
internal suspend fun rowBands(height: Int, progress: (Double) -> Unit = {}, worker: (maxRows: Int) -> (top: Int, rows: Int) -> Unit) = coroutineScope {
    val next = AtomicInteger(0)
    val done = AtomicInteger(0)
    val bands = (height + BAND_ROWS - 1) / BAND_ROWS
    repeat(min(bands, Runtime.getRuntime().availableProcessors())) {
        launch(Dispatchers.Default) {
            val body = worker(min(BAND_ROWS, height))
            while (true) {
                ensureActive()
                val top = next.getAndAdd(BAND_ROWS)
                if (top >= height) break
                val rows = min(BAND_ROWS, height - top)
                body(top, rows)
                progress(done.addAndGet(rows).toDouble() / height)
            }
        }
    }
}

enum class DitherAlgorithm(val id: String, val label: String, val bayerSize: Int? = null) {
    FloydSteinberg("floyd-steinberg", "Floyd–Steinberg"),
    Atkinson("atkinson", "Atkinson"),
    Jarvis("jarvis", "Jarvis–Judice–Ninke"),
    Stucki("stucki", "Stucki"),
    Burkes("burkes", "Burkes"),
    Sierra("sierra", "Sierra"),
    SierraLite("sierra-lite", "Sierra Lite"),
    Bayer2("bayer-2", "Bayer 2 × 2", 2),
    Bayer4("bayer-4", "Bayer 4 × 4", 4),
    Bayer8("bayer-8", "Bayer 8 × 8", 8);

    /** The divisor and the weights; row 0 starts one pixel right of the current one, later rows are centred on it. */
    internal val kernel: Pair<Double, List<IntArray>>
        get() = when (this) {
            Atkinson -> 8.0 to listOf(intArrayOf(1, 1), intArrayOf(1, 1, 1), intArrayOf(0, 1, 0))
            Jarvis -> 48.0 to listOf(intArrayOf(7, 5), intArrayOf(3, 5, 7, 5, 3), intArrayOf(1, 3, 5, 3, 1))
            Stucki -> 42.0 to listOf(intArrayOf(8, 4), intArrayOf(2, 4, 8, 4, 2), intArrayOf(1, 2, 4, 2, 1))
            Burkes -> 32.0 to listOf(intArrayOf(8, 4), intArrayOf(2, 4, 8, 4, 2))
            Sierra -> 32.0 to listOf(intArrayOf(5, 3), intArrayOf(2, 4, 5, 4, 2), intArrayOf(0, 2, 3, 2, 0))
            SierraLite -> 4.0 to listOf(intArrayOf(2), intArrayOf(1, 1, 0))
            else -> 16.0 to listOf(intArrayOf(7), intArrayOf(3, 5, 1))
        }
}

/** [colour] false: luminance only. [levels] per channel, 2 and up. [scale]: side of one dithered cell in px. */
data class DitherOptions(
    val algorithm: DitherAlgorithm = DitherAlgorithm.FloydSteinberg,
    val colour: Boolean = false,
    val levels: Int = 2,
    val scale: Int = 1,
)

/**
 * dt-ios DitherEngine, the web's `lib/dither.ts`: error diffusion and ordered dithering over RGBA8, per channel or on
 * luminance, in cells of `scale` pixels. Planes are floats as the web's are `Float32Array`; sums run in double.
 */
object DitherEngine {
    /** Longer sides decode scaled to this. */
    const val MAX_SIDE = 4096

    /** Room at each end of a row for error diffused past it. */
    internal const val PAD = 2
    private const val DEPTH = 3

    fun bayerMatrix(size: Int): Array<IntArray> {
        var m = arrayOf(intArrayOf(0))
        while (m.size < size) {
            val n = m.size
            val next = Array(n * 2) { IntArray(n * 2) }
            for (y in 0 until n) {
                for (x in 0 until n) {
                    val v = m[y][x] * 4
                    next[y][x] = v
                    next[y][x + n] = v + 2
                    next[y + n][x] = v + 3
                    next[y + n][x + n] = v + 1
                }
            }
            m = next
        }
        return m
    }

    /**
     * One plane, row by row in order. [load] fills a row, [store] takes it once it is dithered; values start at [PAD].
     * Only the rows the kernel reaches are held.
     */
    internal inline fun ditherPlane(
        width: Int, height: Int, algorithm: DitherAlgorithm, levels: Int,
        load: (y: Int, row: FloatArray) -> Unit, store: (y: Int, row: FloatArray) -> Unit,
    ) {
        val rows = Array(DEPTH) { FloatArray(width + PAD * 2) }
        val bayer = algorithm.bayerSize?.let(::bayerMatrix)
        if (bayer != null) {
            for (y in 0 until height) {
                load(y, rows[0])
                order(rows[0], bayer[y % bayer.size], width, levels)
                store(y, rows[0])
            }
            return
        }
        val kernel = Diffusion(algorithm)
        for (y in 0 until min(DEPTH - 1, height)) load(y, rows[y])
        for (y in 0 until height) {
            if (y + DEPTH - 1 < height) load(y + DEPTH - 1, rows[(y + DEPTH - 1) % DEPTH])
            kernel.diffuse(rows[y % DEPTH], rows[(y + 1) % DEPTH], rows[(y + 2) % DEPTH], width, levels)
            store(y, rows[y % DEPTH])
        }
    }

    // floor(v + 0.5): javascript rounding
    private fun quantise(v: Double, step: Double) = min(255.0, max(0.0, floor(v / step + 0.5) * step))

    internal fun order(row: FloatArray, cells: IntArray, width: Int, levels: Int) {
        val step = 255.0 / (levels - 1)
        val size = cells.size
        val offsets = DoubleArray(size) { ((cells[it] + 0.5) / (size * size) - 0.5) * step }
        for (x in 0 until width) row[x + PAD] = quantise(row[x + PAD] + offsets[x % size], step).toFloat()
    }

    internal class Diffusion(algorithm: DitherAlgorithm) {
        private val div = algorithm.kernel.first
        private val reach = Array(DEPTH) { r -> cells(algorithm.kernel.second, r).map { it.first }.toIntArray() }
        private val weights = Array(DEPTH) { r -> cells(algorithm.kernel.second, r).map { it.second }.toDoubleArray() }

        private fun cells(rows: List<IntArray>, r: Int): List<Pair<Int, Double>> {
            val row = rows.getOrNull(r) ?: return emptyList()
            val first = if (r == 0) 1 else -((row.size - 1) shr 1)
            return row.indices.filter { row[it] != 0 }.map { first + it to row[it].toDouble() }
        }

        private fun add(row: FloatArray, at: Int, reach: IntArray, weights: DoubleArray, error: Double) {
            for (k in reach.indices) {
                val i = at + reach[k]
                row[i] = (row[i] + error * weights[k]).toFloat()
            }
        }

        fun diffuse(row: FloatArray, below: FloatArray, under: FloatArray, width: Int, levels: Int) {
            val step = 255.0 / (levels - 1)
            for (at in PAD until width + PAD) {
                val old = row[at].toDouble()
                val next = quantise(old, step)
                row[at] = next.toFloat()
                val error = (old - next) / div
                if (error == 0.0) continue
                add(row, at, reach[0], weights[0], error)
                add(below, at, reach[1], weights[1], error)
                add(under, at, reach[2], weights[2], error)
            }
        }
    }

    /** One channel of every cell of row [cy], averaged over its block; channel 3 is luminance. */
    private fun average(pixels: IntArray, rows: Int, width: Int, scale: Int, channel: Int, into: FloatArray) {
        val cells = (width + scale - 1) / scale
        for (cx in 0 until cells) {
            var r = 0
            var g = 0
            var b = 0
            val right = min(width, (cx + 1) * scale)
            for (y in 0 until rows) {
                for (i in y * width + cx * scale until y * width + right) {
                    val p = pixels[i]
                    r += p shr 16 and 0xFF
                    g += p shr 8 and 0xFF
                    b += p and 0xFF
                }
            }
            val count = ((right - cx * scale) * rows).toDouble()
            into[cx + PAD] = when (channel) {
                0 -> r / count
                1 -> g / count
                2 -> b / count
                else -> (0.2126 * r + 0.7152 * g + 0.0722 * b) / count
            }.toFloat()
        }
    }

    /** Dithers [source] into [sink], which may be the same pixels. Alpha is kept. */
    suspend fun dither(source: PixelRows, sink: PixelRows, options: DitherOptions) = coroutineScope {
        val width = source.width
        val height = source.height
        val scale = max(1, options.scale)
        val levels = max(2, options.levels)
        val w = (width + scale - 1) / scale
        val h = (height + scale - 1) / scale
        val planes = Array(if (options.colour) 3 else 1) { ByteArray(w * h) }
        coroutineScope {
            planes.forEachIndexed { p, plane ->
                launch(Dispatchers.Default) {
                    val pixels = IntArray(width * scale)
                    ditherPlane(
                        w, h, options.algorithm, levels,
                        load = { y, row ->
                            ensureActive()
                            val rows = min(scale, height - y * scale)
                            source.read(y * scale, rows, pixels)
                            average(pixels, rows, width, scale, if (options.colour) p else 3, row)
                        },
                        // Uint8ClampedArray: halves to even
                        store = { y, row -> for (x in 0 until w) plane[y * w + x] = round(row[x + PAD].toDouble()).toInt().toByte() },
                    )
                }
            }
        }
        val opaque = source.opaque
        val red = planes[0]
        val green = planes[if (options.colour) 1 else 0]
        val blue = planes[if (options.colour) 2 else 0]
        rowBands(height, worker = { maxRows ->
            val pixels = IntArray(width * maxRows);
            { top, rows ->
                if (!opaque) source.read(top, rows, pixels)
                for (y in 0 until rows) {
                    val row = (top + y) / scale * w
                    for (x in 0 until width) {
                        val c = row + x / scale
                        val i = y * width + x
                        val alpha = if (opaque) 0xFF shl 24 else pixels[i] and (0xFF shl 24)
                        pixels[i] = alpha or (red[c].toInt() and 0xFF shl 16) or (green[c].toInt() and 0xFF shl 8) or (blue[c].toInt() and 0xFF)
                    }
                }
                sink.write(top, rows, pixels)
            }
        })
    }

    /** [drawn] false: for an encoder, with straight alpha. */
    suspend fun dither(image: Bitmap, options: DitherOptions, drawn: Boolean = true): Bitmap {
        val source = BitmapPixels(image)
        val sink = BitmapPixels.blank(source.width, source.height, source.opaque, drawn)
        dither(source, sink, options)
        return sink.bitmap
    }
}
