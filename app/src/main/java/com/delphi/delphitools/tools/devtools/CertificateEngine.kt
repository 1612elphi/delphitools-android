package com.delphi.delphitools.tools.devtools

import com.delphi.delphitools.canon.decodeTextFile
import java.security.MessageDigest

data class CertLine(val label: String, val value: String)

data class CertExtension(val name: String, val critical: Boolean, val values: List<String>)

/** A decoded certificate, or a PKCS#10 request, which has no issuer, serial or dates. Dates are epoch seconds. */
class X509(
    val isRequest: Boolean,
    val der: ByteArray,
    val subject: String,
    val commonName: String?,
    val key: String,
    val signature: String,
    val names: List<CertLine>,
    val extensions: List<CertExtension>,
    val issuer: String? = null,
    val serial: String? = null,
    val notBefore: Long? = null,
    val notAfter: Long? = null,
)

/** A span of the input in UTF-16 units: a decoded certificate or request, or why it failed. */
class CertBlock(val start: Int, val end: Int, val cert: X509?, val error: String?)

enum class CertRole(val label: String) { Leaf("Leaf"), Intermediate("Intermediate"), Root("Root"), Request("Request") }

/** dt-ios CertificateEngine: X.509 certificates and PKCS#10 requests, read as the web's `cert-decoder/x509.ts` reads them. */
object CertificateEngine {
    private val names = mapOf(
        // name attributes
        "2.5.4.3" to "CN", "2.5.4.4" to "SN", "2.5.4.5" to "serialNumber", "2.5.4.6" to "C", "2.5.4.7" to "L", "2.5.4.8" to "ST",
        "2.5.4.9" to "street", "2.5.4.10" to "O", "2.5.4.11" to "OU", "2.5.4.12" to "title", "2.5.4.15" to "businessCategory",
        "2.5.4.17" to "postalCode", "2.5.4.42" to "GN", "2.5.4.97" to "organizationIdentifier", "1.2.840.113549.1.9.1" to "emailAddress",
        "0.9.2342.19200300.100.1.1" to "UID", "0.9.2342.19200300.100.1.25" to "DC", "1.3.6.1.4.1.311.60.2.1.3" to "jurisdictionC",
        // signature algorithms
        "1.2.840.113549.1.1.4" to "md5WithRSAEncryption", "1.2.840.113549.1.1.5" to "sha1WithRSAEncryption",
        "1.2.840.113549.1.1.10" to "RSASSA-PSS", "1.2.840.113549.1.1.11" to "sha256WithRSAEncryption",
        "1.2.840.113549.1.1.12" to "sha384WithRSAEncryption", "1.2.840.113549.1.1.13" to "sha512WithRSAEncryption",
        "1.2.840.113549.1.1.14" to "sha224WithRSAEncryption", "1.2.840.10045.4.1" to "ecdsa-with-SHA1",
        "1.2.840.10045.4.3.2" to "ecdsa-with-SHA256", "1.2.840.10045.4.3.3" to "ecdsa-with-SHA384",
        "1.2.840.10045.4.3.4" to "ecdsa-with-SHA512", "1.2.840.10040.4.3" to "dsa-with-SHA1", "2.16.840.1.101.3.4.3.2" to "dsa-with-SHA256",
        "1.3.101.112" to "Ed25519", "1.3.101.113" to "Ed448",
        // key algorithms and curves
        "1.2.840.113549.1.1.1" to "RSA", "1.2.840.10045.2.1" to "EC", "1.2.840.10040.4.1" to "DSA", "1.3.101.110" to "X25519",
        "1.3.101.111" to "X448", "1.2.840.10045.3.1.7" to "P-256", "1.3.132.0.34" to "P-384", "1.3.132.0.35" to "P-521",
        "1.3.132.0.10" to "secp256k1", "1.3.36.3.3.2.8.1.1.7" to "brainpoolP256r1", "1.3.36.3.3.2.8.1.1.11" to "brainpoolP384r1",
        "1.3.36.3.3.2.8.1.1.13" to "brainpoolP512r1",
        // extended key usages
        "1.3.6.1.5.5.7.3.1" to "serverAuth", "1.3.6.1.5.5.7.3.2" to "clientAuth", "1.3.6.1.5.5.7.3.3" to "codeSigning",
        "1.3.6.1.5.5.7.3.4" to "emailProtection", "1.3.6.1.5.5.7.3.8" to "timeStamping", "1.3.6.1.5.5.7.3.9" to "OCSPSigning",
        "2.5.29.37.0" to "anyExtendedKeyUsage", "1.3.6.1.4.1.311.10.3.12" to "documentSigning",
        // access methods, policies
        "1.3.6.1.5.5.7.48.1" to "OCSP", "1.3.6.1.5.5.7.48.2" to "caIssuers", "2.5.29.32.0" to "anyPolicy",
        "2.23.140.1.1" to "extended-validation", "2.23.140.1.2.1" to "domain-validated", "2.23.140.1.2.2" to "organization-validated",
        "2.23.140.1.2.3" to "individual-validated",
    )

