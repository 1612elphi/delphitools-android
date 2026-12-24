package com.delphi.delphitools.tools.devtools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.log2

class FileEncrypterEngineTest {
    private val engine = FileEncrypterEngine
    private fun mode(text: String) = engine.detectMode(text.toByteArray())
    private fun by(text: String) = engine.encryptedWith(text.toByteArray())

    @Test
    fun detectsAgeFiles() {
        assertEquals(AgeMode.Decrypt, mode("age-encryption.org/v1\n-> scrypt "))
        assertEquals(AgeMode.Decrypt, mode("\n  -----BEGIN AGE ENCRYPTED FILE-----\nYWdl"))
        assertEquals(AgeMode.Encrypt, mode("hello"))
        assertEquals(AgeMode.Encrypt, mode(""))
        assertEquals(AgeMode.Encrypt, mode("age-encryption.org/v2\n"))
        assertEquals(AgeMethod.Key, by("age-encryption.org/v1\n-> X25519 abc\n"))
        assertEquals(AgeMethod.Passphrase, by("age-encryption.org/v1\n-> scrypt abc 18\n"))
        val armoured = "\n -----BEGIN AGE ENCRYPTED FILE-----\nYWdlLWVuY3J5cHRpb24ub3JnL3YxCi0+IHNjcnlwdCAvL1VuT1lZQTdIcUpWdzhs\n"
        assertEquals(AgeMethod.Passphrase, by(armoured.take(FileEncrypterEngine.HEAD_BYTES)))
        assertNull(by("hello"))
        assertNull(by("age-encryption.org/v1\n"))
    }

    @Test
    fun namesOutputs() {
        assertEquals("photo.jpg.age", engine.outputName("photo.jpg", AgeMode.Encrypt))
        assertEquals("photo.jpg", engine.outputName("photo.jpg.age", AgeMode.Decrypt))
        assertEquals("NOTES", engine.outputName("NOTES.AGE", AgeMode.Decrypt))
        assertEquals("secret.bin.decrypted", engine.outputName("secret.bin", AgeMode.Decrypt))
        assertEquals(".age.decrypted", engine.outputName(".age", AgeMode.Decrypt))
    }

    @Test
    fun measuresPassphrases() {
        assertEquals(0.0, engine.passphraseBits(""), 0.0)
        assertEquals(4 * log2(26.0), engine.passphraseBits("aaaa"), 1e-9)
        assertEquals(4 * log2(95.0), engine.passphraseBits("aA1!"), 1e-9)
    }

    @Test
    fun mapsFailures() {
        assertEquals(AgeProblem.Passphrase, engine.problem(true, true, AgeMethod.Passphrase))
        assertEquals(AgeProblem.Recipients, engine.problem(true, false, AgeMethod.Passphrase))
        assertEquals(AgeProblem.Unreadable, engine.problem(false, true, AgeMethod.Passphrase))
        assertEquals(AgeProblem.Key, engine.problem(true, false, AgeMethod.Key))
        assertEquals(AgeProblem.Scrypt, engine.problem(true, true, AgeMethod.Key))
        assertEquals(AgeProblem.Unreadable, engine.problem(false, false, AgeMethod.Key))
    }

    @Test
    fun parsesKeyLists() {
        val (identity, one) = AgeFormat.generateIdentity()
        val two = AgeFormat.generateIdentity().second
        assertEquals(AgeKeys(listOf(one, two)), engine.parseRecipients("# alice\n$one\n\n  $two  \r\n"))
        val flipped = one.dropLast(1) + if (one.endsWith("q")) "p" else "q"
        assertEquals(AgeKeys(listOf(one), listOf(2, 3, 4)), engine.parseRecipients("$one\nssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAI user@host\n$flipped\nhello"))
        assertEquals(AgeKeys(), engine.parseRecipients(""))
        val file = engine.keyFile(identity, one, Instant.parse("2026-12-06T10:20:30.456Z"))
        assertEquals("# created: 2026-12-06T10:20:30Z\n# public key: $one\n$identity\n", file)
        assertEquals(AgeKeys(listOf(identity)), engine.parseIdentities(file))
        assertEquals(AgeKeys(invalid = listOf(1, 2)), engine.parseIdentities("$one\n${identity.lowercase()}"))
        assertTrue(engine.isIdentityFile(file.toByteArray()))
        assertFalse(engine.isIdentityFile(one.toByteArray()))
    }

    @Test
    fun plansTheFile() {
        val planned = engine.encryptPlan(65_537, null, false, null)
        assertEquals(2, planned.chunks)
        assertEquals("---", planned.lines.last()[0].text)
        assertEquals(1, engine.encryptPlan(0, null, false, null).chunks)
        val head = "age-encryption.org/v1\n-> scrypt AAAAAAAAAAAAAAAAAAAAAA 18\n${"B".repeat(43)}\n--- ${"C".repeat(43)}\nrest".toByteArray()
        val opened = engine.decryptPlan(planned.bytes, head, false)
        assertEquals(65_537L, opened.bytes)
        assertEquals(4, opened.lines.size)
        assertEquals("…", engine.decryptPlan(100, "age-encryption.org/v1\n-> X25519 abc".toByteArray(), false).lines.last()[0].text)
    }
}
