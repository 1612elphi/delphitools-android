package com.delphi.delphitools.tools.images

import java.nio.FloatBuffer
import kotlin.math.roundToInt

/** The arithmetic around briaai/RMBG-1.4: its input planes and the matte it returns. */
object BackgroundRemoveEngine {
    /** The model's input and output side, from its preprocessor_config.json. */
    const val SIDE = 1024

    /** Matte values at or below this are background noise and become fully transparent. */
    const val MATTE_FLOOR = 8

    /** ARGB pixels as planar RGB, each value / 255 - 0.5 (image_mean 0.5, image_std 1). */
    fun planes(argb: IntArray): FloatArray {
        val count = argb.size
        val planes = FloatArray(count * 3)
        for (i in 0 until count) {
            val pixel = argb[i]
            planes[i] = ((pixel shr 16) and 0xff) / 255f - 0.5f
            planes[count + i] = ((pixel shr 8) and 0xff) / 255f - 0.5f
            planes[2 * count + i] = (pixel and 0xff) / 255f - 0.5f
        }
        return planes
    }

    /** The matte (0 to 1 per pixel) as ARGB pixels that carry it in alpha, and the share of the picture it keeps. */
    fun alpha(matte: FloatBuffer): Pair<IntArray, Float> {
        val pixels = IntArray(matte.remaining())
        var sum = 0L
        for (i in pixels.indices) {
            val value = (matte.get().coerceIn(0f, 1f) * 255f).roundToInt().let { if (it <= MATTE_FLOOR) 0 else it }
            sum += value
            pixels[i] = value shl 24
        }
        return pixels to if (pixels.isEmpty()) 0f else sum / (255f * pixels.size)
    }

    /** The least share of the picture a separate subject covers; smaller parts go to the nearest subject. */
    const val LEAST_SUBJECT = 0.0025

    private const val SOLID = 128

    /**
     * The subject each pixel of an [alpha] matte belongs to: 0 the background, then 1 to the count by size.
     * dt-core ForegroundCutout.instances, from the matte's connected parts.
     */
    fun subjects(alpha: IntArray, width: Int): Subjects {
        val count = alpha.size
        val labels = IntArray(count)
        val queue = IntArray(count)
        var tail = 0
        // eight ways, inside a row
        fun around(at: Int, visit: (Int) -> Unit) {
            val x = at % width
            for (row in -width..width step width) {
                if (at + row !in 0 until count) continue
                if (x > 0) visit(at + row - 1)
                if (row != 0) visit(at + row)
                if (x < width - 1) visit(at + row + 1)
            }
        }
        val sizes = mutableListOf<Int>()
        for (seed in 0 until count) {
            if (labels[seed] != 0 || alpha[seed] ushr 24 < SOLID) continue
            val label = sizes.size + 1
            var head = 0
            tail = 0
            labels[seed] = label
            queue[tail++] = seed
            while (head < tail) around(queue[head++]) { next ->
                if (labels[next] == 0 && alpha[next] ushr 24 >= SOLID) {
                    labels[next] = label
                    queue[tail++] = next
                }
            }
            sizes.add(tail)
        }
        if (sizes.isEmpty()) return Subjects(labels, width, 0)
        val order = sizes.indices.sortedByDescending { sizes[it] }.let { all -> all.filter { sizes[it] >= count * LEAST_SUBJECT }.ifEmpty { all.take(1) } }
        val renamed = IntArray(sizes.size + 1)
        order.forEachIndexed { index, part -> renamed[part + 1] = index + 1 }
        var head = 0
        tail = 0
        for (i in 0 until count) {
            labels[i] = renamed[labels[i]]
            if (labels[i] != 0) queue[tail++] = i
        }
        // grows to nearest pixels
        while (head < tail) {
            val at = queue[head++]
            around(at) { next ->
                if (labels[next] == 0) {
                    labels[next] = labels[at]
                    queue[tail++] = next
                }
            }
        }
        for (i in 0 until count) if (alpha[i] ushr 24 == 0) labels[i] = 0
        return Subjects(labels, width, order.size)
    }

    /** [alpha] with only the [kept] subjects, and the share of the picture they cover. */
    fun keeping(alpha: IntArray, subjects: Subjects, kept: Set<Int>): Pair<IntArray, Float> {
        val keeps = BooleanArray(subjects.count + 1) { it in kept }
        var sum = 0L
        val pixels = IntArray(alpha.size) { i ->
            if (keeps[subjects.labels[i]]) alpha[i].also { sum += it ushr 24 } else 0
        }
        return pixels to if (pixels.isEmpty()) 0f else sum / (255f * pixels.size)
    }

    class Subjects(val labels: IntArray, private val width: Int, val count: Int) {
        /** The subject under a point in shares of the picture from the top left; null for the background. */
        fun at(x: Float, y: Float): Int? {
            if (x !in 0f..1f || y !in 0f..1f || labels.isEmpty()) return null
            val height = labels.size / width
            return labels[minOf(height - 1, (y * height).toInt()) * width + minOf(width - 1, (x * width).toInt())].takeIf { it != 0 }
        }
    }
}
