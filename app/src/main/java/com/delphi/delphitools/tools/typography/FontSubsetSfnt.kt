package com.delphi.delphitools.tools.typography

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Big-endian reads that return 0 past the end, so a damaged font cannot crash a parse. */
class FontBytes(val bytes: ByteArray) {
    val size get() = bytes.size

    fun u8(at: Int) = if (at >= 0 && at < bytes.size) bytes[at].toInt() and 0xFF else 0
    fun u16(at: Int) = (u8(at) shl 8) or u8(at + 1)
    fun i16(at: Int) = u16(at).toShort().toInt()
    fun u24(at: Int) = (u8(at) shl 16) or u16(at + 1)

    /** A value of 2^31 or more is negative, which every caller treats as out of range. */
    fun u32(at: Int) = (u16(at) shl 16) or u16(at + 2)

    fun tag(at: Int) = String(CharArray(4) { u8(at + it).toChar() })

    /** The bytes in range, clamped to the data. */
    fun slice(at: Int, length: Int): ByteArray {
        val start = at.coerceIn(0, bytes.size)
        val end = (start.toLong() + maxOf(length, 0)).coerceAtMost(bytes.size.toLong()).toInt()
        return bytes.copyOfRange(start, end)
    }

    /** How many records of [of] bytes fit from [from], so a count read from the file cannot run a loop past the data. */
    fun fits(count: Int, of: Int, from: Int): Int {
        if (from < 0 || from > bytes.size) return 0
        return minOf(count, (bytes.size - from) / maxOf(of, 1)).coerceAtLeast(0)
    }
}

class FontWriter(initial: ByteArray = ByteArray(0)) {
    private var data = initial.copyOf()
    var size = initial.size
        private set

    private fun room(more: Int) {
        if (size + more > data.size) data = data.copyOf(maxOf(64, data.size * 2, size + more))
    }

    fun u8(v: Int) {
        room(1)
        data[size++] = v.toByte()
    }

    fun u16(v: Int) {
        u8(v shr 8)
        u8(v)
    }

    fun u24(v: Int) {
        u8(v shr 16)
        u16(v)
    }

    fun u32(v: Int) {
        u16(v shr 16)
        u16(v)
    }

    fun tag(t: String) = repeat(4) { u8(t.getOrElse(it) { ' ' }.code) }

    fun append(more: ByteArray) {
        room(more.size)
        more.copyInto(data, size)
        size += more.size
    }

    fun pad(to: Int) {
        while (size % to != 0) u8(0)
    }

    fun set16(at: Int, v: Int) {
        data[at] = (v shr 8).toByte()
        data[at + 1] = v.toByte()
    }

    fun set32(at: Int, v: Int) {
        set16(at, v shr 16)
        set16(at + 2, v)
    }

    fun toByteArray(): ByteArray = data.copyOf(size)
}

sealed class FontSubsetException(message: String) : Exception(message) {
    class Unreadable : FontSubsetException("unreadable")
    class Unsupported(what: String) : FontSubsetException(what)
    class TooLarge : FontSubsetException("font too large")
}

/** dt-ios SFNTFont: one font's tables, read from a TrueType or OpenType file (the first face of a collection) or WOFF. */
class SfntFont(val version: Int, val tables: Map<String, ByteArray>) {
    fun table(tag: String) = tables[tag]?.let(::FontBytes)

    val glyphCount get() = table("maxp")?.u16(4) ?: 0

    val isCff get() = "CFF " in tables || "CFF2" in tables

    /** Directory order: tags sorted, as the sfnt directory must be. */
    val tags get() = tables.keys.sorted()

