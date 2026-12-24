package com.delphi.delphitools.tools.typography

import java.lang.Character.UnicodeScript
import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

/** What an inspected text can hold; the web's flag names and explanations. */
enum class UnicodeFlag(val label: String, val info: String) {
    Invisible(
        "Invisible",
        "Characters that take up no space, like the Zero Width Joiner. Since they have no width, they can hide in any text.",
    ),
    Bidi(
        "Bidi Controls",
        "Control characters that change the direction that text is shown in. They can reverse the order of following text. Bidi means \"bidirectional\".",
    ),
    Space(
        "Unusual Spaces",
        "Spaces that are not the ordinary space bar ones. They may look the same but can do different things. In French, the space before an exclamation point or question marks are non-breaking spaces, meaning they won't allow a line to wrap.",
    ),
    Control("Controls", "Control codes like escape or null. Can be left over after copying from a terminal."),
    Confusable("Lookalikes", "Cyrillic or Greek letters that looks just like Latin ones, like A. May hide in spoofed web addresses."),
    Mixed(
        "Mixed Scripts",
        "Words that mix letters from more than one script. This almost never happens naturally, but is a common way to spoof website links.",
    ),
    Nfc(
        "Not NFC",
        "Some characters, like Ä, can be stored as a single character or a combination of A and ¨. They may look the same but count as different symbols.",
    );

    /** Drawn as a box when it is all a grapheme holds: it draws nothing of its own. */
    val isBoxed get() = this == Invisible || this == Bidi || this == Control
}

/** A flagged stretch of the text, in UTF-16 offsets. */
data class UnicodeMark(val start: Int, val end: Int, val kind: UnicodeFlag)

/**
 * One grapheme of the picture with the flags over it. A grapheme that draws nothing is boxed, so a bidi control no longer
 * reorders the text. A line break is drawn as one and never flagged.
 */
data class UnicodeCell(val start: Int, val end: Int, val kinds: List<UnicodeFlag>, val isBoxed: Boolean, val isBreak: Boolean)

data class UnicodeCounts(val codePoints: Int, val utf16: Int, val utf8: Int, val graphemes: Int)

/** [shown] stands for the character when it draws nothing. */
data class CodePointRow(val codePoint: Int, val name: String?, val category: String, val kind: UnicodeFlag?, val shown: String) {
    val character get() = String(Character.toChars(codePoint))
    val code get() = GlyphEngine.label(codePoint)
}

enum class UnicodeForm(val label: String, val form: Normalizer.Form, val tip: String) {
    Nfc("NFC", Normalizer.Form.NFC, "Joins letters and accents into single characters."),
    Nfd("NFD", Normalizer.Form.NFD, "Splits accented letters into letter and diacritic"),
    Nfkc("NFKC", Normalizer.Form.NFKC, "Like NFC and decomposes ligatures or full-width letters."),
    Nfkd("NFKD", Normalizer.Form.NFKD, "Like NDF and decomposes ligatures and full-width letters."),
}

enum class UnicodeEscape(val label: String) { Unicode("\\u{…}"), Js("JS"), Html("HTML") }

/** dt-ios UnicodeInspectorEngine: the web's `inspect.ts`. */
object UnicodeInspectorEngine {
    /** Non-Latin letters that pass for Latin ones. */
    private const val LOOKALIKES = "\u0430\u0435\u043E\u0440\u0441\u0443\u0445\u0455\u0456\u0458\u04BB\u04CF\u0501\u051B\u051D" +
        "\u0410\u0412\u0415\u041A\u041C\u041D\u041E\u0420\u0421\u0422\u0425\u0405\u0406\u0408" +
        "\u03BF\u03BD\u03B9\u0391\u0392\u0395\u0396\u0397\u0399\u039A\u039C\u039D\u039F\u03A1\u03A4\u03A5\u03A7"

    /** The kind of a single code point, ignoring its neighbours. */
    fun charKind(codePoint: Int): UnicodeFlag? {
        when (codePoint) {
            0x061C, 0x200E, 0x200F, in 0x202A..0x202E, in 0x2066..0x2069 -> return UnicodeFlag.Bidi
            0x034F, 0x115F, 0x1160, 0x3164, 0xFFA0, in 0xFE00..0xFE0F, in 0xE0100..0xE01EF -> return UnicodeFlag.Invisible
            0x20, 0x0A, 0x09, 0x0D -> return null
        }
        return when (Character.getType(codePoint).toByte()) {
            Character.FORMAT -> UnicodeFlag.Invisible
            Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> UnicodeFlag.Space
            Character.CONTROL -> UnicodeFlag.Control
            else -> null
        }
    }

