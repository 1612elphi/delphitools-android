package com.delphi.delphitools.tools.typography

/** The web's `selection.ts` and `cmap.ts`: what a selection asks for, what the font maps, and the CSS that goes with the subset. */
object FontSubsetSelection {
    private const val LAST_CODE = 0x10FFFF

    class Preset(val id: String, val label: String, val range: IntRange)

    val presets = listOf(
        Preset("basic-latin", "Basic Latin", 0x0000..0x007F),
        Preset("latin-1", "Latin-1 Supplement", 0x0080..0x00FF),
        Preset("latin-ext-a", "Latin Extended-A", 0x0100..0x017F),
        Preset("punctuation", "General Punctuation", 0x2000..0x206F),
        Preset("greek", "Greek", 0x0370..0x03FF),
        Preset("cyrillic", "Cyrillic", 0x0400..0x04FF),
        Preset("currency", "Currency", 0x20A0..0x20CF),
        Preset("digits", "Digits", 0x0030..0x0039),
    )

    /** TTF and OTF are both the bare sfnt; OTF of a TrueType font carries glyf, TTF of a CFF font cannot be had. */
    enum class Format(val label: String, val ext: String, val css: String) {
        Woff2("WOFF2", "woff2", "woff2"),
        Woff("WOFF", "woff", "woff"),
        Ttf("TTF", "ttf", "truetype"),
        Otf("OTF", "otf", "opentype"),
    }

    class Ranges(val ranges: List<IntRange>, val invalid: List<String>)

    private val separators = Regex("[,\\s]+")
    private val token = Regex("(?:U\\+)?([0-9A-F]{1,6}|[0-9A-F]{0,5}\\?{1,6})(?:-(?:U\\+)?([0-9A-F]{1,6}))?", RegexOption.IGNORE_CASE)

    /** Ranges as CSS unicode-range writes them (`U+0000-00FF, U+20AC, U+4??`); `U+` may be left out. */
    fun parseRanges(input: String): Ranges {
        val ranges = ArrayList<IntRange>()
        val invalid = ArrayList<String>()
        for (word in input.split(separators).filter { it.isNotEmpty() }) {
            val range = token.matchEntire(word)?.let { match ->
                val first = match.groupValues[1]
                val last = match.groupValues[2]
                val wild = '?' in first
                val start = first.replace('?', '0').toInt(16)
                val end = if (wild) first.replace('?', 'F').toInt(16) else if (last.isNotEmpty()) last.toInt(16) else start
                (start..end).takeUnless { wild && last.isNotEmpty() || first.length > 6 || start > end || end > LAST_CODE }
            }
            if (range == null) invalid += word else ranges += range
        }
        return Ranges(ranges, invalid)
    }

    /** The code points of a text, controls left out. */
    fun textCodes(text: String): IntArray = text.codePoints().filter { Character.getType(it).toByte() != Character.CONTROL }.toArray()

    /** Sorted, with overlapping and touching ranges joined. */
    fun mergeRanges(ranges: List<IntRange>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (range in ranges.sortedBy { it.first }) {
            val prev = out.lastOrNull()
            if (prev != null && range.first <= prev.last + 1) out[out.lastIndex] = prev.first..maxOf(prev.last, range.last) else out += range
        }
        return out
    }

    /** Everything the text, the picked presets and the custom ranges ask for. */
    fun selectedRanges(text: String, presets: Set<String>, custom: List<IntRange>): List<IntRange> =
        mergeRanges(textCodes(text).distinct().map { it..it } + this.presets.filter { it.id in presets }.map { it.range } + custom)

    /** The selected code points the font maps to a glyph, ascending; [cmap] holds code point to glyph id. */
    fun keptCodes(ranges: List<IntRange>, cmap: Map<Int, Int>): List<Int> {
        val merged = mergeRanges(ranges)
        val kept = ArrayList<Int>()
        var at = 0
        for (code in cmap.keys.sorted()) {
            while (at < merged.size && merged[at].last < code) at++
            if (at == merged.size) break
            if (code >= merged[at].first && cmap[code] != 0) kept += code
        }
        return kept
    }

    fun unicodeRange(ranges: List<IntRange>): String =
        mergeRanges(ranges).joinToString(", ") { if (it.first == it.last) "U+%04X".format(it.first) else "U+%04X-%04X".format(it.first, it.last) }

    private val fontExtension = Regex("\\.(ttf|otf|woff2?)$", RegexOption.IGNORE_CASE)

    fun stem(fileName: String) = fontExtension.replace(fileName, "")

    class Face(
        val family: String,
        val file: String,
        val format: Format,
        val style: FaceStyle,
        val ranges: List<IntRange>,
    )

    private fun quoted(text: String) = text.replace("\\", "\\\\").replace("'", "\\'")

