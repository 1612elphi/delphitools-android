package com.delphi.delphitools.tools.devtools

import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64

enum class AgeMode { Encrypt, Decrypt }

enum class AgeMethod { Passphrase, Key }

/** What a person can act on when a job fails. */
enum class AgeProblem { Passphrase, Recipients, Key, Scrypt, Unreadable, Read, Memory }

/** Keys found in a text, and the 1-based numbers of lines that hold no valid key. */
data class AgeKeys(val keys: List<String> = emptyList(), val invalid: List<Int> = emptyList())

/** dt-ios FileEncrypterLogic: mode detection, output names, passphrase strength, failures and key lists (web `file-encrypter/logic.ts`). */
internal object FileEncrypterEngine {
    private val binaryHeader = "${AgeFormat.VERSION}\n".toByteArray()

    /** Bytes enough to hold either header and the first stanza line, armoured or not. */
    const val HEAD_BYTES = 128

    // latin-1 trimStart
    private fun isBlank(byte: Byte) = isAgeBlank(byte.toInt()) || byte == 0xA0.toByte()

    private fun ByteArray.startsWith(start: ByteArray) = size >= start.size && start.indices.all { this[it] == start[it] }

    private fun latin(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)

    fun isArmoured(head: ByteArray): Boolean = latin(head.dropWhile(::isBlank).toByteArray()).startsWith(AgeFormat.ARMOUR_BEGIN)

    /** An age file, binary or armoured, decrypts; anything else encrypts. */
    fun detectMode(head: ByteArray): AgeMode = if (head.startsWith(binaryHeader) || isArmoured(head)) AgeMode.Decrypt else AgeMode.Encrypt

    fun outputName(name: String, mode: AgeMode): String {
        if (mode == AgeMode.Encrypt) return "$name.age"
        val bare = if (name.endsWith(".age", ignoreCase = true)) name.dropLast(4) else name
        return if (bare.isNotEmpty() && bare != name) bare else "$name.decrypted"
    }

    /** Bits for a passphrase drawn at random from the character classes it uses. */
    fun passphraseBits(passphrase: String): Double {
        fun has(kind: CharRange) = passphrase.any { it in kind }
        val other = passphrase.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' }
        val pool = (if (has('a'..'z')) 26 else 0) + (if (has('A'..'Z')) 26 else 0) + (if (has('0'..'9')) 10 else 0) + if (other) 33 else 0
        return PasswordEngine.passwordEntropy(passphrase.codePointCount(0, passphrase.length), pool)
    }

    fun problem(failure: AgeFailure, method: AgeMethod): AgeProblem = when (failure.reason) {
        AgeFailure.Reason.Read -> AgeProblem.Read
        AgeFailure.Reason.Memory -> AgeProblem.Memory
        // the web reads armour first
        AgeFailure.Reason.Armour -> AgeProblem.Unreadable
        else -> problem(failure.reason == AgeFailure.Reason.NoMatch, failure.scrypt, method)
    }

    fun problem(noMatch: Boolean, scrypt: Boolean, method: AgeMethod): AgeProblem = when {
        method == AgeMethod.Key && scrypt -> AgeProblem.Scrypt
        method == AgeMethod.Passphrase && !scrypt -> AgeProblem.Recipients
        !noMatch -> AgeProblem.Unreadable
        else -> if (method == AgeMethod.Key) AgeProblem.Key else AgeProblem.Passphrase
    }

    /** The bytes of an armoured head decoded as far as they go; binary heads as they are. */
    fun binaryHead(head: ByteArray): ByteArray {
        if (!isArmoured(head)) return head
        val body = latin(head).trim().lines().drop(1).takeWhile { !it.startsWith("-") }.joinToString("") { it.trim() }
        return runCatching { Base64.getDecoder().decode(body.take(body.length / 4 * 4)) }.getOrDefault(ByteArray(0))
    }

    /** How an age file was encrypted, from its first stanza; null when unknown. */
    fun encryptedWith(head: ByteArray): AgeMethod? {
        val text = latin(binaryHead(head))
        if (!text.startsWith("${AgeFormat.VERSION}\n-> ")) return null
        val stanza = text.drop(AgeFormat.VERSION.length + 4)
        if (stanza.isEmpty() || stanza[0].isWhitespace()) return null
        return if (stanza.startsWith("scrypt ")) AgeMethod.Passphrase else AgeMethod.Key
    }

    /** A file holding an age secret key. */
    fun isIdentityFile(head: ByteArray): Boolean = "AGE-SECRET-KEY-" in latin(head)

