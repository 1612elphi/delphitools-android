package com.delphi.delphitools.tools.typography

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DraftFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file by lazy { File(temp.root, "draft.md") }

    @Test
    fun writesAndReads() {
        val draft = DraftFile(file)
        assertEquals("", draft.read())
        draft.write("Ä 1")
        assertEquals("Ä 1", DraftFile(file).read())
        draft.write("")
        assertEquals("", file.readText())
        assertEquals(listOf("draft.md"), temp.root.list()?.toList())
    }

    @Test
    fun keepsTheDraftWhenAWriteFails() {
        file.writeText("old")
        val draft = DraftFile(file)
        draft.read()
        val blocker = File(temp.root, "draft.md.new")
        blocker.mkdir()
        draft.write("new")
        assertEquals("old", file.readText())
        blocker.delete()
        draft.write("new")
        assertEquals("new", file.readText())
    }

    @Test
    fun keepsAnUnreadableDraftUntilThereIsNewText() {
        file.writeText("old")
        file.setReadable(false)
        assumeFalse(file.canRead())
        val draft = DraftFile(file)
        assertEquals("", draft.read())
        draft.write("")
        file.setReadable(true)
        assertEquals("old", file.readText())
        draft.write("new")
        assertEquals("new", file.readText())
    }
}
