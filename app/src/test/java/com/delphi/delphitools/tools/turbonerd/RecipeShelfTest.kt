package com.delphi.delphitools.tools.turbonerd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecipeShelfTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun keepsNewestFirstAcrossLoads() {
        val file = File(folder.root, "recipes.json")
        val shelf = RecipeShelf(file)
        val first = shelf.save("a", null)
        shelf.save("b", null)
        assertEquals("a second save keeps the id", first, shelf.save("a2", first))
        assertEquals(listOf("a2", "b"), RecipeShelf(file).recipes.map { it.text })
        shelf.delete(first!!)
        assertEquals(listOf("b"), RecipeShelf(file).recipes.map { it.text })
    }

    @Test
    fun setsAnUnreadableFileAside() {
        val file = File(folder.root, "recipes.json").apply { writeText("{") }
        assertTrue(RecipeShelf(file).recipes.isEmpty())
        assertTrue(folder.root.list()!!.single().startsWith("recipes.unreadable-"))
    }

    @Test
    fun reportsAFailedWrite() {
        val shelf = RecipeShelf(File(File(folder.root, "file").apply { writeText("") }, "recipes.json"))
        assertNull(shelf.save("a", null))
        assertTrue(shelf.recipes.isEmpty())
    }
}
