package com.delphi.delphitools.tools.devtools

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Why an age file could not be written or read. [scrypt]: its header names a passphrase. */
class AgeFailure(val reason: Reason, val scrypt: Boolean = false) : Exception(reason.name) {
    enum class Reason {
        /** No passphrase or identity opened any stanza. */
        NoMatch,
        BadMac,
        Header,
        Payload,
        Armour,

        /** More scrypt memory than typage reads. */
        WorkFactor,

        /** More scrypt memory than the device has free. */
        Memory,
        Read,
    }
}

/**
 * dt-ios AgeFormat: the age v1 file format (https://age-encryption.org/v1), as typage 0.3 writes and reads it: X25519
 * and scrypt stanzas, the header MAC, the 64 KiB ChaCha20-Poly1305 payload and ASCII armour. Files stream through.
 */
internal object AgeFormat {
    const val VERSION = "age-encryption.org/v1"
    const val ARMOUR_BEGIN = "-----BEGIN AGE ENCRYPTED FILE-----"
    const val ARMOUR_END = "-----END AGE ENCRYPTED FILE-----"

    /** What typage writes. */
    const val WORK_FACTOR = 18

    /** The most typage reads: 1 GiB of scrypt memory. */
    const val MAX_WORK_FACTOR = 20
    const val CHUNK_SIZE = 64 * 1024
    const val TAG_SIZE = 16

    private const val MAX_BLANK = 4096
    private const val MAX_HEADER = 1 shl 20
    private const val RECIPIENT_PREFIX = "age"
    private const val IDENTITY_PREFIX = "age-secret-key-"

    /** What a job needs besides its files. [progress] gets 0 to 1; [check] throws to cancel. */
    class Run(val memory: (Int) -> ScryptMemory, val check: () -> Unit = {}, val progress: (Double) -> Unit = {})

    /** A new X25519 identity and its recipient, as `AGE-SECRET-KEY-1…` and `age1…`. */
    fun generateIdentity(): Pair<String, String> {
        val key = X25519.privateKey()
        return Bech32.encode(IDENTITY_PREFIX, key).uppercase() to Bech32.encode(RECIPIENT_PREFIX, X25519.publicKey(key))
    }

    fun recipientBytes(text: String): ByteArray? = if (text.startsWith("age1")) keyBytes(text, RECIPIENT_PREFIX) else null

    fun identityBytes(text: String): ByteArray? = if (text.startsWith("AGE-SECRET-KEY-1")) keyBytes(text, IDENTITY_PREFIX) else null

    private fun keyBytes(text: String, prefix: String) = Bech32.decode(text)?.takeIf { it.first == prefix && it.second.size == X25519.SIZE }?.second

    /** Encrypts [input] of [size] bytes with a passphrase, or else to the `age1…` recipients. */
    fun encrypt(
        input: InputStream, size: Long, output: OutputStream, passphrase: String?, recipients: List<String>, armour: Boolean, run: Run,
        workFactor: Int = WORK_FACTOR,
    ) {
        val fileKey = random(16)
        val stanzas = if (passphrase != null) {
            val salt = random(16)
            val key = scryptKey(passphrase, salt, workFactor, run)
            listOf(Stanza(listOf("scrypt", encodeBase64(salt), "$workFactor"), seal(fileKey, key)))
        } else {
            recipients.map { text ->
                val recipient = recipientBytes(text) ?: throw AgeFailure(AgeFailure.Reason.Header)
                val ephemeral = X25519.privateKey()
                val share = X25519.publicKey(ephemeral)
                val secret = X25519.sharedSecret(ephemeral, recipient) ?: throw AgeFailure(AgeFailure.Reason.Header)
                Stanza(listOf("X25519", encodeBase64(share)), seal(fileKey, wrapKey(secret, share + recipient)))
            }
        }
        val header = "$VERSION\n${stanzas.joinToString("") { it.encoded }}---".toByteArray()
        val nonce = random(16)
        val writer = if (armour) AgeArmourSink(output) else output
        writer.write(header)
        writer.write(" ${encodeBase64(headerMac(fileKey, header))}\n".toByteArray())
        writer.write(nonce)

        val source = AgeFileSource(input, size)
        val reader = AgeReader(source)
        val cipher = ChunkCipher(Cipher.ENCRYPT_MODE, payloadKey(fileKey, nonce))
        var chunk = reader.read(CHUNK_SIZE)
        while (true) {
            run.check()
            val next = if (chunk.size == CHUNK_SIZE) reader.read(CHUNK_SIZE) else ByteArray(0)
            writer.write(cipher.next(chunk, last = next.isEmpty()))
            run.progress(source.share)
            if (next.isEmpty()) break
            chunk = next
        }
        if (writer is AgeArmourSink) writer.finish()
    }

