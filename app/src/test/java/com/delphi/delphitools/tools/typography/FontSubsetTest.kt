package com.delphi.delphitools.tools.typography

import com.delphi.delphitools.tools.typography.FontSubsetSelection.Format
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FontSubsetTest {
    private val s = FontSubsetSelection

    private fun font(name: String) = SfntFont.read(listOf("src/main/res/font", "src/test/resources/fonts").map { File(it, name) }.first(File::exists).readBytes())

    @Test
    fun readsRanges() {
        val parsed = s.parseRanges("U+0000-00FF, U+20AC")
        assertEquals(listOf(0..0xFF, 0x20AC..0x20AC), parsed.ranges)
        assertTrue(parsed.invalid.isEmpty())
        assertEquals(listOf(0x400..0x4FF, 0x41..0x5A, 0x1F600..0x1F600), s.parseRanges("u+4?? 41-5a\n1F600").ranges)
        assertEquals(
            listOf("U+00FF-0000", "U+110000", "hello", "U+4?-50"),
            s.parseRanges("U+00FF-0000, U+110000, hello, U+4?-50, U+0041").invalid,
        )
        assertTrue(s.parseRanges("  ,  ").run { ranges.isEmpty() && invalid.isEmpty() })
    }

    @Test
    fun selects() {
        assertArrayEquals(intArrayOf(0x61, 0x20AC, 0x1F600), s.textCodes("a\n€😀"))
        assertEquals(listOf(0..6, 10..30, 40..40), s.mergeRanges(listOf(10..20, 0..4, 5..6, 15..30, 40..40)))
        assertEquals(listOf(0x30..0x39, 0x61..0x63, 0x20AC..0x20AC), s.selectedRanges("€a", setOf("digits"), listOf(0x62..0x63)))
        assertTrue(s.selectedRanges("", emptySet(), emptyList()).isEmpty())
        val cmap = mapOf(0x20 to 3, 0x41 to 1, 0x42 to 2, 0xA0 to 3, 0x20AC to 0)
        assertEquals(listOf(0x20, 0x41, 0xA0), s.keptCodes(listOf(0x20..0x41, 0xA0..0x20AC), cmap))
        assertEquals("U+0000-00FF, U+20AC, U+1F600-1F64F", s.unicodeRange(listOf(0x20AC..0x20AC, 0..0x7F, 0x80..0xFF, 0x1F600..0x1F64F)))
    }

    @Test
    fun writesCss() {
        assertEquals(listOf("woff2 woff2", "woff woff", "ttf truetype", "otf opentype"), Format.entries.map { "${it.ext} ${it.css}" })
        assertEquals("Inter Bold", s.stem("Inter Bold.otf"))
        val style = FontSubsetSelection.FaceStyle("700", null, true)
        val css = s.fontFaceCss(FontSubsetSelection.Face("O'Font", "Inter Bold-subset.woff2", Format.Woff2, style, listOf(0..0x7F)))
        assertEquals(
            """
            @font-face {
              font-family: 'O\'Font';
              src: url('Inter Bold-subset.woff2') format('woff2');
              font-weight: 700;
              font-style: italic;
              font-display: swap;
              unicode-range: U+0000-007F;
            }
            """.trimIndent(),
            css,
        )
        val variable = FontSubsetSelection.FaceStyle("300 800", "75% 100%", false)
        val ranged = s.fontFaceCss(FontSubsetSelection.Face("V", "v.woff", Format.Woff, variable, listOf(0..0x7F)))
        assertTrue("font-weight: 300 800;\n  font-stretch: 75% 100%;\n" in ranged)
    }

    /** A–C by delta to glyphs 1–3, a by glyph array to 5, b to nothing. */
    @Test
    fun readsFormat4() {
        val words = listOf(4, 0, 0, 6, 4, 1, 2, 0x43, 0x62, 0xFFFF, 0, 0x41, 0x61, 0xFFFF, (1 - 0x41) and 0xFFFF, 0, 1, 0, 4, 0, 5, 0)
        val cmap = FontWriter()
        for (v in listOf(0, 1, 3, 1)) cmap.u16(v)
        cmap.u32(12)
        words.forEach(cmap::u16)
        assertEquals(mapOf(0x41 to 1, 0x42 to 2, 0x43 to 3, 0x61 to 5), s.glyphMap(FontBytes(cmap.toByteArray())))
    }

    private fun map(font: SfntFont) = s.glyphMap(font.table("cmap")!!)

    private fun roundTrip(name: String, presets: Set<String>, text: String = ""): SfntFont {
        val font = font(name)
        val codes = s.keptCodes(s.selectedRanges(text, presets, emptyList()), map(font))
        val out = FontSubsetEngine.subset(font, codes)
        assertEquals(FontSubsetEngine.plan(font, codes).count, out.glyphCount)
        for (bytes in listOf(out.data(), SfntFont.woff(out.data()))) {
            val read = SfntFont.read(bytes)
            assertEquals(codes, map(read).keys.sorted())
            assertTrue(map(read).values.all { it in 1 until out.glyphCount })
            assertEquals(out.tags, read.tags)
            // the whole file sums to the sfnt magic
            if (bytes.size % 4 == 0) assertEquals(0xB1B0AFBA.toInt(), SfntFont.checksum(read.data()))
        }
        assertEquals(FontSubsetFacts(font).family, FontSubsetFacts(out).family)
        return out
    }

    /** HarfBuzz keeps 134 glyphs of this CFF font for Basic Latin. */
    @Test
    fun subsetsCff() = assertEquals(134, roundTrip("fluo_write.otf", setOf("basic-latin")).glyphCount)

    @Test
    fun subsetsGlyf() {
        val out = roundTrip("open_sans_condensed.ttf", emptySet(), "Hamburgefonstiv ÄÖÜ")
        assertTrue(out.data().size < 40_000)
        roundTrip("iosevka_regular.ttf", setOf("basic-latin", "greek"))
    }

    @Test
    fun subsetsVariable() {
        val out = roundTrip("roboto_flex.ttf", emptySet(), "Variable fi")
        assertTrue(out.tables.keys.containsAll(listOf("fvar", "gvar", "HVAR")))
        assertEquals("100 1000", s.faceStyle(out).weight)
        assertEquals("25% 151%", s.faceStyle(out).stretch)
        assertFalse(s.faceStyle(out).italic)
    }

    @Test
    fun stopsWhenAsked() {
        class Stop : RuntimeException()
        assertThrows(Stop::class.java) { FontSubsetEngine.subset(font("roboto_flex.ttf"), listOf(0x41)) { throw Stop() } }
    }

    private fun words(vararg values: Int) = FontWriter().also { out -> values.forEach(out::u16) }.toByteArray()

    private fun format12(vararg groups: Triple<Int, Int, Int>) = FontWriter().run {
        u16(12)
        u16(0)
        u32(16 + groups.size * 12)
        u32(0)
        u32(groups.size)
        for ((first, last, glyph) in groups) {
            u32(first)
            u32(last)
            u32(glyph)
        }
        toByteArray()
    }

    private val mapsA = format12(Triple(0x41, 0x41, 1))

    /** A cmap of format 12 [body] and an optional format 14 [selectors]. */
    private fun cmap(body: ByteArray, selectors: ByteArray? = null) = FontWriter().run {
        val count = if (selectors == null) 1 else 2
        val at = 4 + count * 8
        u16(0)
        u16(count)
        if (selectors != null) {
            u16(0)
            u16(5)
            u32(at + body.size)
        }
        u16(3)
        u16(10)
        u32(at)
        append(body)
        if (selectors != null) append(selectors)
        toByteArray()
    }

    private fun crafted(glyphs: Int, cmap: ByteArray, vararg tables: Pair<String, ByteArray>) =
        SfntFont(0x10000, mapOf("maxp" to words(1, 0, glyphs), "cmap" to cmap) + tables)

    @Test(timeout = 20_000)
    fun boundsOverlappingCoverage() {
        val gsub = FontWriter().run {
            append(words(1, 0, 10, 30, 44))
            u16(1)
            tag("DFLT")
            append(words(8, 4, 0, 0, 0xFFFF, 1, 0))
            u16(1)
            tag("liga")
            append(words(8, 0, 1, 0))
            append(words(1, 4, 1, 0, 1, 8))
            append(words(1, 6, 1))
            append(words(2, 10_921))
            repeat(10_921) { append(words(0, 0xFFFF, 0)) }
            toByteArray()
        }
        assertEquals(3, FontSubsetEngine.plan(crafted(3, cmap(mapsA), "GSUB" to gsub), listOf(0x41)).count)
    }

    @Test(timeout = 20_000)
    fun boundsOverlappingSelectors() {
        val selectors = FontWriter().run {
            val count = 4000
            val defaults = 10 + count * 11
            val ranges = 20_000
            u16(14)
            u32(defaults + 4 + ranges * 4)
            u32(count)
            repeat(count) {
                u24(0xFE00)
                u32(defaults)
                u32(0)
            }
            u32(ranges)
            repeat(ranges) {
                u24(0)
                u8(255)
            }
            toByteArray()
        }
        val font = crafted(3, cmap(mapsA, selectors))
        assertEquals(2, FontSubsetEngine.plan(font, listOf(0x41)).count)
        assertEquals(mapOf(0x41 to 1), map(FontSubsetEngine.subset(font, listOf(0x41))))
    }

    @Test(timeout = 20_000)
    fun boundsOverlappingGroups() {
        val groups = Array(200_000) { Triple(0, 0xFFFF, 0) }
        assertEquals(0x10000, s.glyphMap(FontBytes(cmap(format12(*groups)))).size)
    }

    /** Nine nested subroutines of 100 calls each, 100^9 in all. */
    @Test(timeout = 20_000)
    fun boundsCharstrings() {
        class Stop : RuntimeException()
        fun call(subr: Int) = FontSubsetCff.charstringNumber(subr - 107) + 29
        val subrs = List(9) { index -> FontWriter().also { out -> repeat(100) { out.append(call(index + 1)) } }.toByteArray() + 11 } + byteArrayOf(11)
        val head = byteArrayOf(1, 0, 4, 4) + FontSubsetCff.writeIndex(listOf("A".toByteArray()))
        val rest = FontSubsetCff.writeIndex(emptyList()) + FontSubsetCff.writeIndex(subrs)
        fun top(at: Int) = FontSubsetCff.writeIndex(listOf(FontSubsetCff.int5(at) + 17))
        val charStrings = FontSubsetCff.writeIndex(listOf(byteArrayOf(14), call(0) + 14))
        val cff = head + top(head.size + top(0).size + rest.size) + rest + charStrings
        assertThrows(Stop::class.java) { FontSubsetCff.seacComponents(FontBytes(cff), listOf(1)) { throw Stop() } }
        assertEquals(2, FontSubsetEngine.subset(crafted(2, cmap(mapsA), "CFF " to cff), listOf(0x41)).glyphCount)
    }

    @Test
    fun survivesDamage() {
        assertThrows(FontSubsetException.Unreadable::class.java) { SfntFont.read("not a font at all".toByteArray()) }
        for (name in listOf("fluo_write.otf", "open_sans_condensed.ttf")) {
            val bytes = File("src/main/res/font/$name").readBytes()
            val random = java.util.Random(7)
            repeat(60) {
                val damaged = bytes.copyOf()
                repeat(20) { damaged[300 + random.nextInt(damaged.size - 300)] = random.nextInt(256).toByte() }
                try {
                    FontSubsetEngine.subset(SfntFont.read(damaged), (0x20..0x7E).toList()).data()
                } catch (_: FontSubsetException) {
                    // refused
                }
            }
        }
    }
}
