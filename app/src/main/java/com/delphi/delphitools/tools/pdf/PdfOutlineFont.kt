package com.delphi.delphitools.tools.pdf

import java.io.ByteArrayOutputStream
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.roundToInt

/** A path operator in glyph units: 'M' x y, 'L' x y, 'C' x1 y1 x2 y2 x y; every contour closes. */
class PdfPathOp(val command: Char, val points: DoubleArray)

/** The drawing of [text], y up from the baseline, [scale] units to the em. */
class PdfGlyph(val text: String, val advance: Double, val path: List<PdfPathOp>, val scale: Double = UNITS) {
    companion object {
        const val UNITS = 1000.0
    }
}

/**
 * A subset font built from outlines as stamps ask for text: a CID-keyed CFF font in a Type0 font, a glyph for each
 * piece of text, with a ToUnicode map. The outlines are the platform's, so any script and any font it draws embeds.
 */
class PdfOutlineFont(private val draw: (String) -> PdfGlyph) {
    private val ids = LinkedHashMap<String, Int>()
    private val glyphs = mutableListOf<PdfGlyph>()

    val isEmpty get() = glyphs.isEmpty()

    private fun glyph(piece: String): Pair<Int, PdfGlyph> {
        val id = ids.getOrPut(piece) {
            glyphs.add(draw(piece))
            glyphs.size
        }
        return id to glyphs[id - 1]
    }

    /** At [size], in points. */
    fun width(text: String, size: Double): Double = pieces(text).sumOf { piece -> glyph(piece).second.let { it.advance / it.scale } } * size

    /** The operators that show [text] inside a text object, with [name] the font's resource. */
    fun show(text: String, name: String, size: Double): String = buildString {
        var scale = 0.0
        for (piece in pieces(text)) {
            val (id, glyph) = glyph(piece)
            if (glyph.scale != scale) {
                scale = glyph.scale
                append("/$name ${PdfSerialiser.real(size * PdfGlyph.UNITS / scale)} Tf ")
            }
            append("<${hex(id)}> Tj ")
        }
    }

    /** The Type0 font dictionary; [add] stores an indirect object. */
    fun dictionary(add: (Any?) -> PdfRef): PdfDict {
        val points = glyphs.flatMap { it.path }.flatMap { op -> op.points.toList().chunked(2) }
        val box = if (points.isEmpty()) listOf(0, 0, 0, 0) else listOf(
            points.minOf { it[0] }.roundToInt(), points.minOf { it[1] }.roundToInt(), points.maxOf { it[0] }.roundToInt(), points.maxOf { it[1] }.roundToInt(),
        )
        val file = add(PdfStream(linkedMapOf("Subtype" to PdfName("CIDFontType0C"), "Filter" to PdfName("FlateDecode")), PdfFilters.deflate(cff(glyphs, box))))
        val descriptor = add(
            linkedMapOf(
                "Type" to PdfName("FontDescriptor"), "FontName" to PdfName(NAME), "Flags" to 4, "FontBBox" to box, "ItalicAngle" to 0,
                "Ascent" to box[3], "Descent" to box[1], "CapHeight" to 700, "StemV" to 80, "FontFile3" to file,
            ),
        )
        val descendant = add(
            linkedMapOf(
                "Type" to PdfName("Font"), "Subtype" to PdfName("CIDFontType0"), "BaseFont" to PdfName(NAME),
                "CIDSystemInfo" to linkedMapOf("Registry" to PdfString("Adobe".toByteArray()), "Ordering" to PdfString("Identity".toByteArray()), "Supplement" to 0),
                "FontDescriptor" to descriptor, "W" to listOf(1, glyphs.map { it.advance.roundToInt() }),
            ),
        )
        val unicode = add(PdfStream(linkedMapOf("Filter" to PdfName("FlateDecode")), PdfFilters.deflate(toUnicode().toByteArray(Charsets.ISO_8859_1))))
        return linkedMapOf(
            "Type" to PdfName("Font"), "Subtype" to PdfName("Type0"), "BaseFont" to PdfName(NAME), "Encoding" to PdfName("Identity-H"),
            "DescendantFonts" to listOf(descendant), "ToUnicode" to unicode,
        )
    }