    /**
     * Decrypts a binary or armoured age file with a passphrase, or else with the `AGE-SECRET-KEY-1…` identities.
     * Throws [AgeFailure], or what [Run.check] throws.
     */
    fun decrypt(input: InputStream, size: Long, output: OutputStream, passphrase: String?, identities: List<String>, run: Run) {
        var scrypt = false
        try {
            val source = AgeFileSource(input, size)
            val reader = AgeReader(source)
            val body = if (isArmoured(reader)) AgeReader(AgeArmourSource(reader)) else reader
            val header = Header.parse(body, run)
            scrypt = header.stanzas.any { it.args[0] == "scrypt" }
            val fileKey = if (passphrase != null) unwrapScrypt(header.stanzas, passphrase, run) else unwrapX25519(header.stanzas, identities, run)
            if (!MessageDigest.isEqual(headerMac(fileKey, header.withoutMac), header.mac)) throw AgeFailure(AgeFailure.Reason.BadMac)

            val nonce = body.read(16)
            if (nonce.size != 16) throw AgeFailure(AgeFailure.Reason.Payload)
            val cipher = ChunkCipher(Cipher.DECRYPT_MODE, payloadKey(fileKey, nonce))
            val sealed = CHUNK_SIZE + TAG_SIZE
            var chunk = body.read(sealed)
            var first = true
            while (true) {
                run.check()
                val next = if (chunk.size == sealed) body.read(sealed) else ByteArray(0)
                if (chunk.size < TAG_SIZE) throw AgeFailure(AgeFailure.Reason.Payload)
                val plain = try {
                    cipher.next(chunk, last = next.isEmpty())
                } catch (_: GeneralSecurityException) {
                    throw AgeFailure(AgeFailure.Reason.Payload)
                }
                // only a sole chunk may be empty
                if (plain.isEmpty() && !first) throw AgeFailure(AgeFailure.Reason.Payload)
                output.write(plain)
                run.progress(source.share)
                if (next.isEmpty()) break
                first = false
                chunk = next
            }
        } catch (e: AgeFailure) {
            throw AgeFailure(e.reason, scrypt)
        } catch (_: IOException) {
            throw AgeFailure(AgeFailure.Reason.Read, scrypt)
        }
    }

    private fun unwrapScrypt(stanzas: List<Stanza>, passphrase: String, run: Run): ByteArray {
        val stanza = stanzas.firstOrNull { it.args[0] == "scrypt" } ?: throw AgeFailure(AgeFailure.Reason.NoMatch)
        val digits = stanza.args.getOrNull(2).orEmpty()
        val salt = stanza.args.getOrNull(1)?.let(::decodeBase64)
        if (stanzas.size != 1 || stanza.args.size != 3 || stanza.body.size != 32 || salt?.size != 16 ||
            digits.any { it !in '0'..'9' } || digits.isEmpty() || digits[0] == '0'
        ) {
            throw AgeFailure(AgeFailure.Reason.Header)
        }
        val logN = digits.takeIf { it.length <= 2 }?.toInt()?.takeIf { it <= MAX_WORK_FACTOR } ?: throw AgeFailure(AgeFailure.Reason.WorkFactor)
        return open(stanza.body, scryptKey(passphrase, salt, logN, run)) ?: throw AgeFailure(AgeFailure.Reason.NoMatch)
    }

    private fun unwrapX25519(stanzas: List<Stanza>, identities: List<String>, run: Run): ByteArray {
        val keys = identities.map { identityBytes(it) ?: throw AgeFailure(AgeFailure.Reason.Header) }
        for (key in keys) {
            val recipient = X25519.publicKey(key)
            for (stanza in stanzas) {
                run.check()
                if (stanza.args[0] != "X25519") continue
                val share = stanza.args.getOrNull(1)?.let(::decodeBase64)
                if (stanza.args.size != 2 || share?.size != X25519.SIZE || stanza.body.size != 32) throw AgeFailure(AgeFailure.Reason.Header)
                val secret = X25519.sharedSecret(key, share) ?: throw AgeFailure(AgeFailure.Reason.Header)
                open(stanza.body, wrapKey(secret, share + recipient))?.let { return it }
            }
        }
        throw AgeFailure(AgeFailure.Reason.NoMatch)
    }

    private fun random(count: Int) = ByteArray(count).also(SecureRandom()::nextBytes)

    private fun headerMac(fileKey: ByteArray, header: ByteArray) = hmacSha256(hkdfSha256(fileKey, ByteArray(0), "header".toByteArray()), header)

    private fun payloadKey(fileKey: ByteArray, nonce: ByteArray) = hkdfSha256(fileKey, nonce, "payload".toByteArray())

