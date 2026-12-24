package com.delphi.delphitools.tools.devtools

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException

private fun hex(text: String) = text.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

internal fun heapMemory(size: Int) = object : ScryptMemory {
    override val buffer: ByteBuffer = ByteBuffer.allocateDirect(size)
    override fun close() = Unit
}

class AgePrimitivesTest {
    @Test
    fun x25519MatchesRfc7748() {
        // section 5.2
        assertArrayEquals(
            hex("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552"),
            X25519.multiply(hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"), hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")),
        )
        assertArrayEquals(
            hex("95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957"),
            X25519.multiply(hex("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d"), hex("e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493")),
        )
        // iterated 1000 times
        var k = ByteArray(32).also { it[0] = 9 }
        var u = k
        repeat(1000) { X25519.multiply(k, u).let { next -> u = k; k = next } }
        assertArrayEquals(hex("684cf59ba83309552800ef566f2f4d3c1c3887c49360e3875f2eb94d99532c51"), k)
        // section 6.1
        val alice = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bob = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        assertArrayEquals(hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"), X25519.publicKey(alice))
        val secret = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")
        assertArrayEquals(secret, X25519.sharedSecret(alice, X25519.publicKey(bob)))
        assertArrayEquals(secret, X25519.sharedSecret(bob, X25519.publicKey(alice)))
        assertNull(X25519.sharedSecret(alice, ByteArray(32)))
    }

    @Test
    fun hkdfMatchesRfc5869() {
        val ikm = ByteArray(22) { 0x0B }
        assertArrayEquals(
            hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"),
            hkdfSha256(ikm, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42),
        )
        assertArrayEquals(hex("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"), hkdfSha256(ikm, ByteArray(0), ByteArray(0), 42))
    }

    @Test
    fun scryptMatchesRfc7914() {
        assertArrayEquals(
            hex("77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede21442fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906"),
            Scrypt.derive(ByteArray(0), ByteArray(0), 4, 1, 64, ::heapMemory),
        )
        // p = 1, n = 16384
        assertArrayEquals(
            hex("7023bdcb3afd7348461c06cd81fd38ebfda8fbba904f8e3ea9b543f6545da1f2d5432955613f0fcf62d49705242a9af9e61e85dc0d651e40dfcf017b45575887"),
            Scrypt.derive("pleaseletmein".toByteArray(), "SodiumChloride".toByteArray(), 14, 8, 64, ::heapMemory),
        )
        assertThrows(CancellationException::class.java) {
            Scrypt.derive(ByteArray(0), ByteArray(0), 4, 1, 64, ::heapMemory, check = { throw CancellationException() })
        }
    }

    @Test
    fun bech32KeepsOneCase() {
        assertEquals("a", Bech32.decode("A12UEL5L")?.first)
        assertNotNull(Bech32.decode("a12uel5l"))
        assertNull(Bech32.decode("A12uel5l"))
        assertNull(Bech32.decode("a12uel5m"))
    }
}

