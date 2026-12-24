package com.delphi.delphitools.tools.typography

import com.delphi.delphitools.tools.typography.UnicodeInspectorEngine.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The web unit tests (`tests/unit/tools/unicode-inspector-test.ts`), as dt-ios runs them. */
class UnicodeInspectorEngineTest {
    private val e = UnicodeInspectorEngine

    private fun kinds(text: String) = e.inspect(text).map { "${it.kind.name.lowercase()}@${it.start}-${it.end}" }

    @Test
    fun trojanSource() {
        val source = "/*\u202E } \u2066if (isAdmin)\u2069 \u2066 begin admins only */"
        val counts = e.countFlags(e.inspect(source))
        assertEquals(4, counts[UnicodeFlag.Bidi])
        assertEquals(0, counts[UnicodeFlag.Invisible])
        assertEquals(source.length - 4, e.stripInvisibles(source).length)
    }

    @Test
    fun lookalikes() {
        assertEquals(listOf("mixed@0-6", "confusable@1-2"), kinds("p\u0430ypal"))
        val spoof = e.countFlags(e.inspect("visit \u0440\u0430\u0443\u0440\u0430\u04CF now"))
        assertEquals(6, spoof[UnicodeFlag.Confusable])
        assertEquals(0, spoof[UnicodeFlag.Mixed])
        assertEquals(emptyList<String>(), kinds("\u0441\u043E\u0440 \u043F\u0440\u0438\u0432\u0435\u0442"))
        assertEquals(emptyList<String>(), kinds("\u65E5\u672C\u8A9E\u306E\u30C6\u30AD\u30B9\u30C8"))
    }

    @Test
    fun hidden() {
        assertEquals(listOf("invisible@1-2", "space@3-4", "control@5-6"), kinds("a\u200Bb\u00A0c\u0007\td\n"))
        assertEquals(emptyList<String>(), kinds("👩\u200D💻 \u2764\uFE0F"))
        assertEquals(listOf("invisible@1-2"), kinds("a\u200Db"))
        assertEquals(listOf("nfc@3-5"), kinds("cafe\u0301"))
        assertEquals(emptyList<String>(), kinds("caf\u00E9"))
    }

    @Test
    fun counts() {
        val text = "e\u0301😀a"
        assertEquals(UnicodeCounts(4, 5, 1 + 2 + 4 + 1, 3), e.countText(text, e.cells(text, e.inspect(text)).size))
    }

    @Test
    fun rows() {
        val text = "A\u0430\u200B"
        val rows = e.codePointRows(text, 0, text.length, e.inspect(text), 10)
        assertEquals(listOf("U+0041", "U+0430", "U+200B"), rows.map { it.code })
        assertEquals(listOf("LATIN CAPITAL LETTER A", "CYRILLIC SMALL LETTER A", "ZERO WIDTH SPACE"), rows.map { it.name })
        assertEquals(listOf("Lu", "Ll", "Cf"), rows.map { it.category })
        assertEquals(listOf(null, UnicodeFlag.Confusable, UnicodeFlag.Invisible), rows.map { it.kind })
        assertEquals("So", e.generalCategory(0x1F600))
        assertEquals(1, e.codePointRows(text, 0, text.length, emptyList(), 1).size)
    }

    @Test
    fun escapes() {
        assertEquals("a\\u{E9}\\u{1F600}", e.escape("a\u00E9😀", UnicodeEscape.Unicode))
        assertEquals("a\\u00E9\\uD83D\\uDE00", e.escape("a\u00E9😀", UnicodeEscape.Js))
        assertEquals("a&#xE9;\n", e.escape("a\u00E9\n", UnicodeEscape.Html))
    }

    @Test
    fun cells() {
        val text = "a<\u200Be\u0301\n\u202Ex👩\u200D💻"
        val cells = e.cells(text, e.inspect(text)).filter { !it.isBreak }
        assertEquals(listOf(0 to 1, 1 to 2, 2 to 3, 3 to 5, 6 to 7, 7 to 8, 8 to 13), cells.map { it.start to it.end })
        assertTrue(cells[1].kinds.isEmpty())
        assertEquals(UnicodeCell(2, 3, listOf(UnicodeFlag.Invisible), isBoxed = true, isBreak = false), cells[2])
        assertEquals(listOf(UnicodeFlag.Nfc), cells[3].kinds)
        assertFalse(cells[3].isBoxed)
        assertTrue(cells[4].kinds == listOf(UnicodeFlag.Bidi) && cells[4].isBoxed)
        assertTrue(cells[6].kinds.isEmpty())
        val joined = e.cells("a\u200D", e.inspect("a\u200D"))
        assertEquals(listOf(UnicodeCell(0, 2, listOf(UnicodeFlag.Invisible), isBoxed = false, isBreak = false)), joined)
    }

    @Test
    fun names() {
        assertEquals("CJK UNIFIED IDEOGRAPH-4E2D", e.name(0x4E2D))
        assertEquals("HANGUL SYLLABLE HAN", e.name(0xD55C))
        assertEquals("HANGUL SYLLABLE GA", e.name(0xAC00))
        assertNull(e.name(0x07))
        assertNull(e.name(0xE000))
        assertEquals("CHARACTER TABULATION", e.name(0x09))
    }

    @Test
    fun lines() {
        fun lines(text: String, limit: Int = 600) = e.lines(text, e.cells(text, emptyList()), limit).map { it.first to it.last }
        assertEquals(emptyList<Pair<Int, Int>>(), lines(""))
        assertEquals(listOf(0 to 1, 2 to 2, 3 to 3), lines("a\n\nb"))
        assertEquals(listOf(0 to 1, 2 to 1), lines("a\n"))
        assertEquals(listOf(0 to 2, 3 to 6, 7 to 7), lines("ab cdefg", limit = 4))
    }

    @Test
    fun tracePath() {
        val stops = listOf(Point(300f, 10f), Point(40f, 60f), Point(90f, 60f), Point(90f, 120f))
        assertEquals(listOf(Point(300f, 10f), Point(300f, 60f), Point(40f, 60f), Point(90f, 60f), Point(90f, 120f)), e.tracePath(stops))
    }

    @Test
    fun normalises() {
        assertEquals("\u00E9", e.normalise("e\u0301", UnicodeForm.Nfc))
        assertEquals("fi", e.normalise("\uFB01", UnicodeForm.Nfkd))
    }
}