    private val extensionNames = mapOf(
        "2.5.29.14" to "Subject key ID", "2.5.29.15" to "Key usage", "2.5.29.17" to "Alternative names", "2.5.29.19" to "Basic constraints",
        "2.5.29.30" to "Name constraints", "2.5.29.31" to "CRL distribution", "2.5.29.32" to "Certificate policies",
        "2.5.29.35" to "Authority key ID", "2.5.29.36" to "Policy constraints", "2.5.29.37" to "Extended key usage",
        "1.3.6.1.5.5.7.1.1" to "Authority info access", "1.3.6.1.5.5.7.1.24" to "TLS feature", "1.3.6.1.4.1.11129.2.4.2" to "SCT list",
        "1.3.6.1.4.1.11129.2.4.3" to "CT poison",
    )

    private val keyUsages = listOf(
        "digitalSignature", "nonRepudiation", "keyEncipherment", "dataEncipherment", "keyAgreement", "keyCertSign", "cRLSign",
        "encipherOnly", "decipherOnly",
    )

    private const val SUBJECT_ALT_NAME = "2.5.29.17"
    private const val EXTENSION_REQUEST = "1.2.840.113549.1.9.14"

    private fun oidName(dotted: String) = names[dotted] ?: dotted

    private fun oidOf(list: List<DerElement>) = Der.oid(Der.element(list, 0).body)

    /** The name's text, and its last common name. */
    private fun name(element: DerElement): Pair<String, String?> {
        var commonName: String? = null
        val text = Der.children(element).joinToString(", ") { set ->
            Der.children(set).joinToString(" + ") { pair ->
                val parts = Der.children(pair)
                val key = oidName(oidOf(parts))
                val shown = Der.text(Der.element(parts, 1))
                if (key == "CN") commonName = shown
                "$key=$shown"
            }
        }
        return text to commonName
    }

    /** IPv4 dotted, IPv6 in the canonical compressed form the URL parser writes. */
    private fun ip(bytes: ByteArray): String {
        if (bytes.size == 4) return bytes.joinToString(".") { "${it.toInt() and 0xFF}" }
        if (bytes.size != 16) return Der.hex(bytes)
        val groups = List(8) { (bytes[it * 2].toInt() and 0xFF shl 8) or (bytes[it * 2 + 1].toInt() and 0xFF) }
        // first longest zero run
        var bestStart = -1
        var bestLength = 1
        var length = 0
        groups.forEachIndexed { index, group ->
            length = if (group == 0) length + 1 else 0
            if (length > bestLength) {
                bestLength = length
                bestStart = index - length + 1
            }
        }
        val text = groups.map { it.toString(16) }
        if (bestStart < 0) return text.joinToString(":")
        return text.take(bestStart).joinToString(":") + "::" + text.drop(bestStart + bestLength).joinToString(":")
    }

    private fun generalName(element: DerElement): CertLine = when (element.tag) {
        0x81 -> CertLine("Email", Der.text(element))
        0x82 -> CertLine("DNS", Der.text(element))
        0x86 -> CertLine("URI", Der.text(element))
        0x87 -> CertLine("IP", ip(element.body))
        0x88 -> CertLine("RID", oidName(Der.oid(element.body)))
        0xA4 -> CertLine("Directory", name(Der.inner(element)).first)
        0xA0 -> CertLine("Other", oidName(Der.oid(Der.inner(element).body)))
        else -> CertLine("Other", Der.hex(element.body))
    }

    private fun generalNames(element: DerElement) = Der.children(element).map(::generalName)

