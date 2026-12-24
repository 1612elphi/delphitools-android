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
        assertEquals(mapOf(0x41 to 1, 0x42 to 2, 0x43 to 3, 0x61 to 5), s.glyphMap(FontBytes(cmap.toByteArray()), 0))
    }

    private fun map(font: SfntFont) = s.glyphMap(font.table("cmap")!!, 0)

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