    // age's key file rules
    private fun parseKeys(text: String, valid: (String) -> Boolean): AgeKeys {
        val keys = mutableListOf<String>()
        val invalid = mutableListOf<Int>()
        text.split('\n').forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            if (valid(line)) keys += line else invalid += index + 1
        }
        return AgeKeys(keys, invalid)
    }

    /** `age1…` X25519 recipients; post-quantum, tag and SSH recipients are invalid here. */
    fun parseRecipients(text: String): AgeKeys = parseKeys(text) { AgeFormat.recipientBytes(it) != null }

    /** `AGE-SECRET-KEY-1…` identities. */
    fun parseIdentities(text: String): AgeKeys = parseKeys(text) { AgeFormat.identityBytes(it) != null }

    /** An identity file as age-keygen writes it. */
    fun keyFile(identity: String, recipient: String, created: Instant): String =
        "# created: ${created.truncatedTo(ChronoUnit.SECONDS)}\n# public key: $recipient\n$identity\n"

    enum class Ink { Plain, Muted, Accent }

    data class Run(val text: String, val ink: Ink = Ink.Plain)

    /** What the picture shows: the header's lines, armoured or not, and the payload's chunks. [bytes]: the output's size. */
    data class Plan(val armour: Boolean, val lines: List<List<Run>>, val chunks: Int, val bytes: Long)

    private fun dots(count: Int) = Run("·".repeat(count), Ink.Muted)

    /** The file that encrypting [size] bytes writes. [keys]: the recipients, or null for a passphrase. [written]: its first bytes, once it exists. */
    fun encryptPlan(size: Long, keys: Int?, armour: Boolean, written: ByteArray?): Plan {
        val planned = buildList {
            add(listOf(Run(AgeFormat.VERSION)))
            if (keys != null) {
                repeat(keys.coerceIn(1, 3)) {
                    add(listOf(Run("->", Ink.Accent), Run(" X25519 "), dots(43)))
                    add(listOf(dots(43)))
                }
                if (keys > 3) add(listOf(Run("…", Ink.Muted)))
            } else {
                add(listOf(Run("->", Ink.Accent), Run(" scrypt "), dots(22), Run(" ${AgeFormat.WORK_FACTOR}")))
                add(listOf(dots(43)))
            }
            add(listOf(Run("---", Ink.Accent), Run(" "), dots(43)))
        }
        val lines = written?.let(::headerLines)?.takeIf { it.isNotEmpty() } ?: planned
        val chunks = chunks(size)
        val binary = length(lines) + 16 + size + AgeFormat.TAG_SIZE.toLong() * chunks
        val armoured = AgeFormat.ARMOUR_BEGIN.length + 1 + (binary + 2) / 3 * 4 + (binary + 47) / 48 + AgeFormat.ARMOUR_END.length + 1
        return Plan(armour, lines, chunks, if (armour) armoured else binary)
    }

    /** The file that decrypting an age file of [size] bytes writes, from its first bytes. */
    fun decryptPlan(size: Long, head: ByteArray, armour: Boolean): Plan {
        val lines = headerLines(head).ifEmpty { listOf(listOf(Run(AgeFormat.VERSION, Ink.Muted))) }
        val sealed = AgeFormat.CHUNK_SIZE + AgeFormat.TAG_SIZE
        // 48 bytes a line
        val binary = if (armour) (size - AgeFormat.ARMOUR_BEGIN.length - AgeFormat.ARMOUR_END.length - 2) * 48 / 65 else size
        val payload = maxOf(0, binary - length(lines) - 16)
        val plain = maxOf(0, payload - AgeFormat.TAG_SIZE * maxOf(1, (payload + sealed - 1) / sealed))
        return Plan(armour, lines, chunks(plain), plain)
    }

    private fun chunks(size: Long) = maxOf(1, (size + AgeFormat.CHUNK_SIZE - 1) / AgeFormat.CHUNK_SIZE).toInt()

    private fun length(lines: List<List<Run>>) = lines.sumOf { line -> line.sumOf { it.text.length } + 1 }

    /** Lines of the age header from the head, as far as the MAC line, with the arrows lit. */
    private fun headerLines(head: ByteArray): List<List<Run>> {
        if (!head.startsWith(binaryHeader)) return emptyList()
        val lines = mutableListOf<List<Run>>()
        for (line in latin(head).split('\n').take(9)) {
            val arrow = listOf("->", "---").firstOrNull { line.startsWith("$it ") }
            lines += if (arrow != null) listOf(Run(arrow, Ink.Accent), Run(line.drop(arrow.length))) else listOf(Run(line))
            if (arrow == "---") return lines
        }
        lines += listOf(Run("…", Ink.Muted))
        return lines
    }
}