    fun fontFaceCss(face: Face): String = listOfNotNull(
        "@font-face {",
        "  font-family: '${quoted(face.family)}';",
        "  src: url('${quoted(face.file)}') format('${face.format.css}');",
        "  font-weight: ${face.style.weight};",
        face.style.stretch?.let { "  font-stretch: $it;" },
        "  font-style: ${if (face.style.italic) "italic" else "normal"};",
        "  font-display: swap;",
        "  unicode-range: ${unicodeRange(face.ranges)};",
        "}",
    ).joinToString("\n")

    /**
     * Code point to glyph id from the Unicode subtables of a cmap table, format 12 over format 4; unmapped code points are left out.
     */
    fun glyphMap(cmap: FontBytes): Map<Int, Int> {
        var best = 0
        var bestFormat = 0
        for (i in 0 until cmap.fits(cmap.u16(2), 8, 4)) {
            val at = 4 + i * 8
            val platform = cmap.u16(at)
            val encoding = cmap.u16(at + 2)
            val offset = cmap.u32(at + 4)
            val format = cmap.u16(offset)
            val unicode = platform == 0 || platform == 3 && (encoding == 1 || encoding == 10)
            if (unicode && (format == 4 || format == 12) && format > bestFormat) {
                best = offset
                bestFormat = format
            }
        }
        return if (bestFormat == 0) emptyMap() else subtableMap(cmap, best)
    }

    /** One format 4 or format 12 subtable's mappings; other formats map nothing. */
    fun subtableMap(view: FontBytes, offset: Int): Map<Int, Int> {
        val map = HashMap<Int, Int>()
        val format = view.u16(offset)
        if (format == 12) {
            // bounds overlapping groups
            var budget = LAST_CODE + 1
            for (i in 0 until view.fits(view.u32(offset + 12), 12, offset + 16)) {
                val at = offset + 16 + i * 12
                val first = view.u32(at)
                val glyph = view.u32(at + 8)
                if (first < 0 || glyph !in 0..0xFFFF) continue
                // glyph ids are 16-bit
                val last = minOf(view.u32(at + 4), LAST_CODE, first + 0xFFFF - glyph)
                if (last < first) continue
                budget -= last - first + 1
                if (budget < 0) break
                for (code in first..last) map[code] = glyph + code - first
            }
            return map
        }
        if (format != 4) return map
        val segments = view.u16(offset + 6) / 2
        val ends = offset + 14
        val starts = ends + segments * 2 + 2
        val deltas = starts + segments * 2
        val rangeOffsets = deltas + segments * 2
        // bounds crafted segment counts
        var budget = 0x20000
        for (i in 0 until view.fits(segments, 2, ends)) {
            val end = view.u16(ends + i * 2)
            val start = view.u16(starts + i * 2)
            val delta = view.u16(deltas + i * 2)
            val at = rangeOffsets + i * 2
            val rangeOffset = view.u16(at)
            if (start == 0xFFFF || start > end) continue
            budget -= end - start + 1
            if (budget < 0) break
            for (code in start..end) {
                val glyph = if (rangeOffset == 0) {
                    (code + delta) and 0xFFFF
                } else {
                    val index = view.u16(at + rangeOffset + (code - start) * 2)
                    if (index != 0) (index + delta) and 0xFFFF else 0
                }
                if (glyph != 0) map[code] = glyph
            }
        }
        return map
    }

    /** The @font-face descriptors. */
    data class FaceStyle(val weight: String, val stretch: String?, val italic: Boolean)

    /** OS/2 usWeightClass, or the wght axis range of a variable font; the wdth axis as a stretch range; the italic bit of fsSelection. */
    fun faceStyle(font: SfntFont): FaceStyle {
        val axes = HashMap<String, Pair<String, String>>()
        font.table("fvar")?.let { fvar ->
            val first = fvar.u16(4)
            val size = fvar.u16(10)
            for (i in 0 until if (size > 0) fvar.fits(fvar.u16(8), size, first) else 0) {
                val at = first + i * size
                axes[fvar.tag(at)] = number(fvar.u32(at + 4) / 65536.0) to number(fvar.u32(at + 12) / 65536.0)
            }
        }
        val os2 = font.table("OS/2")
        val weight = os2?.u16(4) ?: 0
        return FaceStyle(
            weight = axes["wght"]?.let { (low, high) -> "$low $high" } ?: "${if (weight != 0) weight else 400}",
            stretch = axes["wdth"]?.let { (low, high) -> "$low% $high%" },
            italic = os2 != null && os2.u16(62) and 1 == 1,
        )
    }

    // as javascript prints it
    private fun number(value: Double) = if (value == Math.rint(value)) "${value.toLong()}" else "$value"
}
