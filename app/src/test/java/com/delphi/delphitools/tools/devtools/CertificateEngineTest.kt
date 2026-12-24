package com.delphi.delphitools.tools.devtools

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import kotlin.math.roundToInt

class CertificateEngineTest {
    private val all = File("src/main/assets/cert-decoder-samples.txt").readText()
    private val fixtures = CertificateEngine.readInput(all)
    private val pems = fixtures.map { all.substring(it.start, it.end) }
    private val certs = fixtures.map { it.cert!! }
    private val leaf = certs[0]
    private val root = certs[1]
    private val request = certs[2]
    private val expired = certs[3]

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun failure(block: () -> Unit) = assertThrows(DerFailure::class.java) { block() }.message
    private fun extension(cert: X509, name: String) = cert.extensions.firstOrNull { it.name == name }
    private fun utc(text: String) = Instant.parse(text).epochSecond

    @Test
    fun readsDer() {
        assertEquals("1.2.840.113549.1.1.11", Der.oid(bytes(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B)))
        assertEquals("2.5.29.17", Der.oid(bytes(0x55, 0x1D, 0x11)))
        assertEquals(0x80, Der.read(bytes(0x04, 0x81, 0x80) + ByteArray(0x80)).body.size)
        assertEquals("Truncated DER", failure { Der.read(bytes(0x30, 0x05, 0x01)) })
        assertEquals("Truncated DER", failure { Der.read(bytes(0x30, 0x84, 0xFF, 0xFF, 0xFF, 0xFF)) })
        assertEquals("Bad DER length", failure { Der.read(bytes(0x30, 0x80)) })
        assertEquals(listOf(0x02, 0x01), Der.children(Der.read(bytes(0x30, 0x06, 0x02, 0x01, 0x05, 0x01, 0x01, 0xFF))).map { it.tag })
    }

    @Test
    fun readsTimesAndText() {
        fun time(tag: Int, text: String) = Der.time(DerElement(tag, text.toByteArray(), ByteArray(0)))
        assertEquals(utc("1950-02-28T23:59:59Z"), time(0x17, "500228235959Z"))
        assertEquals(utc("2049-12-31T00:00:00Z"), time(0x17, "491231000000Z"))
        assertEquals(utc("2050-02-28T01:02:03Z"), time(0x18, "20500228010203Z"))
        assertEquals(utc("2050-02-28T01:02:03Z"), time(0x18, "20500228010203.5Z"))
        assertEquals("Bad time", failure { time(0x17, "5002282359Z") })
        assertEquals("Bad time", failure { time(0x18, "20500228010203.Z") })
        fun text(tag: Int, body: ByteArray) = Der.text(DerElement(tag, body, ByteArray(0)))
        assertEquals("é", text(0x0C, bytes(0xEF, 0xBB, 0xBF, 0xC3, 0xA9)))
        assertEquals("é", text(0x1E, bytes(0x00, 0xE9)))
        assertEquals("é", text(0x13, bytes(0xE9)))
        assertEquals("😀", text(0x1C, bytes(0x00, 0x01, 0xF6, 0x00)))
        assertEquals("Bad DER", failure { text(0x1C, bytes(0x00, 0x11, 0x00, 0x00)) })
    }

