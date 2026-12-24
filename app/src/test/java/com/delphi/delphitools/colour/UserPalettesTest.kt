package com.delphi.delphitools.colour

import org.junit.Assert.assertEquals
import org.junit.Test

class UserPalettesTest {
    private val held = listOf(CuratedPalette("user-1", "Ink", "Harmony", listOf("#000000")))

    @Test
    fun mergeAppendsOnlyNewPalettes() {
        val ink = "Ink" to listOf(Rgb.black)
        val paper = "Ink" to listOf(Rgb.white)
        val merged = UserPalettes.merged(held, listOf(ink, paper, paper, "Snow" to listOf(Rgb.white)))
        assertEquals(held, merged.take(1))
        assertEquals(listOf("Ink" to listOf("#FFFFFF"), "Snow" to listOf("#FFFFFF")), merged.drop(1).map { it.name to it.colours })
        assertEquals(setOf("My Palettes"), merged.drop(1).map { it.category }.toSet())
        assertEquals(merged.size, merged.map { it.id }.toSet().size)
    }

    @Test
    fun mergeOfHeldPalettesChangesNothing() {
        assertEquals(held, UserPalettes.merged(held, listOf("Ink" to listOf(Rgb.black))))
    }
}