    /** Joiners, presentation selectors and tags that emoji sequences need: they count only outside one. */
    private fun isEmojiGlue(codePoint: Int) = codePoint == 0x200D || codePoint == 0xFE0E || codePoint == 0xFE0F || codePoint in 0xE0020..0xE007F

    private fun isEmoji(codePoint: Int): Boolean {
        var low = 0
        var high = emoji.size / 2 - 1
        while (low <= high) {
            val middle = (low + high) / 2
            when {
                codePoint < emoji[middle * 2] -> high = middle - 1
                codePoint > emoji[middle * 2 + 1] -> low = middle + 1
                else -> return true
            }
        }
        return false
    }

    private val letters = setOf(
        Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER, Character.OTHER_LETTER,
    )
    private val wordTypes = letters + setOf(
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK,
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER,
    )

    /** Han, kana and Hangul mix within one word by design, so they are one script here; null for a script not checked. */
    private fun script(codePoint: Int): UnicodeScript? = when (val script = UnicodeScript.of(codePoint)) {
        UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.HANGUL -> UnicodeScript.HAN
        UnicodeScript.LATIN, UnicodeScript.CYRILLIC, UnicodeScript.GREEK, UnicodeScript.ARMENIAN, UnicodeScript.HEBREW, UnicodeScript.ARABIC,
        UnicodeScript.GEORGIAN, UnicodeScript.CHEROKEE, UnicodeScript.DEVANAGARI, UnicodeScript.THAI -> script
        else -> null
    }

    private inline fun String.forEachCodePoint(from: Int = 0, to: Int = length, action: (codePoint: Int, start: Int, end: Int) -> Unit) {
        var at = from
        while (at < to) {
            val codePoint = codePointAt(at)
            val next = at + Character.charCount(codePoint)
            action(codePoint, at, next)
            at = next
        }
    }

