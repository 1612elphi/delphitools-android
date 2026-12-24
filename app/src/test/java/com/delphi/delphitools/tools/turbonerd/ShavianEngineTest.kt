package com.delphi.delphitools.tools.turbonerd

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShavianEngineTest {
    private fun word(latin: String, marker: GlossMarker = GlossMarker.None): GlossToken =
        GlossToken.Word(GlossWord(latin, emptyList(), latin, "", GlossSource.Core, marker))

    private fun markers(tokens: List<GlossToken>) = tokens.mapNotNull { (it as? GlossToken.Word)?.word?.marker }

    private val space = GlossToken.Whitespace(" ")

    private fun letter(shavian: String) = ShavianPhonemeMap.letter(shavian)!!

    @Test
    fun carryEdits() {
        val old = listOf(word("Shaw", GlossMarker.Namer), space, word("wrote"), space, word("NATO", GlossMarker.Acroarc))
        val typed = listOf(word("Shaw"), space, word("never"), space, word("wrote"), space, word("NATO"))
        assertEquals(
            listOf(GlossMarker.Namer, GlossMarker.None, GlossMarker.None, GlossMarker.Acroarc),
            markers(ShavianEngine.carryEdits(old, typed)),
        )
        val changed = listOf(word("Shah"), space, word("wrote"), space, word("NATO"))
        assertEquals(listOf(GlossMarker.None, GlossMarker.None, GlossMarker.Acroarc), markers(ShavianEngine.carryEdits(old, changed)))
        assertTrue(ShavianEngine.carryEdits(old, emptyList()).isEmpty())
    }

    @Test
    fun letterEdits() {
        val shaw = ShavianEngine.inserting(letter("𐑖"), 0, GlossWord("Shaw", emptyList(), "", "", GlossSource.Core, GlossMarker.Namer))
        val shaws = ShavianEngine.inserting(letter("𐑟"), 2, ShavianEngine.inserting(letter("𐑷"), 1, shaw))
        assertEquals("·𐑖𐑷𐑟", shaws.shavian)
        assertEquals("ʃɔːz", shaws.ipa)
        assertTrue(shaws.userEdited)
        assertEquals("·𐑩𐑖𐑷𐑟", ShavianEngine.inserting(letter("𐑩"), 0, shaws).shavian)
        assertEquals("·𐑖𐑩𐑷𐑟", ShavianEngine.inserting(letter("𐑩"), 1, shaws).shavian)
        assertEquals("·𐑖𐑷", ShavianEngine.removing(2, shaws)?.shavian)
        assertNull(ShavianEngine.removing(0, shaw))
        val retyped = ShavianEngine.carryEdits(listOf(GlossToken.Word(shaws)), listOf(GlossToken.Word(shaw), space, GlossToken.Word(shaw)))
        assertEquals("·𐑖𐑷𐑟", (retyped[0] as GlossToken.Word).word.shavian)
    }

    @Test
    fun transliterate() {
        val engine = ShavianEngine(core = mapOf("cute" to listOf("K", "Y", "UW1", "T")), full = mapOf("father" to listOf("F", "AA1", "DH", "ER0")))
        val tokens = engine.tokenise("The cute father, zog")
        assertEquals(8, tokens.size)
        val words = tokens.mapNotNull { (it as? GlossToken.Word)?.word }
        assertEquals(GlossSource.Shorthand, words[0].source)
        assertEquals("𐑞", words[0].shavian)
        // yew ligature
        assertEquals("𐑒𐑿𐑑", words[1].shavian)
        // palm override
        assertEquals("𐑓𐑭𐑞𐑼", words[2].shavian)
        assertEquals(GlossSource.Full, words[2].source)
        assertTrue(words[3].guessed)
        assertEquals(GlossToken.Punctuation(","), tokens[5])
        assertEquals("𐑞 𐑒𐑿𐑑 𐑓𐑭𐑞𐑼, 𐑟𐑪𐑜", ShavianEngine.text(tokens))
    }

    @Test
    fun reResolve() {
        val engine = ShavianEngine()
        val guessed = engine.tokenise("cat")
        engine.full = mapOf("cat" to listOf("K", "AE1", "T"))
        val word = (engine.reResolve(guessed)[0] as GlossToken.Word).word
        assertEquals(GlossSource.Full, word.source)
        assertEquals("kæt", word.ipa)
    }

    @Test
    fun alternatives() {
        assertEquals(listOf("𐑚"), ShavianAlternatives.of("𐑐").map { it.shavian })
        assertEquals(22, ShavianAlternatives.of("𐑩").size)
        assertTrue(ShavianAlternatives.of("𐑣").isEmpty())
    }

    // the web's shavian-reverse test
    private val core = mapOf(
        "to" to listOf("T", "UW1"), "you" to listOf("Y", "UW1"), "there" to listOf("DH", "EH1", "R"),
        "their" to listOf("DH", "EH1", "R"), "i" to listOf("AY1"),
    )
    private val index = ShavianEngine.reverseIndex(
        core,
        core + mapOf("too" to listOf("T", "UW1"), "two" to listOf("T", "UW1"), "eye" to listOf("AY1"), "ewe" to listOf("Y", "UW1")),
    )

    private fun latin(shavian: String, picks: Map<Int, Int> = emptyMap()) =
        ShavianEngine.toLatin(shavian, index, picks).joinToString("") { it.latin }

    @Test
    fun reverse() {
        assertEquals(listOf("to"), index["𐑑"])
        assertEquals(listOf("too", "two"), index["𐑑𐑵"])
        assertEquals(listOf("you", "ewe"), index["𐑿"])
        assertEquals("You too. I too!", latin("𐑿 𐑑𐑵. 𐑲 𐑑𐑵!"))
        assertEquals("You two", latin("𐑿 𐑑𐑵", mapOf(2 to 1)))
        assertEquals("Too You I 𐑐𐑐", latin("𐑑𐑵 ·𐑿 ⸰𐑲 𐑐𐑐"))
        assertTrue(ShavianEngine.toLatin("𐑐𐑐", index)[0].candidates.isEmpty())
    }

    @Test
    fun reverseGloss() {
        val gloss = ShavianEngine.reverseGloss(ShavianEngine.toLatin("·𐑿, 𐑐𐑐", index))
        assertEquals(listOf(0, 1, 1, 2), gloss.map { it.second })
        val (you, unknown) = gloss.mapNotNull { (it.first as? GlossToken.Word)?.word }
        assertEquals(GlossMarker.Namer, you.marker)
        assertEquals("·𐑿", you.shavian)
        assertEquals("You", you.latin)
        assertTrue(unknown.guessed)
        assertEquals("𐑐𐑐", unknown.shavian)
    }

    @Test
    fun dictionaryComments() {
        assertEquals(listOf("EY1", "CH"), ShavianDictionary.withoutComment(listOf("EY1", "CH", "#", "abbrev")))
        val words = JSONObject(File("src/main/assets/shavian-dictionary-core.json").readText())
        val phones = words.keys().asSequence().flatMap { word ->
            val row = words.getJSONArray(word)
            ShavianDictionary.withoutComment(List(row.length()) { row.getString(it) })
        }
        assertTrue(phones.none { "#" in it })
    }

    @Test
    fun keypadEdits() {
        assertTrue(ShavianTyping.rows.all { it.size == 10 })
        val typed = ShavianTyping.insert(TextFieldValue("𐑿𐑿", TextRange(2)), "𐑑")
        assertEquals("𐑿𐑑𐑿", typed.text)
        assertEquals(TextRange(4), typed.selection)
        val deleted = ShavianTyping.deleteBackward(typed)
        assertEquals("𐑿𐑿", deleted.text)
        assertEquals(TextRange(2), deleted.selection)
        assertEquals("", ShavianTyping.deleteBackward(deleted.copy(selection = TextRange(0, 4))).text)
        assertEquals(TextRange(0), ShavianTyping.deleteBackward(TextFieldValue("𐑿", TextRange(0))).selection)
    }
}
