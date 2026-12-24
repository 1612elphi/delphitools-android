package com.delphi.delphitools.tools.pdf

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

class PdfToImagesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun writesPagesAndZip() {
        val folder = temp.newFolder()
        val files = PdfToImagesModel.write(folder, "a/b", listOf(0, 2), "jpg", zipped = false) { byteArrayOf(it.toByte()) }
        assertEquals(listOf("a-b-page-1.jpg", "a-b-page-3.jpg"), files.map { it.name })
        assertEquals(2, files[1].readBytes().single().toInt())
        val zip = PdfToImagesModel.write(folder, "doc", listOf(0, 1), "png", zipped = true) { ByteArray(3) }.single()
        assertEquals("doc-pages.zip", zip.name)
        ZipFile(zip).use { read -> assertEquals(listOf("doc-page-1.png", "doc-page-2.png"), read.entries().toList().map { it.name }) }
    }

    @Test
    fun roundsPartialPixelsUp() {
        assertEquals(1275 to 1650, PdfPagesEngine.pixels(PdfSize(612.0, 792.0), 150 / 72.0, up = true))
        assertEquals(1240 to 1755, PdfPagesEngine.pixels(PdfSize(595.0, 842.0), 150 / 72.0, up = true))
        assertEquals(1240 to 1754, PdfPagesEngine.pixels(PdfSize(595.0, 842.0), 150 / 72.0))
    }
}