    private fun wrapKey(secret: ByteArray, salt: ByteArray) = hkdfSha256(secret, salt, "$VERSION/X25519".toByteArray())

    private fun scryptKey(passphrase: String, salt: ByteArray, logN: Int, run: Run) =
        Scrypt.derive(passphrase.toByteArray(), "$VERSION/scrypt".toByteArray() + salt, logN, length = 32, memory = run.memory, check = run.check)

    private val zeroNonce = ByteArray(12)

    // android and jdk names differ
    private fun chaCha(): Cipher = try {
        Cipher.getInstance("ChaCha20/Poly1305/NoPadding")
    } catch (_: GeneralSecurityException) {
        Cipher.getInstance("ChaCha20-Poly1305")
    }

    private fun Cipher.start(mode: Int, key: ByteArray, nonce: ByteArray) = init(mode, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))

    private fun seal(fileKey: ByteArray, key: ByteArray): ByteArray = chaCha().run {
        start(Cipher.ENCRYPT_MODE, key, zeroNonce)
        doFinal(fileKey)
    }

    private fun open(body: ByteArray, key: ByteArray): ByteArray? = try {
        chaCha().run {
            start(Cipher.DECRYPT_MODE, key, zeroNonce)
            doFinal(body)
        }
    } catch (_: GeneralSecurityException) {
        null
    }

    /** Seals or opens the payload's chunks in order. The nonce is an 11-byte big-endian counter, then 1 on the last chunk. */
    private class ChunkCipher(private val mode: Int, private val key: ByteArray) {
        private val cipher = chaCha()
        private var counter = 0L

        fun next(chunk: ByteArray, last: Boolean): ByteArray {
            val nonce = ByteArray(12)
            for (index in 0 until 8) nonce[10 - index] = (counter shr 8 * index).toByte()
            nonce[11] = if (last) 1 else 0
            counter++
            cipher.start(mode, key, nonce)
            return cipher.doFinal(chunk)
        }
    }

    private fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().withoutPadding().encodeToString(bytes)

    /** Canonical unpadded base64 only: anything that does not encode back the same is refused. */
    private fun decodeBase64(text: String): ByteArray? =
        runCatching { Base64.getDecoder().decode(text) }.getOrNull()?.takeIf { encodeBase64(it) == text }

    private class Stanza(val args: List<String>, val body: ByteArray) {
        /** Body lines of 64 columns; a body that fills its last line gets an empty one after it. */
        val encoded: String
            get() = buildString {
                append("-> ").append(args.joinToString(" ")).append('\n')
                for (start in 0..body.size step 48) append(encodeBase64(body.copyOfRange(start, minOf(start + 48, body.size)))).append('\n')
            }
    }

    /** [withoutMac] is everything the MAC covers, through `---`. */
    private class Header(val stanzas: List<Stanza>, val withoutMac: ByteArray, val mac: ByteArray) {
        companion object {
            fun parse(reader: AgeReader, run: Run): Header {
                val transcript = StringBuilder()
                fun bad(): Nothing = throw AgeFailure(AgeFailure.Reason.Header)
                fun line(): String {
                    run.check()
                    val bytes = reader.line() ?: bad()
                    if (transcript.length + bytes.size >= MAX_HEADER) bad()
                    if (bytes.any { it !in 32..126 }) bad()
                    return String(bytes, Charsets.US_ASCII).also { transcript.append(it).append('\n') }
                }
                if (line() != VERSION) bad()
                val stanzas = mutableListOf<Stanza>()
                while (true) {
                    val next = line()
                    val args = next.split(" ")
                    if (args.size >= 2 && args[0] == "->") {
                        if (args.any { it.isEmpty() }) bad()
                        val body = ByteArrayOutputStream()
                        do {
                            val part = line().takeIf { it.length <= 64 }?.let(::decodeBase64) ?: bad()
                            body.write(part, 0, part.size)
                        } while (part.size == 48)
                        stanzas += Stanza(args.drop(1), body.toByteArray())
                        continue
                    }
                    if (!next.startsWith("--- ")) bad()
                    val mac = decodeBase64(next.drop(4)) ?: bad()
                    return Header(stanzas, transcript.dropLast(next.length + 1 - 3).toString().toByteArray(), mac)
                }
            }
        }
    }

    /** Leading white space, then the armour's first line. */
    private fun isArmoured(reader: AgeReader): Boolean {
        var skip = 0
        while (isAgeBlank(reader.peek(skip) ?: return false)) if (++skip > MAX_BLANK) return false
        return ARMOUR_BEGIN.indices.all { reader.peek(skip + it) == ARMOUR_BEGIN[it].code }
    }
}
