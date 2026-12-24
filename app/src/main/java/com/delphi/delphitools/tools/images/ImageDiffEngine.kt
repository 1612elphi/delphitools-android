package com.delphi.delphitools.tools.images

import android.graphics.Bitmap
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class DiffAlign { TopLeft, Centre, Scale }

data class DiffRect(val x: Int, val y: Int, val width: Int, val height: Int)

/** Where A and B sit in the shared frame both are compared in. */
data class DiffFrame(val width: Int, val height: Int, val a: DiffRect, val b: DiffRect) {
    val aspect get() = width.toDouble() / height
}

/** [max]: largest per-pixel delta, 0 to 255. [box]: smallest rectangle holding every changed pixel. */
data class DiffStats(val changed: Int, val total: Int, val max: Int, val box: DiffRect?)

/** dt-ios ImageDiffEngine, the web's `image-diff/diff.ts`: frames for two images of any size, and a per-pixel diff with a heatmap. */
object ImageDiffEngine {
    fun frame(aWidth: Int, aHeight: Int, bWidth: Int, bHeight: Int, align: DiffAlign): DiffFrame {
        if (align == DiffAlign.Scale) {
            val whole = DiffRect(0, 0, aWidth, aHeight)
            return DiffFrame(aWidth, aHeight, whole, whole)
        }
        val width = max(aWidth, bWidth)
        val height = max(aHeight, bHeight)
        fun place(w: Int, h: Int) =
            if (align == DiffAlign.Centre) DiffRect((width - w) / 2, (height - h) / 2, w, h) else DiffRect(0, 0, w, h)
        return DiffFrame(width, height, place(aWidth, aHeight), place(bWidth, bHeight))
    }

    /** Side by side: landscape and square frames stack, portrait ones sit in a row. */
    fun stacks(width: Int, height: Int) = width >= height

    fun sideAspect(width: Int, height: Int): Double =
        if (stacks(width, height)) width.toDouble() / (height * 2) else (width * 2).toDouble() / height

    /** Changed pixels as a share of the frame: at most two decimals, `<0.01%` rather than zero. */
    fun share(stats: DiffStats): String {
        if (stats.total <= 0) return "0%"
        val percent = stats.changed.toDouble() / stats.total * 100
        if (stats.changed > 0 && percent < 0.01) return "<0.01%"
        // toFixed(2) rounds a tie up
        val hundredths = (percent * 100 + 0.5).toInt()
        val part = hundredths % 100
        val whole = hundredths / 100
        return when {
            part == 0 -> "$whole%"
            part % 10 == 0 -> "$whole.${part / 10}%"
            else -> String.format(Locale.ROOT, "%d.%02d%%", whole, part)
        }
    }

    /** One thread's share of the figures. */
    private class Tally(var left: Int) {
        var changed = 0
        var max = 0
        var top = Int.MAX_VALUE
        var right = -1
        var bottom = -1
    }

    /** Rows of [image] placed at [rect] in a frame [width] wide; outside it is transparent black. */
    private class Placed(private val image: PixelRows, private val rect: DiffRect, private val width: Int, maxRows: Int) {
        private val own = IntArray(rect.width * maxRows)

        fun read(top: Int, rows: Int, into: IntArray) {
            val from = max(top, rect.y)
            val to = min(top + rows, rect.y + rect.height)
            if (rect.width == width && from == top && to == top + rows) return image.read(top - rect.y, rows, into)
            into.fill(0, 0, rows * width)
            if (from >= to) return
            image.read(from - rect.y, to - from, own)
            for (y in from until to) own.copyInto(into, (y - top) * width + rect.x, (y - from) * rect.width, (y - from + 1) * rect.width)
        }
    }

    /**
     * Compares two images in [frame]; with [DiffAlign.Scale], [b] is already at A's size. A pixel changed when the
     * largest channel delta, alpha included, is over [threshold]. [heatmap] takes changed pixels yellow to red by delta,
     * the rest A's grey at a third of its alpha.
     */
    suspend fun diff(a: PixelRows, b: PixelRows, frame: DiffFrame, threshold: Int, heatmap: PixelRows?): DiffStats {
        val width = frame.width
        val tallies = ConcurrentLinkedQueue<Tally>()
        rowBands(frame.height, worker = { maxRows ->
            val placedA = Placed(a, frame.a, width, maxRows)
            val placedB = Placed(b, frame.b, width, maxRows)
            val bufferA = IntArray(width * maxRows)
            val bufferB = IntArray(width * maxRows)
            val tally = Tally(width).also(tallies::add);
            { top, rows ->
                placedA.read(top, rows, bufferA)
                placedB.read(top, rows, bufferB)
                band(bufferA, bufferB, width, top, rows, threshold, tally)
                heatmap?.write(top, rows, bufferA)
            }
        })
        val changed = tallies.sumOf { it.changed }
        val left = tallies.minOf { it.left }
        val top = tallies.minOf { it.top }
        return DiffStats(
            changed, width * frame.height, tallies.maxOf { it.max },
            if (changed > 0) DiffRect(left, top, tallies.maxOf { it.right } - left + 1, tallies.maxOf { it.bottom } - top + 1) else null,
        )
    }

    /** Leaves the heatmap in [a]. */
    private fun band(a: IntArray, b: IntArray, width: Int, top: Int, rows: Int, threshold: Int, tally: Tally) {
        for (y in 0 until rows) {
            for (x in 0 until width) {
                val i = y * width + x
                val p = a[i]
                val q = b[i]
                val red = p shr 16 and 0xFF
                val green = p shr 8 and 0xFF
                val blue = p and 0xFF
                val delta = max(
                    max(abs(red - (q shr 16 and 0xFF)), abs(green - (q shr 8 and 0xFF))),
                    max(abs(blue - (q and 0xFF)), abs((p ushr 24) - (q ushr 24))),
                )
                if (delta > tally.max) tally.max = delta
                if (delta > threshold) {
                    tally.changed++
                    if (x < tally.left) tally.left = x
                    if (x > tally.right) tally.right = x
                    if (top + y < tally.top) tally.top = top + y
                    if (top + y > tally.bottom) tally.bottom = top + y
                    a[i] = 0xFFFF0000.toInt() or (220 - (delta * 220 / 255.0 + 0.5).toInt() shl 8)
                } else {
                    val grey = (0.299 * red + 0.587 * green + 0.114 * blue + 0.5).toInt()
                    a[i] = (((p ushr 24) / 3.0 + 0.5).toInt() shl 24) or (grey shl 16) or (grey shl 8) or grey
                }
            }
        }
    }

    /** The stats and the heatmap, frame-sized. [drawn] false: for an encoder, with straight alpha. */
    suspend fun run(a: Bitmap, b: Bitmap, frame: DiffFrame, threshold: Int, drawn: Boolean = true): Pair<DiffStats, Bitmap> {
        val heatmap = BitmapPixels.blank(frame.width, frame.height, opaque = false, drawn)
        return diff(BitmapPixels(a), BitmapPixels(b), frame, threshold, heatmap) to heatmap.bitmap
    }
}
