package com.delphi.delphitools.tools.devtools

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal fun hmacSha256(key: ByteArray, vararg parts: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    // jca rejects empty keys
    mac.init(SecretKeySpec(if (key.isEmpty()) ByteArray(1) else key, "HmacSHA256"))
    parts.forEach(mac::update)
    return mac.doFinal()
}

/** HKDF-SHA-256 (RFC 5869). */
internal fun hkdfSha256(key: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
    val extracted = hmacSha256(salt, key)
    var out = ByteArray(0)
    var block = ByteArray(0)
    var counter = 1
    while (out.size < length) {
        block = hmacSha256(extracted, block, info, byteArrayOf(counter++.toByte()))
        out += block
    }
    return out.copyOf(length)
}

/**
 * X25519 (RFC 7748), a port of TweetNaCl's `crypto_scalarmult`: no branch or index depends on a secret.
 * The platform has XDH from API 33 only.
 */
internal object X25519 {
    const val SIZE = 32
    private val basePoint = ByteArray(SIZE).also { it[0] = 9 }
    private val a24 = LongArray(16).also {
        it[0] = 0xDB41
        it[1] = 1
    }

    fun privateKey(): ByteArray = ByteArray(SIZE).also(SecureRandom()::nextBytes)

    fun publicKey(privateKey: ByteArray): ByteArray = multiply(privateKey, basePoint)

    /** Null for a low-order [publicKey], whose secret is all zeros. */
    fun sharedSecret(privateKey: ByteArray, publicKey: ByteArray): ByteArray? =
        multiply(privateKey, publicKey).takeIf { secret -> secret.any { it != 0.toByte() } }

    fun multiply(scalar: ByteArray, point: ByteArray): ByteArray {
        val z = scalar.copyOf()
        z[31] = (z[31].toInt() and 127 or 64).toByte()
        z[0] = (z[0].toInt() and 248).toByte()
        val x = unpack(point)
        val a = LongArray(16)
        val b = x.copyOf()
        val c = LongArray(16)
        val d = LongArray(16)
        val e = LongArray(16)
        val f = LongArray(16)
        val wide = LongArray(31)
        a[0] = 1
        d[0] = 1
        for (i in 254 downTo 0) {
            val bit = (z[i shr 3].toInt() shr (i and 7) and 1).toLong()
            swap(a, b, bit)
            swap(c, d, bit)
            add(e, a, c)
            subtract(a, a, c)
            add(c, b, d)
            subtract(b, b, d)
            times(d, e, e, wide)
            times(f, a, a, wide)
            times(a, c, a, wide)
            times(c, b, e, wide)
            add(e, a, c)
            subtract(a, a, c)
            times(b, a, a, wide)
            subtract(c, d, f)
            times(a, c, a24, wide)
            add(a, a, d)
            times(c, c, a, wide)
            times(a, d, f, wide)
            times(d, b, x, wide)
            times(b, e, e, wide)
            swap(a, b, bit)
            swap(c, d, bit)
        }
        val inverse = c.copyOf()
        for (i in 253 downTo 0) {
            times(inverse, inverse, inverse, wide)
            if (i != 2 && i != 4) times(inverse, inverse, c, wide)
        }
        times(a, a, inverse, wide)
        return pack(a)
    }

    private fun add(out: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) out[i] = a[i] + b[i]
    }

    private fun subtract(out: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) out[i] = a[i] - b[i]
    }

    private fun times(out: LongArray, a: LongArray, b: LongArray, wide: LongArray) {
        wide.fill(0)
        for (i in 0 until 16) for (j in 0 until 16) wide[i + j] += a[i] * b[j]
        for (i in 0 until 15) wide[i] += 38 * wide[i + 16]
        wide.copyInto(out, 0, 0, 16)
        carry(out)
        carry(out)
    }

    private fun carry(o: LongArray) {
        for (i in 0 until 16) {
            o[i] += 1L shl 16
            val c = o[i] shr 16
            if (i < 15) o[i + 1] += c - 1 else o[0] += 38 * (c - 1)
            o[i] -= c shl 16
        }
    }

    private fun swap(p: LongArray, q: LongArray, bit: Long) {
        val mask = (bit - 1).inv()
        for (i in 0 until 16) {
            val t = mask and (p[i] xor q[i])
            p[i] = p[i] xor t
            q[i] = q[i] xor t
        }
    }

    private fun unpack(bytes: ByteArray): LongArray {
        val out = LongArray(16) { (bytes[it * 2].toLong() and 0xFF) + (bytes[it * 2 + 1].toLong() and 0xFF shl 8) }
        out[15] = out[15] and 0x7FFF
        return out
    }

    private fun pack(value: LongArray): ByteArray {
        val t = value.copyOf()
        val m = LongArray(16)
        repeat(3) { carry(t) }
        repeat(2) {
            m[0] = t[0] - 0xFFED
            for (i in 1 until 15) {
                m[i] = t[i] - 0xFFFF - (m[i - 1] shr 16 and 1)
                m[i - 1] = m[i - 1] and 0xFFFF
            }
            m[15] = t[15] - 0x7FFF - (m[14] shr 16 and 1)
            val borrow = m[15] shr 16 and 1
            m[14] = m[14] and 0xFFFF
            swap(t, m, 1 - borrow)
        }
        return ByteArray(SIZE) { (t[it / 2] shr (it % 2 * 8)).toByte() }
    }
}