class AgeFormatTest {
    // written by typage 0.3.1 under node: the passphrase one at work factor 4, both armoured
    private val identity = "AGE-SECRET-KEY-1560UXQJYNL2X9Q90FYH74M3ZDQHXM2YGEE4ZEEW9VGUVEL2WV4XQCUVN6U"
    private val recipient = "age1zjyc9hxuajxsps57rslmd3y7ty5zvf2nvfymnet5eq0rpp47f4jsnmlvjm"
    private val passphrase = "correct horse battery staple"
    private val plain = "delphitools age check\n"
    private val keyFile = listOf(
        "-----BEGIN AGE ENCRYPTED FILE-----",
        "YWdlLWVuY3J5cHRpb24ub3JnL3YxCi0+IFgyNTUxOSBRTjlpL0xZL203bFZTbXVr",
        "K256eG9VSjNOWUFnSDg4VEo5MExESTlnZm1zClMxSXdtdnJpb25RenhlcGpYalZD",
        "S0hjakVVL3krKysxeGZpOGV0K0RxU3cKLS0tIDB6cGJUU0ZkeGI4Y2UxVWJDclo3",
        "QW9LTWVqd1pTUUZOWjk3SVJaQ25UL3MKFEn4igdiYTbtKloGfnVf03DEZ7MDZ9s/",
        "UolvouOQ2g5W7j+NfnPp0tm3RXSyHyo4xtPqzKxf",
        "-----END AGE ENCRYPTED FILE-----",
        "",
    ).joinToString("\n")
    private val passFile = listOf(
        "-----BEGIN AGE ENCRYPTED FILE-----",
        "YWdlLWVuY3J5cHRpb24ub3JnL3YxCi0+IHNjcnlwdCAvL1VuT1lZQTdIcUpWdzhs",
        "RmxCOWx3IDQKUjBPM2JWRG9WanlxbllHQXpKVEZrQ0h4M0JuMXJ6SEVvUGlDUFJC",
        "bmRwYwotLS0gZzJibjd3emN3aGt1TStJOXNOSjVESkZ1M0Zpa2prUHo1cWRTcmdB",
        "NjBXbwoz/IaeJmHjJp1CEhHTOZH05cFpr/N03sgQYtMgQUxD7mHPL94qiS+1VQCq",
        "wLVcv/zZ0LPWnsw=",
        "-----END AGE ENCRYPTED FILE-----",
        "",
    ).joinToString("\n")

    private val run = AgeFormat.Run(::heapMemory)

    private fun encrypt(plain: ByteArray, passphrase: String? = null, recipients: List<String> = emptyList(), armour: Boolean = false): ByteArray =
        ByteArrayOutputStream().also { AgeFormat.encrypt(ByteArrayInputStream(plain), plain.size.toLong(), it, passphrase, recipients, armour, run, 4) }.toByteArray()

    private fun decrypt(sealed: ByteArray, passphrase: String? = null, identities: List<String> = emptyList()): ByteArray =
        ByteArrayOutputStream().also { AgeFormat.decrypt(ByteArrayInputStream(sealed), sealed.size.toLong(), it, passphrase, identities, run) }.toByteArray()

    private fun failure(sealed: ByteArray, passphrase: String? = null, identities: List<String> = emptyList()): Pair<AgeFailure.Reason, Boolean> =
        assertThrows(AgeFailure::class.java) { decrypt(sealed, passphrase, identities) }.let { it.reason to it.scrypt }

    @Test
    fun readsTypageFiles() {
        assertEquals(recipient, Bech32.encode("age", X25519.publicKey(AgeFormat.identityBytes(identity)!!)))
        assertEquals(plain, String(decrypt(keyFile.toByteArray(), identities = listOf(identity))))
        assertEquals(plain, String(decrypt("\n  ${keyFile.replace("\n", "\r\n")} \n".toByteArray(), identities = listOf(identity))))
        assertEquals(plain, String(decrypt(passFile.toByteArray(), passphrase)))
        assertEquals(AgeFailure.Reason.NoMatch to true, failure(passFile.toByteArray(), "wrong"))
        assertEquals(AgeFailure.Reason.NoMatch to true, failure(passFile.toByteArray(), identities = listOf(identity)))
        assertEquals(AgeFailure.Reason.NoMatch to false, failure(keyFile.toByteArray(), identities = listOf(AgeFormat.generateIdentity().first)))
        assertEquals(AgeFailure.Reason.Armour, failure((keyFile + "x").toByteArray(), identities = listOf(identity)).first)
    }

    @Test
    fun readsArmourWithoutAFinalNewline() {
        val identities = listOf(identity)
        assertEquals(plain, String(decrypt(keyFile.trimEnd().toByteArray(), identities = identities)))
        assertEquals(plain, String(decrypt((keyFile.trimEnd() + "  ").toByteArray(), identities = identities)))
        assertEquals(plain, String(decrypt((keyFile.trimEnd() + " \r\n\n").toByteArray(), identities = identities)))
        assertEquals(plain, String(decrypt(passFile.trimEnd().toByteArray(), passphrase)))
        assertEquals(AgeFailure.Reason.Armour, failure((keyFile.trimEnd() + " x").toByteArray(), identities = identities).first)
        assertEquals(AgeFailure.Reason.Armour, failure(keyFile.substringBefore("-----END").trimEnd().toByteArray(), identities = identities).first)
    }

