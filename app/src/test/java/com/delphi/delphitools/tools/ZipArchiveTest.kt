package com.delphi.delphitools.tools

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

// dt-ios ZipArchive.selfCheck
class ZipArchiveTest {
    @Test
    fun names() {
        assertEquals("etc/passwd", ZipArchive.safePath("../../etc/passwd"))
        assertEquals("a/b/c.png", ZipArchive.safePath("a\\b//./c.png"))
        assertEquals("file", ZipArchive.safePath(".."))
        assertEquals("qr-a (3).png", ZipArchive.uniqueName("qr-a.png", setOf("qr-a.png", "qr-a (2).png")))
        assertEquals("readme (2)", ZipArchive.uniqueName("readme", setOf("readme")))
    }

    @Test
    fun entriesReadBack() {
        val out = ByteArrayOutputStream()
        ZipArchive(out).use { zip ->
            assertEquals("a.txt", zip.entry("a.txt", ByteArray(0)))
            assertEquals("a (2).txt", zip.entry("./a.txt", "123456789".toByteArray()))
        }
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            assertEquals("a.txt", zip.nextEntry!!.name)
            assertEquals("a (2).txt", zip.nextEntry!!.name)
            assertArrayEquals("123456789".toByteArray(), zip.readBytes())
        }
    }
}
