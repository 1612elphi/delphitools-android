package com.delphi.delphitools.tools.images

import com.delphi.delphitools.tools.pdf.PdfFilters
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/**
 * The metadata ExifInterface leaves out, under ImageIO's key names: a JPEG's IPTC-IIM records and JFIF header, a PNG's
 * text and colour chunks. [dpi] is the resolution the JFIF header or the pHYs chunk gives.
 */
class ImageFileBlocks(
    val iptc: Map<String, Any> = emptyMap(),
    val png: Map<String, Any> = emptyMap(),
    val jfif: Map<String, Any> = emptyMap(),
    val dpi: Double? = null,
) {
    /** ImageIO's copies between dictionaries: [tags] with what they lack from these blocks. */
    fun completing(tags: Map<String, String>): Map<String, String> {
        val copies = listOf(
            "Copyright" to (iptc["CopyrightNotice"] ?: png["Copyright"]),
            "UserComment" to png["Comment"],
            "DateTimeOriginal" to date("DateCreated", "TimeCreated"),
            "DateTimeDigitized" to date("DigitalCreationDate", "DigitalCreationTime"),
        )
        return tags + copies.mapNotNull { (tag, value) -> (value as? String)?.takeIf { tag !in tags }?.let { tag to it } }
    }

    /** The IPTC records, with ImageIO's copies from the EXIF [tags] and the PNG text. */
    fun iptc(tags: Map<String, String>): Map<String, Any> {
        val copies = listOf("Caption/Abstract" to (tags["ImageDescription"] ?: png["Description"]), "ObjectName" to png["Title"])
        return iptc + copies.mapNotNull { (key, value) -> value?.takeIf { key !in iptc }?.let { key to it } }
    }

    private fun date(day: String, time: String): String? {
        val date = (iptc[day] as? String)?.takeIf { it.length == 8 && it.all(Char::isDigit) } ?: return null
        val clock = (iptc[time] as? String)?.take(6)?.takeIf { it.length == 6 && it.all(Char::isDigit) } ?: "000000"
        return date.replace(Regex("(....)(..)(..)"), "$1:$2:$3") + " " + clock.chunked(2).joinToString(":")
    }

    companion object {
        // those imageio reads
        private val records = mapOf(
            4 to "ObjectAttributeReference", 5 to "ObjectName", 7 to "EditStatus", 10 to "Urgency", 12 to "SubjectReference",
            15 to "Category", 20 to "SupplementalCategory", 22 to "FixtureIdentifier", 25 to "Keywords", 26 to "ContentLocationCode",
            27 to "ContentLocationName", 40 to "SpecialInstructions", 42 to "ActionAdvised", 45 to "ReferenceService",
            47 to "ReferenceDate", 50 to "ReferenceNumber", 55 to "DateCreated", 60 to "TimeCreated", 62 to "DigitalCreationDate",
            63 to "DigitalCreationTime", 65 to "OriginatingProgram", 70 to "ProgramVersion", 80 to "Byline", 85 to "BylineTitle",
            90 to "City", 92 to "SubLocation", 95 to "Province/State", 100 to "Country/PrimaryLocationCode",
            101 to "Country/PrimaryLocationName", 103 to "OriginalTransmissionReference", 105 to "Headline", 110 to "Credit",
            115 to "Source", 116 to "CopyrightNotice", 120 to "Caption/Abstract", 122 to "Writer/Editor", 130 to "ImageType",
            131 to "ImageOrientation", 135 to "LanguageIdentifier",
        )
        private val repeating = setOf(4, 12, 20, 25, 26, 27, 45, 47, 50, 80, 85, 122)
        private val texts = setOf("Title", "Author", "Description", "Copyright", "Software", "Disclaimer", "Warning", "Source", "Comment")
        private const val MAX_TEXT = 1L shl 20

        /** Empty for any other format, or where [data] is cut short. */
        fun read(data: ByteArray): ImageFileBlocks = runCatching {
            when {
                PngChunkStrip.isPng(data) -> png(data)
                data.size > 4 && data.byte(0) == 0xFF && data.byte(1) == 0xD8 -> jpeg(data)
                else -> null
            }
        }.getOrNull() ?: ImageFileBlocks()

        private fun ByteArray.byte(at: Int) = this[at].toInt() and 0xFF
        private fun ByteArray.short(at: Int) = byte(at) shl 8 or byte(at + 1)
        private fun ByteArray.int(at: Int) = short(at).toLong() shl 16 or short(at + 2).toLong()
        private fun ByteArray.latin(from: Int, to: Int) = String(this, from, to - from, Charsets.ISO_8859_1)

        private fun jpeg(data: ByteArray): ImageFileBlocks {
            var jfif = emptyMap<String, Any>()
            var dpi: Double? = null
            var progressive = false
            var photoshop = ByteArray(0)
            var at = 2
            while (at + 4 <= data.size && data.byte(at) == 0xFF) {
                val marker = data.byte(at + 1)
                if (marker == 0xFF) {
                    at++
                    continue
                }
                if (marker == 0xDA) break
                val start = at + 4
                val end = at + 2 + data.short(at + 2)
                if (end < start || end > data.size) break
                if (marker == 0xE0 && end - start >= 12 && data.latin(start, start + 5) == "JFIF\u0000") {
                    val unit = data.byte(start + 7)
                    val across = data.short(start + 8)
                    jfif = mapOf(
                        "JFIFVersion" to listOf(data.byte(start + 5), data.byte(start + 6) shr 4, data.byte(start + 6) and 15).map { it.toDouble() },
                        "DensityUnit" to unit.toDouble(), "XDensity" to across.toDouble(), "YDensity" to data.short(start + 10).toDouble(),
                    )
                    dpi = if (unit == 1) across.toDouble() else if (unit == 2) across * 2.54 else null
                }
                if (marker == 0xC2) progressive = true
                if (marker == 0xED && end - start > 14 && data.latin(start, start + 14) == "Photoshop 3.0\u0000") photoshop += data.copyOfRange(start + 14, end)
                at = end
            }
            if (jfif.isNotEmpty() && progressive) jfif = jfif + ("IsProgressive" to 1.0)
            return ImageFileBlocks(iptc = resources(photoshop), jfif = jfif, dpi = dpi)
        }

        // 0404 is iptc
        private fun resources(data: ByteArray): Map<String, Any> {
            var at = 0
            while (at + 12 <= data.size && data.latin(at, at + 4) == "8BIM") {
                val id = data.short(at + 4)
                val name = data.byte(at + 6) + 1
                val sized = at + 6 + name + (name and 1)
                if (sized + 4 > data.size) break
                val start = sized + 4
                val end = start + data.int(sized)
                if (end > data.size) break
                if (id == 0x0404) return iim(data.copyOfRange(start, end.toInt()))
                at = (end + (end - start and 1)).toInt()
            }
            return emptyMap()
        }

        private fun iim(data: ByteArray): Map<String, Any> {
            val found = LinkedHashMap<String, Any>()
            var at = 0
            while (at + 5 <= data.size && data.byte(at) == 0x1C) {
                val record = data.byte(at + 1)
                val number = data.byte(at + 2)
                val length = data.short(at + 3)
                // extended lengths: not text
                if (length and 0x8000 != 0 || at + 5 + length > data.size) break
                val key = records[number].takeIf { record == 2 }
                if (key != null) {
                    val value = text(data.copyOfRange(at + 5, at + 5 + length)).trim('\u0000', ' ')
                    if (value.isNotEmpty()) {
                        if (number in repeating) found[key] = (found[key] as? List<*>).orEmpty() + value else found[key] = value
                    }
                }
                at += 5 + length
            }
            return found
        }

        private fun text(bytes: ByteArray): String = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1)
        }

        private fun png(data: ByteArray): ImageFileBlocks {
            val found = LinkedHashMap<String, Any>()
            var dpi: Double? = null
            var at = 8
            while (at + 12 <= data.size) {
                val length = data.int(at)
                val start = at + 8
                val end = start + length
                if (end + 4 > data.size) break
                val body by lazy(LazyThreadSafetyMode.NONE) { data.copyOfRange(start, end.toInt()) }
                when (data.latin(at + 4, at + 8)) {
                    "IHDR" -> found["InterlaceType"] = body.byte(12).toDouble()
                    "gAMA" -> found["Gamma"] = body.int(0) / 100_000.0
                    "sRGB" -> found["sRGBIntent"] = body.byte(0).toDouble()
                    "cHRM" -> found["Chromaticities"] = List(8) { body.int(it * 4) / 100_000.0 }
                    "pHYs" -> if (body.byte(8) == 1) {
                        found["XPixelsPerMeter"] = body.int(0).toDouble()
                        found["YPixelsPerMeter"] = body.int(4).toDouble()
                        dpi = body.int(0) * 0.0254
                    } else if (body.int(0) > 0) {
                        found["PixelAspectRatio"] = body.int(4).toDouble() / body.int(0)
                    }
                    "tEXt", "zTXt", "iTXt" -> runCatching { chunkText(data.latin(at + 4, at + 8), body) }.getOrNull()
                        ?.let { (key, value) -> if (key in texts && value.isNotBlank()) found[key] = value.trim() }
                }
                at = (end + 4).toInt()
            }
            return ImageFileBlocks(png = found, dpi = dpi)
        }

        private fun chunkText(type: String, body: ByteArray): Pair<String, String> {
            fun zero(from: Int): Int = (from until body.size).first { body[it] == 0.toByte() }
            val split = zero(0)
            val key = body.latin(0, split)
            val rest = split + 1
            return key to when (type) {
                "tEXt" -> body.latin(rest, body.size)
                "zTXt" -> String(PdfFilters.inflate(body.copyOfRange(rest + 1, body.size), MAX_TEXT), Charsets.ISO_8859_1)
                else -> {
                    val value = body.copyOfRange(zero(zero(rest + 2) + 1) + 1, body.size)
                    String(if (body.byte(rest) == 1) PdfFilters.inflate(value, MAX_TEXT) else value, Charsets.UTF_8)
                }
            }
        }
    }
}