    private fun extensionValues(id: String, value: DerElement): List<String> = when (id) {
        "2.5.29.15" -> {
            val unused = (value.body.firstOrNull()?.toInt() ?: 0) and 0xFF
            val bytes = value.body.drop(1)
            keyUsages.filterIndexed { bit, _ ->
                val byte = bytes.getOrNull(bit shr 3)?.toInt() ?: 0
                byte and (0x80 shr (bit and 7)) != 0 && bit < bytes.size * 8 - unused
            }
        }
        "2.5.29.37" -> Der.children(value).map { oidName(Der.oid(it.body)) }
        "2.5.29.19" -> {
            val parts = Der.children(value)
            val ca = parts.firstOrNull { it.tag == Der.BOOLEAN }?.body?.firstOrNull() ?: 0
            val path = parts.firstOrNull { it.tag == Der.INTEGER }?.body
            buildList {
                add("CA:${if (ca != 0.toByte()) "TRUE" else "FALSE"}")
                if (path != null) {
                    // parseInt: a float past 2^53
                    val number = path.fold(0.0) { sum, byte -> sum * 256 + (byte.toInt() and 0xFF) }
                    add("pathlen:" + if (path.isEmpty()) "NaN" else if (number < 9_007_199_254_740_992.0) "${number.toLong()}" else "$number")
                }
            }
        }
        "2.5.29.14" -> listOf(Der.hex(value.body))
        "2.5.29.35" -> Der.children(value).map { part ->
            when (part.tag) {
                0x80 -> Der.hex(part.body)
                0xA1 -> generalNames(part).joinToString(", ") { "${it.label}: ${it.value}" }
                else -> "serial ${Der.hex(Der.unsigned(part.body))}"
            }
        }
        "2.5.29.31" -> Der.children(value).flatMap { point ->
            Der.children(point).filter { it.tag == 0xA0 }.flatMap { name ->
                Der.children(name).filter { it.tag == 0xA0 }.flatMap(::generalNames).map { it.value }
            }
        }
        "1.3.6.1.5.5.7.1.1" -> Der.children(value).map { access ->
            val parts = Der.children(access)
            "${oidName(oidOf(parts))}: ${generalName(Der.element(parts, 1)).value}"
        }
        "2.5.29.32" -> Der.children(value).map { policy ->
            val parts = Der.children(policy)
            val dotted = oidOf(parts)
            val statements = parts.getOrNull(1)?.let(Der::children).orEmpty()
                .mapNotNull { Der.children(it).getOrNull(1)?.takeIf { text -> text.tag == 0x16 } }
            (names[dotted]?.let { "$it ($dotted)" } ?: dotted) + statements.joinToString("") { " ${Der.text(it)}" }
        }
        else -> listOf(Der.hex(value.whole))
    }

    private fun extensions(list: List<DerElement>): Pair<List<CertLine>, List<CertExtension>> {
        val out = mutableListOf<CertExtension>()
        var found = emptyList<CertLine>()
        for (item in list) {
            val parts = Der.children(item)
            val id = oidOf(parts)
            // web: empty boolean is critical
            val critical = parts.getOrNull(1)?.let { it.tag == Der.BOOLEAN && it.body.firstOrNull() != 0.toByte() } ?: false
            val value = Der.inner(parts.firstOrNull { it.tag == Der.OCTET_STRING } ?: throw DerFailure.bad())
            if (id == SUBJECT_ALT_NAME) {
                found = generalNames(value)
            } else {
                out += CertExtension(extensionNames[id] ?: id, critical, extensionValues(id, value))
            }
        }
        return found to out
    }

    private fun publicKey(info: DerElement): String {
        val parts = Der.children(info)
        val algorithm = Der.children(Der.element(parts, 0))
        val kind = oidName(oidOf(algorithm))
        val params = algorithm.getOrNull(1)
        val key = Der.element(parts, 1).body.drop(1).toByteArray()
        return when {
            kind == "RSA" || kind == "RSASSA-PSS" -> "RSA ${Der.bitLength(Der.element(Der.children(Der.read(key)), 0).body)} bits"
            kind == "EC" && params?.tag == Der.OID -> "EC ${oidName(Der.oid(params.body))}"
            kind == "DSA" && params != null -> "DSA ${Der.bitLength(Der.element(Der.children(params), 0).body)} bits"
            else -> kind
        }
    }

    private fun algorithm(element: DerElement) = oidName(oidOf(Der.children(element)))