    private inline fun String.forEachGrapheme(action: (start: Int, end: Int) -> Unit) {
        val breaks = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(this@forEachGrapheme) }
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            action(start, end)
            start = end
            end = breaks.next()
        }
    }

    fun inspect(text: String): List<UnicodeMark> {
        val marks = ArrayList<UnicodeMark>()
        text.forEachGrapheme { from, to ->
            if (to - from == 1 && text[from] in ' '..'~') return@forEachGrapheme
            var inEmoji = false
            text.forEachCodePoint(from, to) { codePoint, _, _ -> inEmoji = inEmoji || isEmoji(codePoint) }
            text.forEachCodePoint(from, to) { codePoint, start, end ->
                val kind = charKind(codePoint)
                if (kind != null && !(inEmoji && isEmojiGlue(codePoint))) marks += UnicodeMark(start, end, kind)
            }
            if (!Normalizer.isNormalized(text.substring(from, to), Normalizer.Form.NFC)) marks += UnicodeMark(from, to, UnicodeFlag.Nfc)
        }

        val hasLatin = text.codePoints().anyMatch { script(it) == UnicodeScript.LATIN }
        val seen = HashSet<UnicodeScript>()
        val found = ArrayList<UnicodeMark>()
        var allLookalike = true
        var wordStart = -1
        fun endWord(end: Int) {
            if (wordStart < 0) return
            if (seen.size > 1) marks += UnicodeMark(wordStart, end, UnicodeFlag.Mixed)
            // whole-word spoof beside latin
            if (UnicodeScript.LATIN in seen || allLookalike && hasLatin) marks += found
            seen.clear()
            found.clear()
            allLookalike = true
            wordStart = -1
        }
        text.forEachCodePoint { codePoint, start, end ->
            val type = Character.getType(codePoint).toByte()
            if (type !in wordTypes) {
                endWord(start)
                return@forEachCodePoint
            }
            if (wordStart < 0) wordStart = start
            val lookalike = codePoint <= 0xFFFF && codePoint.toChar() in LOOKALIKES
            if (lookalike) found += UnicodeMark(start, end, UnicodeFlag.Confusable)
            if (type in letters) {
                script(codePoint)?.let(seen::add)
                if (!lookalike) allLookalike = false
            }
        }
        endWord(text.length)
        return marks.sortedWith(compareBy({ it.start }, { -it.end }))
    }

    fun countFlags(marks: List<UnicodeMark>): Map<UnicodeFlag, Int> = UnicodeFlag.entries.associateWith { flag -> marks.count { it.kind == flag } }

    fun cells(text: String, marks: List<UnicodeMark>): List<UnicodeCell> {
        val cells = ArrayList<UnicodeCell>()
        val open = ArrayList<UnicodeMark>()
        var next = 0
        text.forEachGrapheme { start, end ->
            if (text[start] == '\n' || text[start] == '\r') {
                cells += UnicodeCell(start, end, emptyList(), isBoxed = false, isBreak = true)
                return@forEachGrapheme
            }
            while (next < marks.size && marks[next].start < end) open += marks[next++]
            open.removeAll { it.end <= start }
            val kinds = open.map { it.kind }.distinct()
            var boxed = kinds.any { it.isBoxed }
            if (boxed) text.forEachCodePoint(start, end) { codePoint, _, _ -> boxed = boxed && charKind(codePoint)?.isBoxed == true }
            cells += UnicodeCell(start, end, kinds, boxed, isBreak = false)
        }
        return cells
    }

    fun countText(text: String): UnicodeCounts {
        var graphemes = 0
        text.forEachGrapheme { _, _ -> graphemes++ }
        return UnicodeCounts(text.codePointCount(0, text.length), text.length, text.toByteArray().size, graphemes)
    }

    private val categoryCodes = mapOf(
        Character.UPPERCASE_LETTER to "Lu", Character.LOWERCASE_LETTER to "Ll", Character.TITLECASE_LETTER to "Lt",
        Character.MODIFIER_LETTER to "Lm", Character.OTHER_LETTER to "Lo",
        Character.NON_SPACING_MARK to "Mn", Character.COMBINING_SPACING_MARK to "Mc", Character.ENCLOSING_MARK to "Me",
        Character.DECIMAL_DIGIT_NUMBER to "Nd", Character.LETTER_NUMBER to "Nl", Character.OTHER_NUMBER to "No",
        Character.CONNECTOR_PUNCTUATION to "Pc", Character.DASH_PUNCTUATION to "Pd", Character.START_PUNCTUATION to "Ps",
        Character.END_PUNCTUATION to "Pe", Character.INITIAL_QUOTE_PUNCTUATION to "Pi", Character.FINAL_QUOTE_PUNCTUATION to "Pf",
        Character.OTHER_PUNCTUATION to "Po",
        Character.MATH_SYMBOL to "Sm", Character.CURRENCY_SYMBOL to "Sc", Character.MODIFIER_SYMBOL to "Sk", Character.OTHER_SYMBOL to "So",
        Character.SPACE_SEPARATOR to "Zs", Character.LINE_SEPARATOR to "Zl", Character.PARAGRAPH_SEPARATOR to "Zp",
        Character.CONTROL to "Cc", Character.FORMAT to "Cf", Character.SURROGATE to "Cs", Character.PRIVATE_USE to "Co",
    )

    fun generalCategory(codePoint: Int): String = categoryCodes[Character.getType(codePoint).toByte()] ?: "Cn"

    // openjdk gives block names
    private val ideograph = Regex("CJK UNIFIED IDEOGRAPHS.* [0-9A-F]+")

    // jamo short names, unicode 4.8
    private val leads = listOf("G", "GG", "N", "D", "DD", "R", "M", "B", "BB", "S", "SS", "", "J", "JJ", "C", "K", "T", "P", "H")
    private val vowels = listOf(
        "A", "AE", "YA", "YAE", "EO", "E", "YEO", "YE", "O", "WA", "WAE", "OE", "YO", "U", "WEO", "WE", "WI", "YU", "EU", "YI", "I",
    )
    private val tails = listOf(
        "", "G", "GG", "GS", "N", "NJ", "NH", "D", "L", "LG", "LM", "LB", "LS", "LT", "LP", "LH", "M", "B", "BS", "S", "SS", "NG", "J", "C", "K", "T", "P", "H",
    )

    /** The Unicode name; the three controls text is made of carry the web's names, other controls have none. */
    fun name(codePoint: Int): String? {
        when (codePoint) {
            0x09 -> return "CHARACTER TABULATION"
            0x0A -> return "LINE FEED"
            0x0D -> return "CARRIAGE RETURN"
            in 0xAC00..0xD7A3 -> {
                val index = codePoint - 0xAC00
                return "HANGUL SYLLABLE " + leads[index / 588] + vowels[index % 588 / 28] + tails[index % 28]
            }
        }
        if (generalCategory(codePoint) in listOf("Cc", "Cs", "Co", "Cn")) return null
        val name = Character.getName(codePoint) ?: return null
        return if (ideograph.matches(name)) "CJK UNIFIED IDEOGRAPH-%X".format(codePoint) else name
    }

    /** Rows for the code points of text[start, end), each with the flag the text gives it. */
    fun codePointRows(text: String, start: Int, end: Int, marks: List<UnicodeMark>, limit: Int): List<CodePointRow> {
        val rows = ArrayList<CodePointRow>()
        text.forEachCodePoint(start, end) { codePoint, at, _ ->
            if (rows.size == limit) return rows
            val category = generalCategory(codePoint)
            val kind = marks.firstOrNull { at in it.start until it.end && it.kind != UnicodeFlag.Mixed && it.kind != UnicodeFlag.Nfc }?.kind
            val character = String(Character.toChars(codePoint))
            val shown = when (category[0]) {
                'M' -> "\u25CC$character"
                'Z', 'C' -> "\u00B7"
                else -> character
            }
            rows += CodePointRow(codePoint, name(codePoint), category, kind, shown)
        }
        return rows
    }

    fun stripInvisibles(text: String): String {
        val out = StringBuilder()
        var from = 0
        for (mark in inspect(text)) {
            if (mark.kind != UnicodeFlag.Invisible && mark.kind != UnicodeFlag.Bidi) continue
            out.append(text, from, mark.start)
            from = mark.end
        }
        return out.append(text, from, text.length).toString()
    }

    fun normalise(text: String, form: UnicodeForm): String = Normalizer.normalize(text, form.form)

    fun escape(text: String, format: UnicodeEscape): String = buildString {
        text.forEachCodePoint { codePoint, start, end ->
            if (codePoint in 0x20..0x7E || codePoint == 0x0A || codePoint == 0x09) {
                append(codePoint.toChar())
                return@forEachCodePoint
            }
            when (format) {
                UnicodeEscape.Unicode -> append("\\u{%X}".format(codePoint))
                UnicodeEscape.Html -> append("&#x%X;".format(codePoint))
                UnicodeEscape.Js -> for (at in start until end) append("\\u%04X".format(text[at].code))
            }
        }
    }

    /** The picture's list items: runs of cells ending at a line break, and a line longer than [limit] cells cut after a space. */
    fun lines(text: String, cells: List<UnicodeCell>, limit: Int = 600): List<IntRange> {
        val lines = ArrayList<IntRange>()
        var from = 0
        var space = -1
        cells.forEachIndexed { index, cell ->
            if (!cell.isBreak && text[cell.start] == ' ') space = index
            val end = when {
                cell.isBreak -> index
                index - from + 1 < limit -> return@forEachIndexed
                space > from -> space
                else -> index
            }
            lines += from..end
            from = end + 1
        }
        // trailing break: empty line
        if (from < cells.size || cells.lastOrNull()?.isBreak == true) lines += from until cells.size
        return lines
    }

    data class Point(val x: Float, val y: Float)

    /** A trace through every stop in right-angled legs: vertical first, then horizontal. */
    fun tracePath(stops: List<Point>): List<Point> {
        var last = stops.firstOrNull() ?: return emptyList()
        val path = arrayListOf(last)
        for (stop in stops.drop(1)) {
            if (stop.y != last.y) path += Point(last.x, stop.y)
            if (stop.x != last.x) path += stop
            last = path.last()
        }
        return path
    }

    /** Extended_Pictographic and Regional_Indicator in Unicode 17 as first, last; Android's regex and OpenJDK's name the property differently. */
    private val emoji = intArrayOf(
        0xA9, 0xA9, 0xAE, 0xAE, 0x203C, 0x203C, 0x2049, 0x2049, 0x2122, 0x2122, 0x2139, 0x2139, 0x2194, 0x2199, 0x21A9, 0x21AA, 0x231A, 0x231B,
        0x2328, 0x2328, 0x23CF, 0x23CF, 0x23E9, 0x23F3, 0x23F8, 0x23FA, 0x24C2, 0x24C2, 0x25AA, 0x25AB, 0x25B6, 0x25B6, 0x25C0, 0x25C0,
        0x25FB, 0x25FE, 0x2600, 0x2604, 0x260E, 0x260E, 0x2611, 0x2611, 0x2614, 0x2615, 0x2618, 0x2618, 0x261D, 0x261D, 0x2620, 0x2620,
        0x2622, 0x2623, 0x2626, 0x2626, 0x262A, 0x262A, 0x262E, 0x262F, 0x2638, 0x263A, 0x2640, 0x2640, 0x2642, 0x2642, 0x2648, 0x2653,
        0x265F, 0x2660, 0x2663, 0x2663, 0x2665, 0x2666, 0x2668, 0x2668, 0x267B, 0x267B, 0x267E, 0x267F, 0x2692, 0x2697, 0x2699, 0x2699,
        0x269B, 0x269C, 0x26A0, 0x26A1, 0x26A7, 0x26A7, 0x26AA, 0x26AB, 0x26B0, 0x26B1, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26C8, 0x26C8,
        0x26CE, 0x26CF, 0x26D1, 0x26D1, 0x26D3, 0x26D4, 0x26E9, 0x26EA, 0x26F0, 0x26F5, 0x26F7, 0x26FA, 0x26FD, 0x26FD, 0x2702, 0x2702,
        0x2705, 0x2705, 0x2708, 0x270D, 0x270F, 0x270F, 0x2712, 0x2712, 0x2714, 0x2714, 0x2716, 0x2716, 0x271D, 0x271D, 0x2721, 0x2721,
        0x2728, 0x2728, 0x2733, 0x2734, 0x2744, 0x2744, 0x2747, 0x2747, 0x274C, 0x274C, 0x274E, 0x274E, 0x2753, 0x2755, 0x2757, 0x2757,
        0x2763, 0x2764, 0x2795, 0x2797, 0x27A1, 0x27A1, 0x27B0, 0x27B0, 0x27BF, 0x27BF, 0x2934, 0x2935, 0x2B05, 0x2B07, 0x2B1B, 0x2B1C,
        0x2B50, 0x2B50, 0x2B55, 0x2B55, 0x3030, 0x3030, 0x303D, 0x303D, 0x3297, 0x3297, 0x3299, 0x3299, 0x1F004, 0x1F004, 0x1F02C, 0x1F02F,
        0x1F094, 0x1F09F, 0x1F0AF, 0x1F0B0, 0x1F0C0, 0x1F0C0, 0x1F0CF, 0x1F0D0, 0x1F0F6, 0x1F0FF, 0x1F170, 0x1F171, 0x1F17E, 0x1F17F,
        0x1F18E, 0x1F18E, 0x1F191, 0x1F19A, 0x1F1AF, 0x1F1FF, 0x1F201, 0x1F20F, 0x1F21A, 0x1F21A, 0x1F22F, 0x1F22F, 0x1F232, 0x1F23A,
        0x1F23C, 0x1F23F, 0x1F249, 0x1F25F, 0x1F266, 0x1F321, 0x1F324, 0x1F393, 0x1F396, 0x1F397, 0x1F399, 0x1F39B, 0x1F39E, 0x1F3F0,
        0x1F3F3, 0x1F3F5, 0x1F3F7, 0x1F3FA, 0x1F400, 0x1F4FD, 0x1F4FF, 0x1F53D, 0x1F549, 0x1F54E, 0x1F550, 0x1F567, 0x1F56F, 0x1F570,
        0x1F573, 0x1F57A, 0x1F587, 0x1F587, 0x1F58A, 0x1F58D, 0x1F590, 0x1F590, 0x1F595, 0x1F596, 0x1F5A4, 0x1F5A5, 0x1F5A8, 0x1F5A8,
        0x1F5B1, 0x1F5B2, 0x1F5BC, 0x1F5BC, 0x1F5C2, 0x1F5C4, 0x1F5D1, 0x1F5D3, 0x1F5DC, 0x1F5DE, 0x1F5E1, 0x1F5E1, 0x1F5E3, 0x1F5E3,
        0x1F5E8, 0x1F5E8, 0x1F5EF, 0x1F5EF, 0x1F5F3, 0x1F5F3, 0x1F5FA, 0x1F64F, 0x1F680, 0x1F6C5, 0x1F6CB, 0x1F6D2, 0x1F6D5, 0x1F6E5,
        0x1F6E9, 0x1F6E9, 0x1F6EB, 0x1F6F0, 0x1F6F3, 0x1F6FF, 0x1F7DC, 0x1F7F0, 0x1F80C, 0x1F80F, 0x1F848, 0x1F84F, 0x1F85A, 0x1F85F,
        0x1F888, 0x1F88F, 0x1F8AE, 0x1F8AF, 0x1F8BC, 0x1F8BF, 0x1F8C2, 0x1F8CF, 0x1F8D9, 0x1F8FF, 0x1F90C, 0x1F93A, 0x1F93C, 0x1F945,
        0x1F947, 0x1F9FF, 0x1FA58, 0x1FA5F, 0x1FA6E, 0x1FAFF, 0x1FC00, 0x1FFFD,
    )
}
