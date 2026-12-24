package com.delphi.delphitools.tools.images

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The EXIF 2.3 tags android.media.ExifInterface has no name for, such as the lens and the serial numbers, in its value format. */
object ExifExtras {
    private const val EXIF_IFD = 0x8769
    private const val GPS_IFD = 0x8825
    private const val MAX_ENTRIES = 512

    private val image = mapOf(0x013C to "HostComputer")
    private val exif = mapOf(
        0x8830 to "SensitivityType", 0x8831 to "StandardOutputSensitivity", 0x8832 to "RecommendedExposureIndex", 0x8833 to "ISOSpeed",
        0x8834 to "ISOSpeedLatitudeyyy", 0x8835 to "ISOSpeedLatitudezzz", 0xA430 to "CameraOwnerName", 0xA431 to "BodySerialNumber",
        0xA432 to "LensSpecification", 0xA433 to "LensMake", 0xA434 to "LensModel", 0xA435 to "LensSerialNumber", 0xA500 to "Gamma",
    )
    private val gps = mapOf(0x001F to "GPSHPositioningError")

    /** Empty where [data] has no EXIF block. */
    fun read(data: ByteArray): Map<String, String> {
        val start = block(data) ?: return emptyMap()
        val tiff = ByteBuffer.wrap(data, start, data.size - start).slice()
        tiff.order(if (tiff.get(0) == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val found = LinkedHashMap<String, String>()
        runCatching {
            val pointers = directory(tiff, tiff.getInt(4), image, found)
            pointers[EXIF_IFD]?.let { runCatching { directory(tiff, it, exif, found) } }
            pointers[GPS_IFD]?.let { runCatching { directory(tiff, it, gps, found) } }
        }
        return found
    }

    /** The TIFF header after JPEG's and HEIC's `Exif`, PNG's `eXIf` or WebP's `EXIF` and its length. */
    private fun block(data: ByteArray): Int? {
        fun header(at: Int): Boolean {
            if (at + 8 > data.size) return false
            val mark = String(data, at, 4, Charsets.ISO_8859_1)
            return mark == "II*\u0000" || mark == "MM\u0000*"
        }
        for (at in 0 until data.size - 12) {
            if (data[at] != 'E'.code.toByte() && data[at] != 'e'.code.toByte()) continue
            when (String(data, at, 4, Charsets.ISO_8859_1)) {
                "Exif" -> if (header(at + 6)) return at + 6
                "eXIf" -> if (header(at + 4)) return at + 4
                "EXIF" -> if (header(at + 8)) return at + 8
            }
        }
        return null
    }

    private fun directory(tiff: ByteBuffer, start: Int, names: Map<Int, String>, found: MutableMap<String, String>): Map<Int, Int> {
        val pointers = HashMap<Int, Int>()
        val count = tiff.getShort(start).toInt() and 0xFFFF
        for (i in 0 until minOf(count, MAX_ENTRIES)) {
            val entry = start + 2 + i * 12
            val tag = tiff.getShort(entry).toInt() and 0xFFFF
            if (tag == EXIF_IFD || tag == GPS_IFD) pointers[tag] = tiff.getInt(entry + 8)
            val name = names[tag] ?: continue
            runCatching { value(tiff, entry) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { found[name] = it }
        }
        return pointers
    }

    private fun value(tiff: ByteBuffer, entry: Int): String? {
        val type = tiff.getShort(entry + 2).toInt()
        val count = tiff.getInt(entry + 4)
        val size = when (type) {
            2 -> 1
            3 -> 2
            4 -> 4
            5 -> 8
            else -> return null
        }
        if (count !in 1..4096) return null
        val at = if (count * size <= 4) entry + 8 else tiff.getInt(entry + 8)
        fun unsigned(offset: Int) = tiff.getInt(offset).toLong() and 0xFFFFFFFFL
        if (type == 2) return String(ByteArray(count) { tiff.get(at + it) }, Charsets.UTF_8).substringBefore('\u0000').trim()
        return (0 until count).joinToString(",") { i ->
            when (type) {
                3 -> (tiff.getShort(at + i * 2).toInt() and 0xFFFF).toString()
                4 -> unsigned(at + i * 4).toString()
                else -> "${unsigned(at + i * 8)}/${unsigned(at + i * 8 + 4)}"
            }
        }
    }
}