    /** A certificate or PKCS#10 request from its DER bytes; throws [DerFailure]. */
    fun decodeDer(der: ByteArray): X509 {
        val outer = Der.read(der)
        val top = Der.children(outer)
        if (top.size != 3 || top[2].tag != Der.BIT_STRING) throw DerFailure("Not a certificate")
        val fields = Der.children(top[0])
        val versioned = fields.firstOrNull()?.tag == 0xA0
        val v1Certificate = !versioned && fields.getOrNull(1)?.body?.firstOrNull() == Der.OID.toByte()
        if (versioned || v1Certificate) {
            val rest = fields.drop(if (versioned) 1 else 0)
            val validity = Der.children(Der.element(rest, 3))
            val (subject, commonName) = name(Der.element(rest, 4))
            val wrapped = fields.firstOrNull { it.tag == 0xA3 }
            val (alternatives, extensions) = extensions(wrapped?.let { Der.children(Der.inner(it)) }.orEmpty())
            return X509(
                false, outer.whole, subject, commonName, publicKey(Der.element(rest, 5)), algorithm(top[1]), alternatives, extensions,
                issuer = name(Der.element(rest, 2)).first,
                serial = Der.hex(Der.unsigned(Der.element(rest, 0).body)),
                notBefore = Der.time(Der.element(validity, 0)),
                notAfter = Der.time(Der.element(validity, 1)),
            )
        }
        val requested = fields.getOrNull(3)?.let(Der::children).orEmpty().map(Der::children)
            .filter { oidOf(it) == EXTENSION_REQUEST }
            .flatMap { Der.children(Der.inner(Der.element(it, 1))) }
        val (subject, commonName) = name(Der.element(fields, 1))
        val (alternatives, extensions) = extensions(requested)
        return X509(true, outer.whole, subject, commonName, publicKey(Der.element(fields, 2)), algorithm(top[1]), alternatives, extensions)
    }

    private fun block(start: Int, end: Int, base64: String): CertBlock = try {
        CertBlock(start, end, decodeDer(Der.fromBase64(base64)), null)
    } catch (e: DerFailure) {
        CertBlock(start, end, null, e.message)
    }

    private val pem = Regex("""-----BEGIN ((?:TRUSTED |X509 )?CERTIFICATE|(?:NEW )?CERTIFICATE REQUEST)-----([\s\S]*?)-----END \1-----""")

    /** Every certificate and request in pasted text: PEM blocks, else the whole text as base64 DER. */
    fun readInput(input: String): List<CertBlock> {
        val blocks = pem.findAll(input).map { block(it.range.first, it.range.last + 1, it.groupValues[2]) }.toList()
        val start = input.indexOfFirst { !Der.isBlank(it) }
        if (blocks.isNotEmpty() || start < 0) return blocks
        val one = block(start, input.indexOfLast { !Der.isBlank(it) } + 1, input)
        return listOf(if (one.cert != null) one else CertBlock(one.start, one.end, null, "No certificate found"))
    }

    /** Bytes from a file: DER becomes PEM text, PEM stays as it is. */
    fun fileText(bytes: ByteArray): String {
        val decoded = decodeTextFile(bytes)
        if (bytes.firstOrNull() != 0x30.toByte() || "-----BEGIN" in decoded) return decoded
        // broken file shows its error
        val cert = try {
            decodeDer(bytes)
        } catch (_: DerFailure) {
            return Der.toPem(bytes, "CERTIFICATE")
        }
        return Der.toPem(cert.der, if (cert.isRequest) "CERTIFICATE REQUEST" else "CERTIFICATE")
    }

    /** For each certificate but the last: does its issuer name the next one's subject. */
    fun chainLinks(certs: List<X509>): List<Boolean> = certs.zipWithNext { a, b -> a.issuer?.lowercase() == b.subject.lowercase() }

    fun role(cert: X509, index: Int): CertRole = when {
        cert.isRequest -> CertRole.Request
        cert.issuer == cert.subject -> CertRole.Root
        index == 0 -> CertRole.Leaf
        else -> CertRole.Intermediate
    }

    /** SHA-1, then SHA-256. */
    fun fingerprints(der: ByteArray): Pair<String, String> {
        fun print(algorithm: String) = Der.hex(MessageDigest.getInstance(algorithm).digest(der))
        return print("SHA-1") to print("SHA-256")
    }
}
