package com.delphi.delphitools.tools.images

import java.io.Closeable
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * dt-ios ZipArchive: a ZIP of stored entries. A name keeps inside the extraction folder and a repeated name gets
 * ` (2)`, ` (3)` before its extension.
 */
class StoredZip(out: OutputStream) : Closeable {
    private val zip = ZipOutputStream(out)
    private val taken = mutableSetOf<String>()

    fun add(name: String, data: ByteArray) {
        val unique = uniqueName(safePath(name), taken)
        taken += unique
        zip.putNextEntry(
            ZipEntry(unique).apply {
                method = ZipEntry.STORED
                size = data.size.toLong()
                crc = CRC32().apply { update(data) }.value
            },
        )
        zip.write(data)
        zip.closeEntry()
    }

    override fun close() = zip.close()

    companion object {
        fun uniqueName(name: String, taken: Set<String>): String {
            val extension = name.substringAfterLast('/').substringAfterLast('.', "")
            val stem = if (extension.isEmpty()) name else name.dropLast(extension.length + 1)
            var candidate = name
            var n = 2
            while (candidate in taken) {
                candidate = if (extension.isEmpty()) "$stem ($n)" else "$stem ($n).$extension"
                n++
            }
            return candidate
        }

        fun safePath(name: String): String =
            name.split('/', '\\').filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/").ifEmpty { "file" }
    }
}