    /** The sfnt file, tables 4-byte aligned, checksums and head.checkSumAdjustment set. */
    fun data(): ByteArray {
        val tags = tags
        val tables = tables.toMutableMap()
        tables["head"]?.takeIf { it.size >= 12 }?.let { head -> tables["head"] = head.copyOf().also { it.fill(0, 8, 12) } }
        val out = FontWriter()
        out.u32(version)
        out.u16(tags.size)
        val power = Integer.highestOneBit(maxOf(tags.size, 1))
        out.u16(power * 16)
        out.u16(Integer.numberOfTrailingZeros(power))
        out.u16(tags.size * 16 - power * 16)
        var offset = 12 + tags.size * 16
        for (tag in tags) {
            val table = tables.getValue(tag)
            out.tag(tag)
            out.u32(checksum(table))
            out.u32(offset)
            out.u32(table.size)
            offset += (table.size + 3) and 3.inv()
        }
        var headAt: Int? = null
        for (tag in tags) {
            if (tag == "head") headAt = out.size
            out.append(tables.getValue(tag))
            out.pad(4)
        }
        if (headAt != null) out.set32(headAt + 8, 0xB1B0AFBA.toInt() - checksum(out.toByteArray()))
        return out.toByteArray()
    }

    companion object {
        /** Throws for a file that is not a font. */
        fun read(data: ByteArray): SfntFont {
            val sfnt = try {
                FontEngine.decode(data)
            } catch (_: FontFormatException) {
                throw FontSubsetException.Unreadable()
            }
            val file = FontBytes(sfnt)
            val base = if (file.tag(0) == "ttcf") file.u32(12) else 0
            val version = file.u32(base)
            if (version != 0x10000 && file.tag(base) != "OTTO" && file.tag(base) != "true") throw FontSubsetException.Unreadable()
            val tables = HashMap<String, ByteArray>()
            for (i in 0 until file.fits(file.u16(base + 4), 16, base + 12)) {
                val at = base + 12 + i * 16
                val offset = file.u32(at + 8)
                val length = file.u32(at + 12)
                if (offset < 0 || length < 0 || offset.toLong() + length > file.size) throw FontSubsetException.Unreadable()
                tables[file.tag(at)] = file.slice(offset, length)
            }
            if ("head" !in tables || "maxp" !in tables) throw FontSubsetException.Unreadable()
            return SfntFont(version, tables)
        }

        fun checksum(bytes: ByteArray): Int {
            val file = FontBytes(bytes)
            var sum = 0
            for (at in bytes.indices step 4) sum += file.u32(at)
            return sum
        }

        /** WOFF 1.0 around the sfnt: each table zlib-compressed where that is smaller, no metadata block. */
        fun woff(sfnt: ByteArray): ByteArray {
            class Table(val record: Int, val length: Int, val data: ByteArray)
            fun padded(length: Int) = (length + 3) and 3.inv()
            val file = FontBytes(sfnt)
            val count = file.u16(4)
            val tables = List(count) { i ->
                val record = 12 + i * 16
                val length = file.u32(record + 12)
                val raw = file.slice(file.u32(record + 8), length)
                val packed = zlib(raw)
                Table(record, length, if (packed.size < length) packed else raw)
            }
            val head = 44 + count * 20
            val out = FontWriter()
            out.u32(0x774F4646)
            out.u32(file.u32(0))
            out.u32(head + tables.sumOf { padded(it.data.size) })
            out.u16(count)
            out.u16(0)
            out.u32(12 + count * 16 + tables.sumOf { padded(it.length) })
            repeat(6) { out.u32(0) }
            var at = head
            for (table in tables) {
                out.append(file.slice(table.record, 4))
                out.u32(at)
                out.u32(table.data.size)
                out.u32(table.length)
                out.u32(file.u32(table.record + 4))
                at += padded(table.data.size)
            }
            for (table in tables) {
                out.append(table.data)
                out.pad(4)
            }
            return out.toByteArray()
        }

        private fun zlib(bytes: ByteArray): ByteArray {
            val deflater = Deflater(Deflater.BEST_COMPRESSION)
            val out = ByteArrayOutputStream()
            DeflaterOutputStream(out, deflater).use { it.write(bytes) }
            deflater.end()
            return out.toByteArray()
        }
    }
}

/** What the tool shows of a font: names, glyph count, tables. */
class FontSubsetFacts(font: SfntFont) {
    private val named = font.tables["name"]?.let {
        try {
            FontEngine.names(it, 0, it.size)
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }.orEmpty()
    val family = named[16] ?: named[1] ?: ""
    val style = named[17] ?: named[2] ?: "Regular"
    val glyphCount = font.glyphCount
    val tables = font.tags
}