    @Test
    fun decodesTheLeaf() {
        assertEquals("C=GB, ST=England, O=Delphi, CN=delphi.tools", leaf.subject)
        assertEquals("delphi.tools", leaf.commonName)
        assertEquals("C=GB, O=Delphi Test, CN=Delphi Test Root", leaf.issuer)
        assertEquals("0A:1B:2C:3D:4E:5F", leaf.serial)
        assertEquals(utc("2026-01-01T00:00:00Z"), leaf.notBefore)
        assertEquals(utc("2036-01-01T12:00:00Z"), leaf.notAfter)
        assertEquals("EC P-256", leaf.key)
        assertEquals("sha256WithRSAEncryption", leaf.signature)
        assertEquals(
            listOf("DNS delphi.tools", "DNS *.delphi.tools", "IP 192.0.2.7", "IP 2001:db8::1", "Email ruby@delphi.tools", "URI https://delphi.tools/"),
            leaf.names.map { "${it.label} ${it.value}" },
        )
        assertEquals(CertExtension("Basic constraints", true, listOf("CA:FALSE")), extension(leaf, "Basic constraints"))
        assertEquals(CertExtension("Key usage", true, listOf("digitalSignature", "keyEncipherment")), extension(leaf, "Key usage"))
        assertEquals(CertExtension("Extended key usage", false, listOf("serverAuth", "clientAuth")), extension(leaf, "Extended key usage"))
        assertEquals(listOf("09:53:29:CC:3D:E4:BC:52:87:4B:7D:5F:73:E1:DE:A3:53:08:49:62"), extension(leaf, "Subject key ID")?.values)
        assertEquals(listOf("7D:9E:46:28:12:37:99:35:0F:1C:3D:1E:9C:7E:0D:EE:80:20:96:88"), extension(leaf, "Authority key ID")?.values)
        assertEquals(listOf("http://crl.delphi.tools/root.crl"), extension(leaf, "CRL distribution")?.values)
        assertEquals(listOf("OCSP: http://ocsp.delphi.tools", "caIssuers: http://delphi.tools/root.crt"), extension(leaf, "Authority info access")?.values)
        assertEquals(listOf("domain-validated (2.23.140.1.2.1)", "1.3.6.1.4.1.44947.1.1.1"), extension(leaf, "Certificate policies")?.values)
        assertNull(extension(leaf, "Alternative names"))
        assertEquals("6E:A6:ED:30:A9:59:8E:3D:97:AB:40:EF:72:9F:F3:B5:ED:47:6B:5C", CertificateEngine.fingerprints(leaf.der).first)
        assertEquals(
            "9D:06:CF:34:BE:F9:FE:9F:85:0D:CD:92:C3:D5:4D:AA:75:1E:4A:9C:5F:47:8D:B4:E2:B1:FC:32:46:44:B3:18",
            CertificateEngine.fingerprints(leaf.der).second,
        )
    }

    @Test
    fun decodesTheRootAndRequest() {
        assertEquals("RSA 2048 bits", root.key)
        assertEquals(listOf("CA:TRUE", "pathlen:1"), extension(root, "Basic constraints")?.values)
        assertEquals(listOf("keyCertSign", "cRLSign"), extension(root, "Key usage")?.values)
        assertEquals("EC:6D:AA:35:58:F4:80:BF:45:25:DA:48:A6:7E:18:18:26:DF:46:92", CertificateEngine.fingerprints(root.der).first)
        assertEquals(CertRole.Root, CertificateEngine.role(root, 1))
        assertEquals(CertRole.Leaf, CertificateEngine.role(leaf, 0))
        assertEquals(CertRole.Intermediate, CertificateEngine.role(leaf, 1))
        assertEquals(listOf(true), CertificateEngine.chainLinks(listOf(leaf, root)))
        assertEquals(listOf(false), CertificateEngine.chainLinks(listOf(root, leaf)))
        assertTrue(CertificateEngine.chainLinks(listOf(leaf)).isEmpty())

        assertTrue(request.isRequest)
        assertEquals("CN=request.delphi.tools, O=Delphi", request.subject)
        assertNull(request.issuer)
        assertEquals("Ed25519", request.key)
        assertEquals("Ed25519", request.signature)
        assertEquals(CertRole.Request, CertificateEngine.role(request, 0))
        assertEquals(listOf("request.delphi.tools", "www.request.delphi.tools"), request.names.map { it.value })
        assertEquals("sha1WithRSAEncryption", expired.signature)
    }

