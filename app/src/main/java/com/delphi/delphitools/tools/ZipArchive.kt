package com.delphi.delphitools.tools

import java.io.Closeable
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * dt-ios ZipArchive: a ZIP of stored (uncompressed) entries, written entry by entry. As the web's `zipFiles`, a name keeps
 * inside the extraction folder and a repeated name gets ` (2)`, ` (3)` before its extension.
 */
class ZipArchive(out: OutputStream) : Closeable {
    private val zip = ZipOutputStream(out)
    private val taken = HashSet<String>()

    /** The name the entry got. */
    fun entry(name: String, data: ByteArray): String {
        val unique = uniqueName(safePath(name), taken)
        taken += unique
        zip.putNextEntry(
            ZipEntry(unique).apply {
                method = ZipEntry.STORED
                size = data.size.toLong()
                crc = CRC32().apply { update(data) }.value
                time = 0
            },
        )
        zip.write(data)
        zip.closeEntry()
        return unique
    }

    override fun close() = zip.close()

    companion object {
        const val MIME = "application/zip"

        fun uniqueName(name: String, taken: Set<String>): String {
            val dot = name.lastIndexOf('.').takeIf { it > name.lastIndexOf('/') + 1 } ?: name.length
            var candidate = name
            var n = 2
            while (candidate in taken) candidate = "${name.substring(0, dot)} (${n++})${name.substring(dot)}"
            return candidate
        }

        /** No empty, `.` or `..` parts, either slash a separator. */
        fun safePath(name: String): String =
            name.split('/', '\\').filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/").ifEmpty { "file" }
    }
}
