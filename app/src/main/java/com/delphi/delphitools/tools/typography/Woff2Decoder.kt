package com.delphi.delphitools.tools.typography

import org.brotli.dec.BrotliInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.abs

/** dt-ios WOFFDecoder's WOFF2 half: the Brotli stream, then the glyf, loca and hmtx transforms undone. */
internal object Woff2Decoder {
    // woff2 spec 5.2
    private const val KNOWN_TAGS = "cmapheadhheahmtxmaxpnameOS/2postcvt fpgmglyflocaprepCFF VORGEBDTEBLCgasphdmxkern" +
        "LTSHPCLTVDMXvheavmtxBASEGDEFGPOSGSUBEBSCJSTFMATHCBDTCBLCCOLRCPALSVG sbixacntavar" +
        "bdatblocbslncvarfdscfeatfmtxfvargvarhstyjustlcarmorxmortopbdproptrakZapfSilfGlatGlocFeatSill"

    private const val HEADER = 48

    private class Table(val tag: String, val transform: Int, val length: Int)

    fun decode(data: ByteArray): ByteArray {
        val file = Reader(data)
        file.skip(4)
        val flavour = file.u32()
        if (flavour == 0x74746366) invalid("collection")
        file.skip(4)
        val count = file.u16()
        file.skip(6)
        val compressed = file.u32()
        file.skip(HEADER - 24)

        val directory = List(count) {
            val flags = file.u8()
            val index = flags and 0x3F
            val transform = flags shr 6
            val tag = if (index == 63) String(CharArray(4) { file.u8().toChar() }) else KNOWN_TAGS.substring(index * 4, index * 4 + 4)
            val original = file.base128()
            // woff2 null transform rule
            val transformed = if (tag == "glyf" || tag == "loca") transform == 0 else transform != 0
            Table(tag, transform, if (transformed) file.base128() else original)
        }
        val total = directory.sumOf { it.length.toLong() }
        if (total > FontEngine.MAX_SFNT) invalid("size")
        val stream = Reader(brotli(file.take(compressed), total.toInt()))
        val tables = directory.map { stream.take(it.length) }.toMutableList()

        fun find(tag: String, transform: Int? = null) =
            directory.indexOfFirst { it.tag == tag && (transform == null || it.transform == transform) }.takeIf { it >= 0 }

        val glyf = find("glyf", 0)?.let { at ->
            val loca = find("loca") ?: invalid("loca")
            glyphs(tables[at]).also {
                tables[at] = it.glyf
                tables[loca] = it.loca
            }
        }
        find("hmtx", 1)?.let { at ->
            val hhea = find("hhea") ?: invalid("hhea")
            tables[at] = metrics(tables[at], Reader(tables[hhea]).apply { skip(34) }.u16(), glyf?.xMins ?: invalid("glyf"))
        }
        val tags = directory.map { table -> table.tag.fold(0) { code, char -> code shl 8 or char.code } to 0 }
        return FontEngine.buildSfnt(flavour, tags, tables)
    }

    private fun invalid(what: String): Nothing = throw FontFormatException("woff2 $what")

    private fun brotli(data: ByteArray, size: Int): ByteArray {
        val out = ByteArray(size)
        try {
            BrotliInputStream(ByteArrayInputStream(data)).use { input ->
                var filled = 0
                while (filled < size) {
                    val n = input.read(out, filled, size - filled)
                    if (n <= 0) invalid("brotli")
                    filled += n
                }
            }
        } catch (_: IOException) {
            invalid("brotli")
        }
        return out
    }

    private class Glyphs(val glyf: ByteArray, val loca: ByteArray, val xMins: IntArray)

