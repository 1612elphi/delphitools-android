package com.delphi.delphitools.canon

import org.junit.Assert.assertEquals
import org.junit.Test

// CanonSelfCheck in the UIKit port
class CanonLogicTest {
    @Test
    fun gridRowsAreBalanced() {
        assertEquals(listOf(3, 2), canonGridRows(5, 3))
        assertEquals(listOf(3, 2, 2), canonGridRows(7, 3))
        assertEquals(listOf(2, 2), canonGridRows(4, 3))
        assertEquals(listOf(4), canonGridRows(4, 9))
        assertEquals(emptyList<Int>(), canonGridRows(0, 3))
    }

    @Test
    fun thinkingLoaderSwings() {
        val lit = { step: Int -> canonLoaderLit(CanonLoaderMode.Thinking, false, 0, step) }
        assertEquals(1f, lit(0))
        assertEquals(1f, lit(15))
        assertEquals(0f, lit(8))
    }

    @Test
    fun textPiecesKeepTheText() {
        assertEquals(emptyList<String>(), textPieces(""))
        assertEquals(listOf("one\ntwo"), textPieces("one\ntwo"))
        val lines = List(100) { "line $it" }
        val pieces = textPieces(lines.joinToString("\n"))
        assertEquals(5, pieces.size)
        assertEquals(lines, pieces.flatMap { it.split('\n') })
        val long = "x".repeat(9_000)
        assertEquals(listOf(4_000, 4_000, 1_000), textPieces(long).map { it.length })
        assertEquals(long + "\nend", textPieces("$long\nend").joinToString(""))
    }
}