    private fun longHeader(lines: Int) =
        ("${AgeFormat.VERSION}\n-> grease x\n" + ("A".repeat(64) + "\n").repeat(lines) + "\n--- " + "A".repeat(43) + "\n").toByteArray()

    @Test
    fun limitsTheHeader() {
        assertEquals(AgeFailure.Reason.NoMatch, failure(longHeader(1000), identities = listOf(identity)).first)
        assertEquals(AgeFailure.Reason.Header, failure(longHeader(20_000), identities = listOf(identity)).first)
        var checks = 0
        val stop = AgeFormat.Run(::heapMemory, check = { if (++checks == 100) throw CancellationException() })
        assertThrows(CancellationException::class.java) {
            AgeFormat.decrypt(ByteArrayInputStream(longHeader(1000)), 0, ByteArrayOutputStream(), null, listOf(identity), stop)
        }
        assertEquals(100, checks)
    }

    @Test
    fun refusesTamperedFiles() {
        val sealed = encrypt("hi".toByteArray(), "pw")
        val mac = String(sealed, Charsets.ISO_8859_1).indexOf("--- ") + 4
        val badMac = sealed.copyOf().also { it[mac] = (if (it[mac] == 'A'.code.toByte()) 'B' else 'A').code.toByte() }
        assertEquals(AgeFailure.Reason.BadMac, failure(badMac, "pw").first)
        val badPayload = sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertEquals(AgeFailure.Reason.Payload, failure(badPayload, "pw").first)
        assertEquals(AgeFailure.Reason.Payload, failure(sealed.copyOf(sealed.size - 1), "pw").first)
        assertEquals(AgeFailure.Reason.Header, failure("hello".toByteArray(), "x").first)
        val costly = String(sealed, Charsets.ISO_8859_1).replaceFirst(Regex(" 4\n"), " 21\n").toByteArray(Charsets.ISO_8859_1)
        assertEquals(AgeFailure.Reason.WorkFactor, failure(costly, "pw").first)
        // drops the flagged last chunk
        val two = encrypt(ByteArray(AgeFormat.CHUNK_SIZE + 1), "pw")
        assertEquals(AgeFailure.Reason.Payload, failure(two.copyOf(two.size - 17), "pw").first)
    }

    @Test
    fun roundTripsAcrossTheChunkEdge() {
        val (identity, recipient) = AgeFormat.generateIdentity()
        val other = AgeFormat.generateIdentity()
        for (size in listOf(0, 1, AgeFormat.CHUNK_SIZE - 1, AgeFormat.CHUNK_SIZE, AgeFormat.CHUNK_SIZE + 1, AgeFormat.CHUNK_SIZE * 5)) {
            val plain = ByteArray(size) { (it * 31).toByte() }
            for (armour in listOf(false, true)) {
                val keyed = encrypt(plain, recipients = listOf(other.second, recipient), armour = armour)
                assertArrayEquals("$size $armour", plain, decrypt(keyed, identities = listOf(identity)))
                assertArrayEquals("$size $armour", plain, decrypt(encrypt(plain, "pw", armour = armour), "pw"))
                val plan = FileEncrypterEngine.encryptPlan(size.toLong(), 2, armour, null)
                assertEquals("$size $armour", keyed.size.toLong(), plan.bytes)
            }
        }
    }

    @Test
    fun cancels() {
        val stop = AgeFormat.Run(::heapMemory, check = { throw CancellationException() })
        assertThrows(CancellationException::class.java) {
            AgeFormat.decrypt(ByteArrayInputStream(keyFile.toByteArray()), 0, ByteArrayOutputStream(), null, listOf(identity), stop)
        }
    }

    @Test
    fun armoursInFullLines() {
        val lines = String(encrypt(ByteArray(500), "pw", armour = true)).split("\n")
        assertEquals("", lines.last())
        assertTrue(lines.drop(1).dropLast(3).all { it.length == 64 })
    }
}