    private fun glyphs(table: ByteArray): Glyphs {
        val header = Reader(table)
        header.skip(2)
        val options = header.u16()
        val count = header.u16()
        val long = header.u16() != 0
        var start = 36
        val streams = List(7) {
            val size = header.u32()
            if (size < 0 || start.toLong() + size > table.size) invalid("glyf stream")
            Reader(table, start, start + size).also { start += size }
        }
        val (contourCounts, pointCounts, flags, coordinates, composites) = streams
        val boxes = streams[5]
        val instructions = streams[6]
        val boxBits = boxes.take(4 * ((count + 31) / 32))
        val overlapBits = if (options and 1 != 0) Reader(table, start).take((count + 7) / 8) else null
        fun isSet(bits: ByteArray?, i: Int) = bits != null && bits[i shr 3].toInt() and (0x80 shr (i and 7)) != 0

        val out = Writer()
        val offsets = IntArray(count + 1)
        val xMins = IntArray(count)
        for (glyph in 0 until count) {
            offsets[glyph] = out.size
            val contours = contourCounts.i16()
            val boxed = isSet(boxBits, glyph)
            if (contours == 0) {
                if (boxed) invalid("empty glyph")
                continue
            }
            var box = if (boxed) IntArray(4) { boxes.i16() } else null
            val body = Writer()
            if (contours > 0) {
                var points = 0
                repeat(contours) {
                    points += pointCounts.u255()
                    body.u16(points - 1)
                }
                if (points > 0xFFFF) invalid("points")
                val xs = IntArray(points)
                val ys = IntArray(points)
                val onCurve = BooleanArray(points)
                var x = 0
                var y = 0
                for (point in 0 until points) {
                    val flag = flags.u8()
                    coordinates.triplet(flag and 0x7F) { dx, dy ->
                        x += dx
                        y += dy
                    }
                    xs[point] = x
                    ys[point] = y
                    onCurve[point] = flag and 0x80 == 0
                }
                val length = coordinates.u255()
                body.u16(length)
                body.write(instructions.take(length))
                body.points(xs, ys, onCurve, isSet(overlapBits, glyph))
                if (box == null) box = if (points == 0) IntArray(4) else intArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
            } else {
                if (box == null) invalid("composite box")
                var instructed = false
                do {
                    val component = composites.u16()
                    val scale = when {
                        component and 0x0008 != 0 -> 2
                        component and 0x0040 != 0 -> 4
                        component and 0x0080 != 0 -> 8
                        else -> 0
                    }
                    body.u16(component)
                    body.write(composites.take(scale + if (component and 1 != 0) 6 else 4))
                    instructed = instructed || component and 0x0100 != 0
                } while (component and 0x0020 != 0)
                if (instructed) {
                    val length = coordinates.u255()
                    body.u16(length)
                    body.write(instructions.take(length))
                }
            }
            out.u16(contours)
            box.forEach(out::u16)
            out.write(body.toByteArray())
            while (out.size % (if (long) 4 else 2) != 0) out.write(0)
            xMins[glyph] = box[0]
            if (out.size > FontEngine.MAX_SFNT) invalid("size")
        }
        offsets[count] = out.size

        val loca = Writer()
        for (offset in offsets) {
            if (long) {
                loca.u16(offset shr 16)
                loca.u16(offset)
            } else {
                if (offset / 2 > 0xFFFF) invalid("loca")
                loca.u16(offset / 2)
            }
        }
        return Glyphs(out.toByteArray(), loca.toByteArray(), xMins)
    }

    private fun signed(bits: Int, value: Int) = if (bits and 1 != 0) value else -value

    // woff2 spec 5.2, triplets
    private inline fun Reader.triplet(flag: Int, move: (Int, Int) -> Unit) {
        when {
            flag < 10 -> move(0, signed(flag, ((flag and 14) shl 7) + u8()))
            flag < 20 -> move(signed(flag, (((flag - 10) and 14) shl 7) + u8()), 0)
            flag < 84 -> {
                val high = flag - 20
                val low = u8()
                move(signed(flag, 1 + (high and 0x30) + (low shr 4)), signed(flag shr 1, 1 + ((high and 0x0C) shl 2) + (low and 0x0F)))
            }
            flag < 120 -> {
                val high = flag - 84
                val x = u8()
                val y = u8()
                move(signed(flag, 1 + ((high / 12) shl 8) + x), signed(flag shr 1, 1 + (((high % 12) shr 2) shl 8) + y))
            }
            flag < 124 -> {
                val a = u8()
                val b = u8()
                val c = u8()
                move(signed(flag, (a shl 4) + (b shr 4)), signed(flag shr 1, ((b and 0x0F) shl 8) + c))
            }
            else -> {
                val x = u16()
                val y = u16()
                move(signed(flag, x), signed(flag shr 1, y))
            }
        }
    }

