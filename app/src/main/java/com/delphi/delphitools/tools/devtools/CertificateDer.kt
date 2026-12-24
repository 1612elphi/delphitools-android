package com.delphi.delphitools.tools.devtools

import java.util.Base64

/** One DER element: its identifier byte, its contents and the whole encoding. */
class DerElement(val tag: Int, val body: ByteArray, val whole: ByteArray)

/** A failure with the web's message; [bad] is what the web reports for a missing element. */
class DerFailure(override val message: String) : Exception(message) {
    companion object {
        fun bad() = DerFailure("Bad DER")
    }
}

/** dt-ios DER: a reader with strict lengths and single-byte tags, as the web's `cert-decoder/der.ts`. */
object Der {
    const val OID = 0x06
    const val BOOLEAN = 0x01
    const val INTEGER = 0x02
    const val BIT_STRING = 0x03
    const val OCTET_STRING = 0x04

    fun read(bytes: ByteArray, at: Int = 0): DerElement {
        if (at + 2 > bytes.size) throw DerFailure("Truncated DER")
        val tag = bytes[at].toInt() and 0xFF
        if (tag and 0x1F == 0x1F) throw DerFailure("Unsupported tag")
        var length = (bytes[at + 1].toInt() and 0xFF).toLong()
        var start = at + 2
        if (length and 0x80 != 0L) {
            val digits = (length and 0x7F).toInt()
            if (digits !in 1..4) throw DerFailure("Bad DER length")
            if (start + digits > bytes.size) throw DerFailure("Truncated DER")
            length = 0
            repeat(digits) { length = length * 256 + (bytes[start + it].toInt() and 0xFF) }
            start += digits
        }
        val end = start + length
        if (end > bytes.size) throw DerFailure("Truncated DER")
        return DerElement(tag, bytes.copyOfRange(start, end.toInt()), bytes.copyOfRange(at, end.toInt()))
    }

    fun children(element: DerElement): List<DerElement> = buildList {
        var at = 0
        while (at < element.body.size) {
            val child = read(element.body, at)
            add(child)
            at += child.whole.size
        }
    }

    /** The single element a body wraps: an OCTET STRING's value, an explicit tag's content. */
    fun inner(element: DerElement): DerElement = read(element.body)

    fun element(list: List<DerElement>, index: Int): DerElement = list.getOrNull(index) ?: throw DerFailure.bad()

    fun oid(body: ByteArray): String {
        if (body.isEmpty()) throw DerFailure("Bad OID")
        val parts = mutableListOf<ULong>()
        var value = 0uL
        for (byte in body) {
            value = value * 128u + (byte.toInt() and 0x7F).toULong()
            if (byte < 0) continue
            if (parts.isEmpty()) {
                val first = minOf(2uL, value / 40u)
                parts += first
                parts += value - first * 40u
            } else {
                parts += value
            }
            value = 0uL
        }
        return parts.joinToString(".")
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString(":") { byte ->
        val value = byte.toInt() and 0xFF
        "${DIGITS[value shr 4]}${DIGITS[value and 0xF]}"
    }

    /** An INTEGER's magnitude bytes, without the sign pad. */
    fun unsigned(body: ByteArray): ByteArray = if (body.size > 1 && body[0] == 0.toByte()) body.copyOfRange(1, body.size) else body

    fun bitLength(body: ByteArray): Int {
        val bytes = unsigned(body)
        val top = (bytes.firstOrNull()?.toInt() ?: 0) and 0xFF
        return if (top == 0) 0 else (bytes.size - 1) * 8 + (32 - top.countLeadingZeroBits())
    }

    /** UTCTime (0x17) or GeneralizedTime (0x18) as epoch seconds; both are UTC, as DER requires. */
    fun time(element: DerElement): Long {
        val utc = element.tag == 0x17
        val text = String(element.body, Charsets.ISO_8859_1)
        val width = if (utc) 12 else 14
        fun digits(part: String) = part.all { it in '0'..'9' }
        if (text.length <= width || text.last() != 'Z' || !digits(text.take(width))) throw DerFailure("Bad time")
        val rest = text.substring(width, text.length - 1)
        val fraction = !utc && rest.startsWith(".") && rest.length > 1 && digits(rest.drop(1))
        if (rest.isNotEmpty() && !fraction) throw DerFailure("Bad time")
        val yearDigits = width - 10
        val written = text.take(yearDigits).toInt()
        val fields = text.substring(yearDigits, width).chunked(2).map { it.toInt() }
        // Date.UTC reads years 0 to 99 as 1900s
        val year = when {
            utc -> if (written >= 50) 1900 + written else 2000 + written
            written <= 99 -> 1900 + written
            else -> written
        }
        val month = fields[0] - 1
        val days = daysFromCivil(year + month.floorDiv(12), month.mod(12) + 1, 1) + fields[1] - 1
        return days * 86_400 + fields[2] * 3_600 + fields[3] * 60 + fields[4]
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date, month 1 to 12. */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = y.floorDiv(400)
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097L + dayOfEra - 719_468
    }

    /** Any of the directory string types as text. */
    fun text(element: DerElement): String {
        val body = element.body
        fun starts(vararg mark: Int) = body.size >= mark.size && mark.indices.all { body[it] == mark[it].toByte() }
        return when (element.tag) {
            0x1C -> buildString {
                for (at in 0..body.size - 4 step 4) {
                    val point = (0 until 4).fold(0L) { sum, index -> sum shl 8 or (body[at + index].toLong() and 0xFF) }
                    if (point > 0x10FFFF || point in 0xD800..0xDFFF) throw DerFailure.bad()
                    appendCodePoint(point.toInt())
                }
            }
            // TextDecoder drops byte order marks
            0x0C -> String(body, Charsets.UTF_8).removePrefix("\uFEFF")
            0x1E -> {
                val from = if (starts(0xFE, 0xFF)) 2 else 0
                String(body, from, body.size - from, Charsets.UTF_16BE)
            }
            else -> String(body, Charsets.ISO_8859_1)
        }
    }

    /** atob's forgiving base64, after stripping white space. */
    fun fromBase64(text: String): ByteArray {
        var clean = text.filterNot(::isBlank)
        if (clean.length % 4 == 0) clean = clean.removeSuffix("=").removeSuffix("=")
        val valid = clean.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' }
        if (clean.isEmpty() || !valid || clean.length % 4 == 1) throw DerFailure("Not base64")
        return Base64.getDecoder().decode(clean)
    }

    /** White space as JavaScript's `\s`. */
    fun isBlank(char: Char) = char.isWhitespace() || char == '\uFEFF'

    fun toPem(der: ByteArray, label: String): String =
        "-----BEGIN $label-----\n${Base64.getEncoder().encodeToString(der).chunked(64).joinToString("\n")}\n-----END $label-----\n"

    private const val DIGITS = "0123456789ABCDEF"
}
