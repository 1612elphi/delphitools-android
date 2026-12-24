package com.delphi.delphitools.colour

import java.nio.ByteBuffer
import kotlin.math.pow

class IccFormatException(message: String) : Exception(message)

/** Table lookup of an ICC `mft2`, `mAB ` or `mBA ` tag: input curves, a multilinear grid, output curves. */
class IccLut private constructor(
    private val inputs: List<FloatArray>,
    private val grid: IntArray,
    private val table: ShortArray,
    private val outputs: List<FloatArray>,
) {
    private val strides = IntArray(grid.size).also {
        var stride = outputs.size
        for (axis in grid.indices.reversed()) {
            it[axis] = stride
            stride *= grid[axis]
        }
    }

    /** Channels 0...1 in and out. */
    fun apply(channels: DoubleArray): DoubleArray {
        val share = DoubleArray(grid.size)
        var base = 0
        for (axis in grid.indices) {
            val at = sample(inputs[axis], channels[axis]).coerceIn(0.0, 1.0) * (grid[axis] - 1)
            val cell = at.toInt().coerceAtMost(grid[axis] - 2)
            share[axis] = at - cell
            base += cell * strides[axis]
        }
        val out = DoubleArray(outputs.size)
        for (corner in 0 until (1 shl grid.size)) {
            var weight = 1.0
            var at = base
            for (axis in grid.indices) {
                if (corner shr axis and 1 == 1) {
                    weight *= share[axis]
                    at += strides[axis]
                } else {
                    weight *= 1 - share[axis]
                }
            }
            if (weight == 0.0) continue
            for (i in out.indices) out[i] += weight * (table[at + i].toInt() and 0xFFFF)
        }
        return DoubleArray(out.size) { sample(outputs[it], out[it] / 65535) }
    }

    private fun sample(curve: FloatArray, value: Double): Double {
        val v = value.coerceIn(0.0, 1.0)
        if (curve.isEmpty()) return v
        if (curve.size == 1) return v.pow(curve[0].toDouble())
        val at = v * (curve.size - 1)
        val low = at.toInt().coerceAtMost(curve.size - 2)
        return curve[low] + (curve[low + 1] - curve[low]) * (at - low)
    }

    companion object {
        internal fun read(file: IccBytes, tag: String): IccLut {
            val at = file.tag(tag)
            val ins = file.u8(at + 8)
            val outs = file.u8(at + 9)
            return when (val type = file.text(at)) {
                "mft2" -> {
                    val points = file.u8(at + 10)
                    val entriesIn = file.u16(at + 48)
                    val entriesOut = file.u16(at + 50)
                    val grid = IntArray(ins) { points }
                    val tableAt = at + 52 + ins * entriesIn * 2
                    val table = table(file, tableAt, grid, outs)
                    IccLut(
                        List(ins) { curve(file, at + 52 + it * entriesIn * 2, entriesIn) },
                        grid,
                        table,
                        List(outs) { curve(file, tableAt + table.size * 2 + it * entriesOut * 2, entriesOut) },
                    )
                }
                "mAB ", "mBA " -> {
                    val b = at + file.u32(at + 12)
                    val a = at + file.u32(at + 28)
                    val clut = at + file.u32(at + 24)
                    if (file.u32(at + 16) != 0 || file.u32(at + 20) != 0) throw IccFormatException("matrix stage")
                    if (a == at || b == at || clut == at || file.u8(clut + 16) != 2) throw IccFormatException("lut stages")
                    val grid = IntArray(ins) { file.u8(clut + it) }
                    val device = type == "mAB "
                    IccLut(
                        curves(file, if (device) a else b, ins),
                        grid,
                        table(file, clut + 20, grid, outs),
                        curves(file, if (device) b else a, outs),
                    )
                }
                else -> throw IccFormatException("lut type $type")
            }
        }

        private fun table(file: IccBytes, at: Int, grid: IntArray, outs: Int): ShortArray {
            val size = grid.fold(outs.toLong()) { product, points -> product * points }
            if (grid.any { it < 2 } || size * 2 > file.size - at) throw IccFormatException("grid")
            return file.shorts(at, size.toInt())
        }

        private fun curve(file: IccBytes, at: Int, count: Int) = FloatArray(count) { file.u16(at + it * 2) / 65535f }

        private fun curves(file: IccBytes, start: Int, count: Int): List<FloatArray> {
            var at = start
            return List(count) {
                if (file.text(at) != "curv") throw IccFormatException("curve type")
                val entries = file.u32(at + 8)
                val curve = if (entries == 1) floatArrayOf(file.u16(at + 12) / 256f) else curve(file, at + 12, entries)
                at += (12 + entries * 2 + 3) and 3.inv()
                curve
            }
        }
    }
}

internal class IccBytes(private val bytes: ByteArray) {
    val size get() = bytes.size

    fun u8(at: Int) = bytes.getOrElse(at) { throw IccFormatException("length") }.toInt() and 0xFF
    fun u16(at: Int) = u8(at) shl 8 or u8(at + 1)
    fun u32(at: Int): Int = (u16(at) shl 16 or u16(at + 2)).also { if (it < 0 || it > size) throw IccFormatException("length") }
    fun shorts(at: Int, count: Int) = ShortArray(count).also { ByteBuffer.wrap(bytes, at, count * 2).asShortBuffer().get(it) }
    fun text(at: Int) = String(CharArray(4) { u8(at + it).toChar() })

    fun tag(name: String): Int {
        val entry = (0 until u32(128)).firstOrNull { text(132 + it * 12) == name } ?: throw IccFormatException("$name tag")
        return u32(136 + entry * 12)
    }
}

/**
 * A CMYK output profile's relative colorimetric tables, without black point compensation. Lab is D50. Lab is scaled as
 * ColorSync scales it, which differs from the ICC encoding by up to half a unit, so the numbers are those of dt-ios.
 */
class IccProfile(data: ByteArray) {
    private val version4: Boolean
    private val toLab: IccLut
    private val toInk: IccLut

    init {
        val file = IccBytes(data)
        if (file.text(36) != "acsp" || file.text(16) != "CMYK" || file.text(20) != "Lab ") throw IccFormatException("not a CMYK profile")
        version4 = file.u8(8) >= 4
        toLab = IccLut.read(file, "A2B1")
        toInk = IccLut.read(file, "B2A1")
    }

    // measured against colorsync
    fun lab(ink: DoubleArray): DoubleArray {
        val v = toLab.apply(ink)
        return doubleArrayOf(v[0] * 100, v[1] * 255 - 127.5, v[2] * 255 - 127.5)
    }

    // measured against colorsync
    fun ink(lab: DoubleArray): DoubleArray {
        val lightness = if (version4) 100.0 else 100.0 * 65535 / 65280
        val span = if (version4) 254.0 else 255.0
        return toInk.apply(doubleArrayOf(lab[0] / lightness, (lab[1] + 127.5) / span, (lab[2] + 127.5) / span))
    }
}