    private fun toUnicode() = buildString {
        append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
        append("/CIDSystemInfo <</Registry (Adobe) /Ordering (UCS) /Supplement 0>> def\n/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
        append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
        glyphs.withIndex().chunked(100).forEach { block ->
            append("${block.size} beginbfchar\n")
            // 512 byte limit, iso 32000
            for ((index, glyph) in block) append("<${hex(index + 1)}> <${glyph.text.take(256).map { hex(it.code) }.joinToString("")}>\n")
            append("endbfchar\n")
        }
        append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
    }

    companion object {
        private const val NAME = "DTSTMP+DTStamp"

        // hebrew to myanmar, khmer, mongolian, indic
        private val joining = listOf(0x0590..0x109F, 0x1780..0x18AF, 0x1A00..0x1CFF, 0xA800..0xABFF, 0xFB1D..0xFDFF, 0xFE70..0xFEFE, 0x10800..0x11FFF, 0x1E800..0x1EFFF)

        /** [text] in the parts that draw alone: its characters, or all of it when its script joins or reorders them. */
        fun pieces(text: String): List<String> {
            if (text.isEmpty()) return emptyList()
            if (text.codePoints().anyMatch { code -> joining.any { code in it } }) return listOf(text)
            val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
            return generateSequence(breaks.first()) { breaks.next().takeIf { it != BreakIterator.DONE } }.zipWithNext { from, to -> text.substring(from, to) }.toList()
        }

        private fun hex(value: Int) = value.toString(16).uppercase().padStart(4, '0')

        /** A CID-keyed CFF font of an empty notdef and [glyphs], CIDs in order (Adobe Technical Note 5176). */
        internal fun cff(glyphs: List<PdfGlyph>, box: List<Int>): ByteArray {
            val count = glyphs.size + 1
            val head = byteArrayOf(1, 0, 4, 4) + index(listOf(NAME.toByteArray()))
            val strings = index(listOf("Adobe".toByteArray(), "Identity".toByteArray())) + index(emptyList())
            val charset = byteArrayOf(2) + u16(1) + u16(maxOf(0, count - 2))
            val select = byteArrayOf(3) + u16(1) + u16(0) + byteArrayOf(0) + u16(count)
            val charStrings = index(listOf(byteArrayOf(14)) + glyphs.map(::charString))
            // fixed-width offsets keep its size
            fun top(charsetAt: Int, selectAt: Int, charStringsAt: Int, arrayAt: Int) = index(
                listOf(
                    number(391) + number(392) + number(0) + byteArrayOf(12, 30) +
                        box.map(::number).fold(ByteArray(0), ByteArray::plus) + byteArrayOf(5) +
                        number(count) + byteArrayOf(12, 34) +
                        offset(charsetAt) + byteArrayOf(15) + offset(selectAt) + byteArrayOf(12, 37) +
                        offset(charStringsAt) + byteArrayOf(17) + offset(arrayAt) + byteArrayOf(12, 36),
                ),
            )
            val charsetAt = head.size + top(0, 0, 0, 0).size + strings.size
            val selectAt = charsetAt + charset.size
            val charStringsAt = selectAt + select.size
            val privateAt = charStringsAt + charStrings.size
            // default width zero
            val private = number(0) + byteArrayOf(20)
            val array = index(listOf(number(private.size) + offset(privateAt) + byteArrayOf(18)))
            return head + top(charsetAt, selectAt, charStringsAt, privateAt + private.size) + strings + charset + select + charStrings + private + array
        }

        private fun charString(glyph: PdfGlyph): ByteArray {
            val out = ByteArrayOutputStream()
            var x = 0
            var y = 0
            var width: Int? = glyph.advance.roundToInt()
            for (op in glyph.path) {
                width?.let { out.write(number(it)) }
                width = null
                for (i in op.points.indices step 2) {
                    val nextX = op.points[i].roundToInt()
                    val nextY = op.points[i + 1].roundToInt()
                    out.write(number(nextX - x))
                    out.write(number(nextY - y))
                    x = nextX
                    y = nextY
                }
                out.write(
                    when (op.command) {
                        'M' -> 21
                        'L' -> 5
                        else -> 8
                    },
                )
            }
            width?.let { out.write(number(it)) }
            out.write(14)
            return out.toByteArray()
        }

        private fun u16(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())

        private fun number(value: Int): ByteArray = when {
            abs(value) <= 107 -> byteArrayOf((value + 139).toByte())
            value in 108..1131 -> byteArrayOf(((value - 108 shr 8) + 247).toByte(), (value - 108).toByte())
            value in -1131..-108 -> byteArrayOf(((-value - 108 shr 8) + 251).toByte(), (-value - 108).toByte())
            else -> byteArrayOf(28) + u16(value.coerceIn(-32768, 32767))
        }

        private fun offset(value: Int) = byteArrayOf(29, (value shr 24).toByte(), (value shr 16).toByte(), (value shr 8).toByte(), value.toByte())

        private fun index(items: List<ByteArray>): ByteArray {
            if (items.isEmpty()) return u16(0)
            val out = ByteArrayOutputStream()
            out.write(u16(items.size))
            out.write(4)
            var at = 1
            for (size in listOf(0) + items.map { it.size }) {
                at += size
                out.write(offset(at), 1, 4)
            }
            items.forEach { out.write(it) }
            return out.toByteArray()
        }
    }
}