/** Working memory for scrypt outside the Java heap: work factor 18 needs 256 MiB, more than most heaps. */
internal interface ScryptMemory : AutoCloseable {
    val buffer: ByteBuffer
}

/** scrypt with p = 1 (RFC 7914): PBKDF2-HMAC-SHA256 around ROMix of Salsa20/8 BlockMix. */
internal object Scrypt {
    /** [check] throws to cancel. */
    fun derive(
        password: ByteArray, salt: ByteArray, logN: Int, r: Int = 8, length: Int,
        memory: (Int) -> ScryptMemory, check: () -> Unit = {},
    ): ByteArray {
        val n = 1 shl logN
        val words = 32 * r
        val block = pbkdf2(password, salt, 128 * r)
        val x = IntArray(words)
        val y = IntArray(words)
        val row = IntArray(words)
        val t = IntArray(16)
        little(block).get(x)
        memory(Math.multiplyExact(n, words * 4)).use { held ->
            val v = held.buffer.order(ByteOrder.nativeOrder()).asIntBuffer()
            for (index in 0 until n) {
                if (index and 1023 == 0) check()
                v.put(x)
                mix(x, y, t, r)
            }
            for (index in 0 until n) {
                if (index and 1023 == 0) check()
                v.position((x[(2 * r - 1) * 16] and (n - 1)) * words)
                v.get(row)
                for (word in 0 until words) x[word] = x[word] xor row[word]
                mix(x, y, t, r)
            }
        }
        little(block).put(x)
        return pbkdf2(password, block, length)
    }

    private fun little(bytes: ByteArray): IntBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()

    /** One iteration. */
    private fun pbkdf2(password: ByteArray, salt: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        for (index in 0 until (length + 31) / 32) {
            val block = hmacSha256(password, salt, ByteBuffer.allocate(4).putInt(index + 1).array())
            block.copyInto(out, index * 32, 0, minOf(32, length - index * 32))
        }
        return out
    }

    /** BlockMix of [b] in place; [out] and [t] are scratch. */
    private fun mix(b: IntArray, out: IntArray, t: IntArray, r: Int) {
        System.arraycopy(b, (2 * r - 1) * 16, t, 0, 16)
        for (index in 0 until 2 * r) {
            val from = index * 16
            for (word in 0 until 16) t[word] = t[word] xor b[from + word]
            salsa8(t)
            System.arraycopy(t, 0, out, (index / 2 + if (index and 1 == 0) 0 else r) * 16, 16)
        }
        System.arraycopy(out, 0, b, 0, b.size)
    }

