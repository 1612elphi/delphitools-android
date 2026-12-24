package com.delphi.delphitools.tools.devtools

import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

/** Pulls bytes in pieces; an empty piece is the end. */
internal fun interface AgeSource {
    fun pull(): ByteArray
}

/** Reads a stream and counts what it read. [size] is 0 when unknown. */
internal class AgeFileSource(private val input: InputStream, private val size: Long) : AgeSource {
    private val buffer = ByteArray(1 shl 17)
    private var done = 0L

    /** Bytes read so far, as a share of the file. */
    val share get() = if (size <= 0) 0.0 else minOf(1.0, done.toDouble() / size)

    override fun pull(): ByteArray {
        val count = input.read(buffer)
        if (count <= 0) return ByteArray(0)
        done += count
        return buffer.copyOf(count)
    }
}

/** ASCII white space, as the format allows round armour. */
internal fun isAgeBlank(byte: Int) = byte in 9..13 || byte == 32

/** Buffers a source for exact reads, lines and look-ahead. */
internal class AgeReader(private val source: AgeSource) {
    private var buffer = ByteArray(0)
    private var start = 0
    private var ended = false

    private val available get() = buffer.size - start

    /** False at the end. */
    private fun more(): Boolean {
        if (ended) return false
        val piece = source.pull()
        if (piece.isEmpty()) {
            ended = true
            return false
        }
        val kept = available
        val next = ByteArray(kept + piece.size)
        buffer.copyInto(next, 0, start)
        piece.copyInto(next, kept)
        buffer = next
        start = 0
        return true
    }

    /** The byte [offset] past the next one, 0 to 255; null past the end. */
    fun peek(offset: Int): Int? {
        while (available <= offset) if (!more()) return null
        return buffer[start + offset].toInt() and 0xFF
    }

    /** [count] bytes, fewer only at the end. */
    fun read(count: Int): ByteArray {
        while (available < count) if (!more()) break
        val end = start + minOf(count, available)
        return buffer.copyOfRange(start, end).also { start = end }
    }

    /** The bytes before the next newline; null at the end or past [MAX_LINE]. [loose]: the last line needs no newline. */
    fun line(loose: Boolean = false): ByteArray? {
        var scanned = 0
        while (true) {
            for (at in start + scanned until buffer.size) {
                if (buffer[at] == '\n'.code.toByte()) return buffer.copyOfRange(start, at).also { start = at + 1 }
            }
            scanned = available
            if (scanned > MAX_LINE) return null
            if (!more()) return if (loose && scanned > 0) read(scanned) else null
        }
    }

    /** True when only white space is left. */
    fun atBlankEnd(): Boolean {
        while (true) {
            if (!isAgeBlank(peek(0) ?: return true)) return false
            start++
        }
    }

    private companion object {
        // binary files have no lines
        const val MAX_LINE = 4096
    }
}

/** Decodes ASCII armour as typage reads it: white space around, CRLF or LF, 64-column base64 lines, the last one shorter and padded. */
internal class AgeArmourSource(private val reader: AgeReader) : AgeSource {
    private var begun = false
    private var finished = false
    private var lines = 0

    private fun nextLine(): String = String(reader.line(loose = true) ?: throw AgeFailure(AgeFailure.Reason.Armour), Charsets.ISO_8859_1).removeSuffix("\r")

    private fun isEnd(line: String) = line.trimEnd { isAgeBlank(it.code) } == AgeFormat.ARMOUR_END

    private fun check(valid: Boolean) {
        if (!valid) throw AgeFailure(AgeFailure.Reason.Armour)
    }

    override fun pull(): ByteArray {
        if (finished) return ByteArray(0)
        if (!begun) {
            reader.atBlankEnd()
            check(nextLine() == AgeFormat.ARMOUR_BEGIN)
            begun = true
        }
        val out = ByteArray(PIECE)
        var size = 0
        while (size + 48 <= PIECE) {
            val line = nextLine()
            // first line must hold data
            if (isEnd(line) && lines > 0) {
                end()
                break
            }
            check(line.length in 1..64 && line.length % 4 == 0)
            val data = runCatching { Base64.getDecoder().decode(line) }.getOrNull() ?: throw AgeFailure(AgeFailure.Reason.Armour)
            lines++
            data.copyInto(out, size)
            size += data.size
            if (line.length < 64 || line.endsWith("=")) {
                check(isEnd(nextLine()))
                end()
                break
            }
        }
        return out.copyOf(size)
    }

    private fun end() {
        finished = true
        check(reader.atBlankEnd())
    }

    private companion object {
        const val PIECE = 1 shl 16
    }
}

/** Writes ASCII armour, 48 bytes to a line; [finish] writes the END line. */
internal class AgeArmourSink(private val output: OutputStream) : OutputStream() {
    private var pending = ByteArray(0)
    private val encoder = Base64.getMimeEncoder(64, byteArrayOf('\n'.code.toByte()))

    init {
        output.write("${AgeFormat.ARMOUR_BEGIN}\n".toByteArray())
    }

    override fun write(byte: Int) = write(byteArrayOf(byte.toByte()))

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        val all = pending + bytes.copyOfRange(offset, offset + length)
        val whole = all.size / 48 * 48
        if (whole > 0) lines(all.copyOf(whole))
        pending = all.copyOfRange(whole, all.size)
    }

    fun finish() {
        if (pending.isNotEmpty()) lines(pending)
        pending = ByteArray(0)
        output.write("${AgeFormat.ARMOUR_END}\n".toByteArray())
    }

    private fun lines(bytes: ByteArray) {
        output.write(encoder.encode(bytes))
        output.write('\n'.code)
    }
}
