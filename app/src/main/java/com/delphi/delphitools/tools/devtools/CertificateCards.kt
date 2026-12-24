package com.delphi.delphitools.tools.devtools

import com.delphi.delphitools.canon.CanonTile
import kotlin.math.abs

/** [timing] labels the time left or gone. */
enum class CertValidity(val label: String, val timing: String) {
    Valid("Valid", "Expires in"),
    Expired("Expired", "Expired for"),
    Early("Not yet valid", "Starts in"),
}

/** [seconds] to notBefore when early, else from or to notAfter; [used] is the share of the validity period gone. */
data class CertTiming(val state: CertValidity, val seconds: Double, val used: Double)

/** One decoded block. [link]: whether its issuer names the next certificate; null for the last one and for requests. */
class CertCard(val block: CertBlock, val name: String, val role: CertRole? = null, val timing: CertTiming? = null, val link: Boolean? = null) {
    val error get() = block.error
}

enum class CertInk { Frame, Body, Alt, Failed }

/** A run of the PEM text; a null [ink] is text outside every block. */
data class CertRun(val text: String, val ink: CertInk?)

sealed interface CertEntry {
    class Failed(val error: String) : CertEntry

    class Section(
        val heading: String,
        val lines: List<CertLine>,
        val names: List<CertLine>,
        val extensions: List<CertLine>,
        val prints: List<CertLine>,
        val link: Boolean?,
    ) : CertEntry
}

/** dt-ios CertificateCards: what the tool shows for decoded blocks (web `card.ts`, `view.ts` and the tool's `sections`). */
object CertificateCards {
    fun timing(cert: X509, now: Double): CertTiming? {
        val from = cert.notBefore?.toDouble() ?: return null
        val to = cert.notAfter?.toDouble() ?: return null
        val state = if (now >= to) CertValidity.Expired else if (now < from) CertValidity.Early else CertValidity.Valid
        val edge = if (state == CertValidity.Early) from else to
        val span = to - from
        return CertTiming(state, abs(edge - now), ((now - from) / if (span == 0.0) 1.0 else span).coerceIn(0.0, 1.0))
    }

    /** Whole days, or the largest unit under a day. */
    fun remaining(seconds: Double): Pair<String, String> {
        if (seconds >= 86_400) return "${(seconds / 86_400).toLong()}" to "d"
        val whole = abs(seconds).toLong()
        val (size, unit) = listOf(3_600 to "h", 60 to "m", 1 to "s").firstOrNull { whole >= it.first } ?: return "0" to "s"
        return "${whole / size}" to unit
    }

    fun cards(blocks: List<CertBlock>, now: Double): List<CertCard> {
        val links = CertificateEngine.chainLinks(blocks.mapNotNull { it.cert }.filterNot { it.isRequest })
        var index = -1
        return blocks.map { block ->
            val cert = block.cert ?: return@map CertCard(block, "")
            if (!cert.isRequest) index++
            CertCard(
                block, cert.commonName ?: cert.subject, CertificateEngine.role(cert, maxOf(0, index)), timing(cert, now),
                if (cert.isRequest) null else links.getOrNull(index),
            )
        }
    }

    private val framed = Regex("""^(-----BEGIN [^-]+-----)([\s\S]*?)(-----END [^-]+-----)$""")

    /** The typed text cut into runs: PEM frames, block bodies alternating, failed blocks, and the rest. */
    fun runs(text: String, blocks: List<CertBlock>): List<CertRun> = buildList {
        fun push(piece: String, ink: CertInk? = null) {
            if (piece.isNotEmpty()) add(CertRun(piece, ink))
        }
        var at = 0
        blocks.forEachIndexed { index, block ->
            push(text.substring(at, block.start))
            val piece = text.substring(block.start, block.end)
            val body = if (block.error != null) CertInk.Failed else if (index % 2 == 1) CertInk.Alt else CertInk.Body
            val match = framed.find(piece)
            if (match != null) {
                push(match.groupValues[1], CertInk.Frame)
                push(match.groupValues[2], body)
                push(match.groupValues[3], CertInk.Frame)
            } else {
                push(piece, body)
            }
            at = block.end
        }
        push(text.substring(at))
    }

    /** [runs] cut at line ends into texts of about [lines] lines, a new one at each block, so a bundle is laid out as it is scrolled to. */
    fun pieces(runs: List<CertRun>, lines: Int = 48): List<List<CertRun>> = buildList {
        var piece = mutableListOf<CertRun>()
        var count = 0
        fun flush() {
            if (piece.isEmpty()) return
            // the next text starts the new line
            piece[piece.lastIndex] = piece.last().let { it.copy(text = it.text.removeSuffix("\n")) }
            add(piece)
            piece = mutableListOf()
            count = 0
        }
        for (run in runs) {
            if (run.ink == CertInk.Frame && run.text.startsWith("-----BEGIN") && piece.lastOrNull()?.text?.endsWith('\n') == true) flush()
            var at = 0
            while (at < run.text.length) {
                var end = at
                while (end < run.text.length && count < lines) {
                    val next = run.text.indexOf('\n', end)
                    end = if (next < 0) run.text.length else next + 1
                    if (next >= 0) count++
                }
                piece += run.copy(text = run.text.substring(at, end))
                if (count >= lines) flush()
                at = end
            }
        }
        if (piece.isNotEmpty()) add(piece)
    }

    /** Status, then the time left or gone with the share of the period used; none for a request. */
    fun tiles(timing: CertTiming?): List<CanonTile> {
        if (timing == null) return emptyList()
        val (number, unit) = remaining(timing.seconds)
        return listOf(CanonTile("Status", timing.state.label), CanonTile(timing.state.timing, "$number $unit", timing.used.toFloat()))
    }

    fun linkText(link: Boolean) = if (link) "Issuer matches" else "Issuer differs"

    fun entry(card: CertCard): CertEntry {
        val cert = card.block.cert ?: return CertEntry.Failed(card.error.orEmpty())
        fun date(seconds: Long?) = seconds?.let { JwtEngine.formatAbsolute(it.toDouble()) } ?: "—"
        val issued = if (cert.isRequest) emptyList() else listOf(
            CertLine("Issuer", cert.issuer ?: "—"),
            CertLine("Serial", cert.serial ?: "—"),
            CertLine("Not before", date(cert.notBefore)),
            CertLine("Not after", date(cert.notAfter)),
        )
        val (sha1, sha256) = CertificateEngine.fingerprints(cert.der)
        return CertEntry.Section(
            heading = "${card.role?.label.orEmpty()} · ${card.name}",
            lines = listOf(CertLine("Subject", cert.subject)) + issued + listOf(CertLine("Public key", cert.key), CertLine("Signature", cert.signature)),
            names = cert.names,
            extensions = cert.extensions.map { CertLine(if (it.critical) "${it.name} · critical" else it.name, it.values.joinToString(", ")) },
            prints = listOf(CertLine("SHA-1", sha1), CertLine("SHA-256", sha256)),
            link = card.link,
        )
    }
}