    private fun salsa8(b: IntArray) {
        var x0 = b[0]
        var x1 = b[1]
        var x2 = b[2]
        var x3 = b[3]
        var x4 = b[4]
        var x5 = b[5]
        var x6 = b[6]
        var x7 = b[7]
        var x8 = b[8]
        var x9 = b[9]
        var x10 = b[10]
        var x11 = b[11]
        var x12 = b[12]
        var x13 = b[13]
        var x14 = b[14]
        var x15 = b[15]
        repeat(4) {
            x4 = x4 xor (x0 + x12).rotateLeft(7)
            x8 = x8 xor (x4 + x0).rotateLeft(9)
            x12 = x12 xor (x8 + x4).rotateLeft(13)
            x0 = x0 xor (x12 + x8).rotateLeft(18)
            x9 = x9 xor (x5 + x1).rotateLeft(7)
            x13 = x13 xor (x9 + x5).rotateLeft(9)
            x1 = x1 xor (x13 + x9).rotateLeft(13)
            x5 = x5 xor (x1 + x13).rotateLeft(18)
            x14 = x14 xor (x10 + x6).rotateLeft(7)
            x2 = x2 xor (x14 + x10).rotateLeft(9)
            x6 = x6 xor (x2 + x14).rotateLeft(13)
            x10 = x10 xor (x6 + x2).rotateLeft(18)
            x3 = x3 xor (x15 + x11).rotateLeft(7)
            x7 = x7 xor (x3 + x15).rotateLeft(9)
            x11 = x11 xor (x7 + x3).rotateLeft(13)
            x15 = x15 xor (x11 + x7).rotateLeft(18)
            x1 = x1 xor (x0 + x3).rotateLeft(7)
            x2 = x2 xor (x1 + x0).rotateLeft(9)
            x3 = x3 xor (x2 + x1).rotateLeft(13)
            x0 = x0 xor (x3 + x2).rotateLeft(18)
            x6 = x6 xor (x5 + x4).rotateLeft(7)
            x7 = x7 xor (x6 + x5).rotateLeft(9)
            x4 = x4 xor (x7 + x6).rotateLeft(13)
            x5 = x5 xor (x4 + x7).rotateLeft(18)
            x11 = x11 xor (x10 + x9).rotateLeft(7)
            x8 = x8 xor (x11 + x10).rotateLeft(9)
            x9 = x9 xor (x8 + x11).rotateLeft(13)
            x10 = x10 xor (x9 + x8).rotateLeft(18)
            x12 = x12 xor (x15 + x14).rotateLeft(7)
            x13 = x13 xor (x12 + x15).rotateLeft(9)
            x14 = x14 xor (x13 + x12).rotateLeft(13)
            x15 = x15 xor (x14 + x13).rotateLeft(18)
        }
        b[0] += x0
        b[1] += x1
        b[2] += x2
        b[3] += x3
        b[4] += x4
        b[5] += x5
        b[6] += x6
        b[7] += x7
        b[8] += x8
        b[9] += x9
        b[10] += x10
        b[11] += x11
        b[12] += x12
        b[13] += x13
        b[14] += x14
        b[15] += x15
    }
}

/** BIP 173 Bech32 as typage uses it: one case throughout, 90 characters at most, zero padding bits. */
internal object Bech32 {
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val generator = intArrayOf(0x3B6A57B2, 0x26508E6D, 0x1EA119FA, 0x3D4233DD, 0x2A1462B3)

    private fun polymod(values: List<Int>): Int = values.fold(1) { check, value ->
        val top = check ushr 25
        generator.foldIndexed(check and 0x1FFFFFF shl 5 xor value) { bit, sum, word -> if (top shr bit and 1 == 1) sum xor word else sum }
    }

    private fun expand(prefix: String) = prefix.map { it.code shr 5 } + 0 + prefix.map { it.code and 31 }

    /** 8-bit groups to 5-bit, or back; null when the leftover bits are not zero padding. */
    private fun regroup(data: List<Int>, from: Int, to: Int, pad: Boolean): List<Int>? {
        var accumulator = 0
        var bits = 0
        val out = mutableListOf<Int>()
        val mask = (1 shl to) - 1
        for (value in data) {
            accumulator = (accumulator shl from or value) and 0xFFF
            bits += from
            while (bits >= to) {
                bits -= to
                out += accumulator shr bits and mask
            }
        }
        val rest = accumulator shl (to - bits) and mask
        if (pad && bits > 0) out += rest
        return if (!pad && (bits >= from || rest != 0)) null else out
    }

    /** Lower case. */
    fun encode(prefix: String, bytes: ByteArray): String {
        val data = regroup(bytes.map { it.toInt() and 0xFF }, 8, 5, true).orEmpty()
        val check = polymod(expand(prefix) + data + List(6) { 0 }) xor 1
        val sum = List(6) { check shr 5 * (5 - it) and 31 }
        return prefix + "1" + (data + sum).joinToString("") { CHARSET[it].toString() }
    }

    /** The lower-cased prefix and the bytes. */
    fun decode(text: String): Pair<String, ByteArray>? {
        if (text.length > 90 || text.any { it.code !in 33..126 } || text.lowercase() != text && text.uppercase() != text) return null
        val lower = text.lowercase()
        val separator = lower.lastIndexOf('1')
        if (separator < 1 || lower.length - separator <= 6) return null
        val prefix = lower.take(separator)
        val data = lower.drop(separator + 1).map(CHARSET::indexOf)
        if (data.any { it < 0 } || polymod(expand(prefix) + data) != 1) return null
        val bytes = regroup(data.dropLast(6), 5, 8, false) ?: return null
        return prefix to ByteArray(bytes.size) { bytes[it].toByte() }
    }
}