    @Test
    fun readsInput() {
        val body = pems[0].lines().drop(1).dropLast(1).joinToString("\n")
        assertEquals("delphi.tools", CertificateEngine.readInput(body)[0].cert?.commonName)
        val der = Der.fromBase64(body)
        assertEquals(Der.toPem(der, "CERTIFICATE"), CertificateEngine.fileText(der))
        assertArrayEquals(leaf.der, der)
        assertEquals(pems[0], CertificateEngine.fileText(pems[0].toByteArray()))
        assertTrue(CertificateEngine.fileText(request.der).startsWith("-----BEGIN CERTIFICATE REQUEST-----"))
        val garbage = CertificateEngine.readInput("hello world").single()
        assertEquals(0 to 11, garbage.start to garbage.end)
        assertEquals("No certificate found", garbage.error)
        assertTrue(CertificateEngine.readInput("  \n").isEmpty())
        val broken = CertificateEngine.readInput("${pems[0]}\n-----BEGIN CERTIFICATE-----\nMIIBAAAA\n-----END CERTIFICATE-----\n")
        assertEquals(2, broken.size)
        assertNotNull(broken[0].cert)
        assertEquals("Truncated DER", broken[1].error)
        assertEquals("Not base64", CertificateEngine.readInput("-----BEGIN CERTIFICATE-----\n@@\n-----END CERTIFICATE-----")[0].error)
    }

    @Test
    fun placesNowInTheValidity() {
        val mid = CertificateCards.timing(leaf, utc("2031-01-01T06:00:00Z").toDouble())!!
        assertEquals(CertValidity.Valid, mid.state)
        assertEquals("1826" to "d", CertificateCards.remaining(mid.seconds))
        assertEquals(50, (mid.used * 100).roundToInt())
        assertEquals(CertValidity.Early, CertificateCards.timing(leaf, utc("2025-12-31T00:00:00Z").toDouble())?.state)
        val old = CertificateCards.timing(expired, utc("2026-12-06T00:00:00Z").toDouble())!!
        assertEquals(CertValidity.Expired, old.state)
        assertEquals(1.0, old.used, 0.0)
        assertEquals("2165" to "d", CertificateCards.remaining(old.seconds))
        assertEquals("2" to "h", CertificateCards.remaining(7_200.0))
        assertEquals("0" to "s", CertificateCards.remaining(0.4))
    }

    @Test
    fun cutsTheTextIntoRuns() {
        val text = "note\n${pems[0]}\n${pems[1]}\n-----BEGIN CERTIFICATE-----\nAA\n-----END CERTIFICATE-----"
        val runs = CertificateCards.runs(text, CertificateEngine.readInput(text))
        assertEquals(text, runs.joinToString("") { it.text })
        assertEquals(
            listOf(null, CertInk.Frame, CertInk.Body, CertInk.Frame, null, CertInk.Frame, CertInk.Alt, CertInk.Frame, null, CertInk.Frame, CertInk.Failed, CertInk.Frame),
            runs.map { it.ink },
        )
    }

    @Test
    fun makesCards() {
        val cards = CertificateCards.cards(fixtures, utc("2026-12-06T00:00:00Z").toDouble())
        assertEquals(listOf(true, false, null, null), cards.map { it.link })
        assertEquals(listOf(CertRole.Leaf, CertRole.Root, CertRole.Request, CertRole.Intermediate), cards.map { it.role })
        val section = CertificateCards.entry(cards[0]) as CertEntry.Section
        assertEquals("Leaf · delphi.tools", section.heading)
        assertEquals("Basic constraints · critical", section.extensions[0].label)
        assertEquals(listOf("Subject", "Public key", "Signature"), (CertificateCards.entry(cards[2]) as CertEntry.Section).lines.map { it.label })
        assertTrue(CertificateCards.tiles(cards[2].timing).isEmpty())
    }

    @Test
    fun piecesKeepEveryLine() {
        val runs = listOf(
            CertRun("one\ntwo\n", null), CertRun("-----BEGIN CERTIFICATE-----", CertInk.Frame), CertRun("\na\nb\nc\n", CertInk.Body),
            CertRun("-----END CERTIFICATE-----", CertInk.Frame), CertRun("\n\nlast", null),
        )
        val text = runs.joinToString("") { it.text }
        for (lines in 1..9) {
            val pieces = CertificateCards.pieces(runs, lines)
            assertEquals(text, pieces.joinToString("\n") { piece -> piece.joinToString("") { it.text } })
        }
        val whole = CertificateCards.pieces(runs, 100)
        assertEquals(2, whole.size)
        assertEquals(CertInk.Frame, whole[1].first().ink)
        assertTrue(CertificateCards.pieces(emptyList()).isEmpty())
    }
}