    private fun Writer.points(xs: IntArray, ys: IntArray, onCurve: BooleanArray, overlap: Boolean) {
        val flags = IntArray(xs.size)
        val xBytes = Writer()
        val yBytes = Writer()
        fun delta(bytes: Writer, value: Int, short: Int, same: Int): Int = when {
            value == 0 -> same
            abs(value) < 256 -> {
                bytes.write(abs(value))
                if (value > 0) short or same else short
            }
            else -> {
                bytes.u16(value)
                0
            }
        }
        var lastX = 0
        var lastY = 0
        for (i in xs.indices) {
            flags[i] = (if (onCurve[i]) 0x01 else 0) or (if (i == 0 && overlap) 0x40 else 0) or
                delta(xBytes, xs[i] - lastX, 0x02, 0x10) or delta(yBytes, ys[i] - lastY, 0x04, 0x20)
            lastX = xs[i]
            lastY = ys[i]
        }
        var i = 0
        while (i < flags.size) {
            var run = 0
            while (i + run + 1 < flags.size && flags[i + run + 1] == flags[i] && run < 255) run++
            write(if (run > 0) flags[i] or 0x08 else flags[i])
            if (run > 0) write(run)
            i += run + 1
        }
        write(xBytes.toByteArray())
        write(yBytes.toByteArray())
    }

    private fun metrics(table: ByteArray, long: Int, xMins: IntArray): ByteArray {
        if (long > xMins.size) invalid("hmtx")
        val input = Reader(table)
        val flags = input.u8()
        val advances = IntArray(long) { input.u16() }
        val bearings = IntArray(xMins.size)
        for (glyph in 0 until long) bearings[glyph] = if (flags and 1 != 0) xMins[glyph] else input.i16()
        for (glyph in long until xMins.size) bearings[glyph] = if (flags and 2 != 0) xMins[glyph] else input.i16()
        val out = Writer()
        for (glyph in xMins.indices) {
            if (glyph < long) out.u16(advances[glyph])
            out.u16(bearings[glyph])
        }
        return out.toByteArray()
    }

    private class Writer : ByteArrayOutputStream() {
        val size get() = size()

        fun u16(value: Int) {
            write(value shr 8)
            write(value)
        }

        override fun write(bytes: ByteArray) = write(bytes, 0, bytes.size)
    }

    private class Reader(private val bytes: ByteArray, private var at: Int = 0, private val end: Int = bytes.size) {
        fun skip(count: Int) {
            if (count < 0 || count > end - at) invalid("length")
            at += count
        }

        fun take(count: Int): ByteArray {
            skip(count)
            return bytes.copyOfRange(at - count, at)
        }

        fun u8(): Int {
            skip(1)
            return bytes[at - 1].toInt() and 0xFF
        }

        fun u16() = u8() shl 8 or u8()
        fun i16() = u16().toShort().toInt()
        fun u32() = u16() shl 16 or u16()

        // woff2 4.1: 255uint16
        fun u255() = when (val code = u8()) {
            253 -> u16()
            254 -> u8() + 506
            255 -> u8() + 253
            else -> code
        }

        // woff2 4.1: uintbase128
        fun base128(): Int {
            var value = 0L
            repeat(5) { i ->
                val byte = u8()
                if (i == 0 && byte == 0x80) invalid("number")
                value = value shl 7 or (byte and 0x7F).toLong()
                if (value > Int.MAX_VALUE) invalid("number")
                if (byte and 0x80 == 0) return value.toInt()
            }
            invalid("number")
        }
    }
}
