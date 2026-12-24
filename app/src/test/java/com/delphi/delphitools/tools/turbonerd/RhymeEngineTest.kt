package com.delphi.delphitools.tools.turbonerd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RhymeEngineTest {
    private val lexicon = mapOf(
        "nation" to listOf("N", "EY1", "SH", "AH0", "N"),
        "station" to listOf("S", "T", "EY1", "SH", "AH0", "N"),
        "creation" to listOf("K", "R", "IY0", "EY1", "SH", "AH0", "N"),
        "bacon" to listOf("B", "EY1", "K", "AH0", "N"),
        "cat" to listOf("K", "AE1", "T"),
        "the" to listOf("DH", "AH0"),
    )
    private val table = RhymeTable(lexicon)
    private val common = setOf("station")

    @Test
    fun keys() {
        assertEquals("EY SH AH N", RhymeEngine.key(lexicon.getValue("creation"), RhymeMode.Perfect))
        assertEquals("EY AH", RhymeEngine.key(lexicon.getValue("creation"), RhymeMode.Near))
        assertEquals("AH", RhymeEngine.key(lexicon.getValue("the"), RhymeMode.Perfect))
        assertEquals("don't", RhymeEngine.normalise(" Don\u2019t "))
    }

    @Test
    fun rhymes() {
        val perfect = listOf(RhymeGroup(2, listOf("station")), RhymeGroup(3, listOf("creation")))
        assertEquals(perfect, table.rhymes("nation", RhymeMode.Perfect, common))
        val near = listOf(RhymeGroup(2, listOf("station", "bacon")), RhymeGroup(3, listOf("creation")))
        assertEquals(near, table.rhymes("nation", RhymeMode.Near, common))
        assertNull(table.rhymes("zzz", RhymeMode.Perfect, common))
        assertEquals(emptyList<RhymeGroup>(), table.rhymes("cat", RhymeMode.Perfect, common))
        assertEquals(listOf("station", "creation", "bacon"), RhymeEngine.sample(near, 4))
        assertEquals(listOf("station", "creation"), RhymeEngine.sample(near, 2))
    }
}
