package com.delphi.delphitools.tools.turbonerd

import org.json.JSONObject
import java.util.Locale

enum class IbanPartKind(val label: String) {
    Country("Country"),
    Check("Check digits"),
    Bank("Bank code"),
    Branch("Branch"),
    Account("Account"),
    Other("Other"),
}

/** [start] and [end] are offsets into the electronic form, end exclusive. */
data class IbanPart(val kind: IbanPartKind, val label: String, val text: String, val start: Int, val end: Int)

enum class IbanInput { Empty, Iban, Bic, Search }

enum class IbanFailure(val title: String) {
    Empty("Empty"),
    UnknownCountry("Unknown country"),
    WrongLength("Wrong length"),
    WrongFormat("Wrong format"),
    CheckNotDigits("Check not digits"),
    WrongCheck("Wrong check digits"),
    NationalCheck("National check fails"),
}

data class IbanReport(
    val iban: String,
    val print: String,
    val country: String,
    val known: Boolean,
    val sepa: Boolean,
    val length: Int,
    val expectedLength: Int?,
    val check: String,
    val expectedCheck: String?,
    val errors: List<IbanFailure>,
    val parts: List<IbanPart>,
    val bank: String?,
) {
    val valid get() = errors.isEmpty()
}

data class BicReport(
    val bic: String,
    val errors: List<IbanFailure>,
    val bank: String,
    val country: String,
    val location: String,
    val branch: String,
    val test: Boolean,
    val parts: List<IbanPart>,
) {
    val valid get() = errors.isEmpty()
}

/** A row of the Bundesbank table: bank code, BIC, full name, town. */
data class GermanBank(val code: String, val bic: String, val name: String, val city: String) {
    /** Every column, lower case, for search. */
    val hay = "$code $bic $name $city".lowercase()
}

/**
 * dt-ios IBANEngine: IBAN and BIC anatomy and validation, from the web's `iban-checker/anatomy.ts` and the parts of
 * ibantools 4.5.4 it calls. [specs] are ibantools' `countrySpecs`, by ISO country; one without a length has no IBAN but
 * still names a BIC's country.
 */
class IbanEngine(private val specs: Map<String, Spec>) {
    /** [check] names the national BBAN check: mod9710, be, cz, ee, es, fr, hr, hu, no, pl. */
    class Spec(val chars: Int?, bban: String?, val sepa: Boolean, val bank: IntRange?, val branch: IntRange?, val check: String?) {
        val bban = bban?.let(::Regex)
    }

    fun kind(text: String): IbanInput {
        val raw = electronic(text)
        if (raw.isEmpty()) return IbanInput.Empty
        if (ibanShape.matches(raw)) return IbanInput.Iban
        // mixed case: bank name
        val named = text.any { it in 'a'..'z' } && text.any { it in 'A'..'Z' }
        return if (!named && validateBic(raw).isEmpty()) IbanInput.Bic else IbanInput.Search
    }

    /** Country, check digits, then the BBAN cut at the registry's bank and branch ranges; the rest is the account. */
    fun parts(iban: String): List<IbanPart> {
        fun part(kind: IbanPartKind, start: Int, end: Int) =
            IbanPart(kind, kind.label, iban.slice(start, end), start, minOf(end, iban.length))
        val parts = mutableListOf(part(IbanPartKind.Country, 0, 2))
        if (iban.length > 2) parts += part(IbanPartKind.Check, 2, 4)
        if (iban.length <= 4) return parts
        val spec = specs[iban.slice(0, 2)]
        val cuts = listOf(IbanPartKind.Bank to spec?.bank, IbanPartKind.Branch to spec?.branch)
            .mapNotNull { (kind, range) -> range?.let { kind to it } }
            .sortedBy { it.second.first }
        var at = 4
        for ((kind, range) in cuts) {
            val from = 4 + range.first
            if (from >= iban.length) break
            if (from > at) parts += part(IbanPartKind.Other, at, from)
            at = minOf(5 + range.last, iban.length)
            parts += part(kind, from, at)
        }
        if (at < iban.length) parts += part(IbanPartKind.Account, at, iban.length)
        return parts
    }

    fun ibanReport(text: String): IbanReport {
        val iban = electronic(text)
        val spec = specs[iban.slice(0, 2)]
        val parts = parts(iban)
        return IbanReport(
            iban = iban,
            print = iban.chunked(4).joinToString(" "),
            country = iban.slice(0, 2),
            known = spec?.chars != null,
            sepa = spec?.sepa ?: false,
            length = iban.length,
            expectedLength = spec?.chars,
            check = iban.slice(2, 4),
            expectedCheck = expectedCheck(iban),
            errors = validateIban(iban),
            parts = parts,
            bank = parts.firstOrNull { it.kind == IbanPartKind.Bank }?.text,
        )
    }

    fun bicReport(text: String): BicReport {
        val bic = electronic(text)
        fun cut(kind: IbanPartKind, label: String, start: Int, end: Int) =
            IbanPart(kind, label, bic.slice(start, end), start, minOf(end, bic.length))
        val errors = validateBic(bic)
        val location = bic.slice(6, 8)
        return BicReport(
            bic = bic,
            errors = errors,
            bank = bic.slice(0, 4),
            country = bic.slice(4, 6),
            location = location,
            branch = bic.slice(8, 11).ifEmpty { "XXX" },
            test = errors.isEmpty() && location.getOrNull(1) == '0',
            parts = listOf(
                cut(IbanPartKind.Bank, "Bank", 0, 4),
                cut(IbanPartKind.Country, "Country", 4, 6),
                cut(IbanPartKind.Other, "Location", 6, 8),
                cut(IbanPartKind.Branch, "Branch", 8, 11),
            ).filter { it.text.isNotEmpty() },
        )
    }

    fun validateBic(bic: String): List<IbanFailure> = when {
        bic.isEmpty() -> listOf(IbanFailure.Empty)
        bic.uppercase().slice(4, 6) !in specs -> listOf(IbanFailure.UnknownCountry)
        !bicShape.matches(bic) -> listOf(IbanFailure.WrongFormat)
        else -> emptyList()
    }

    /** ibantools' checks, in its order. */
    fun validateIban(iban: String): List<IbanFailure> {
        if (iban.isEmpty()) return listOf(IbanFailure.Empty)
        val spec = specs[iban.slice(0, 2)]?.takeIf { it.bban != null || it.chars != null } ?: return listOf(IbanFailure.UnknownCountry)
        val bban = iban.drop(4)
        val errors = mutableListOf<IbanFailure>()
        if (spec.chars != null && spec.chars != iban.length) errors += IbanFailure.WrongLength
        if (spec.bban != null && !spec.bban.containsMatchIn(bban)) errors += IbanFailure.WrongFormat
        if (spec.check != null && !nationalCheck(spec.check, bban)) errors += IbanFailure.NationalCheck
        if (!twoDigits.matches(iban.slice(2, 4))) errors += IbanFailure.CheckNotDigits
        if (IbanFailure.WrongFormat in errors || !validChecksum(iban)) errors += IbanFailure.WrongCheck
        return errors
    }

    companion object {
        /** Germany only: the Bundesbank publishes its bank code file for free use. */
        const val LOOKUP_COUNTRY = "DE"

        private val ibanShape = Regex("[A-Z]{2}[0-9]{2}[A-Z0-9]{5,}")
        private val bicShape = Regex("[a-zA-Z]{6}[a-zA-Z0-9]{2}([a-zA-Z0-9]{3})?")
        private val twoDigits = Regex("[0-9]{2}")

        /** From `iban-countries.json`. */
        fun parse(json: String): IbanEngine {
            fun range(spec: JSONObject, name: String): IntRange? {
                val ends = spec.optString(name).split("-").mapNotNull { it.toIntOrNull() }
                return if (ends.size == 2) ends[0]..ends[1] else null
            }
            val countries = JSONObject(json).getJSONObject("countries")
            return IbanEngine(
                countries.keys().asSequence().associateWith { code ->
                    val spec = countries.getJSONObject(code)
                    fun text(name: String) = if (spec.has(name)) spec.getString(name) else null
                    val chars = if (spec.has("chars")) spec.getInt("chars") else null
                    Spec(chars, text("bban"), spec.optBoolean("sepa"), range(spec, "bank"), range(spec, "branch"), text("check"))
                },
            )
        }

        /** From `de-banks.json`. */
        fun parseBanks(json: String): List<GermanBank> {
            val rows = JSONObject(json).getJSONArray("banks")
            return (0 until rows.length()).mapNotNull { i ->
                val row = rows.getJSONArray(i)
                if (row.length() == 4) GermanBank(row.getString(0), row.getString(1), row.getString(2), row.getString(3)) else null
            }
        }

        fun isSeparator(char: Char) = char.isWhitespace() || char == '.' || char == '-'

        /** Upper case, without spaces, dashes or dots. */
        fun electronic(text: String) = text.uppercase(Locale.ROOT).filterNot(::isSeparator)

        fun countryName(code: String): String = Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.UK).ifEmpty { code }

        /** Offsets clamped to the ends. */
        private fun String.slice(from: Int, to: Int) = substring(from.coerceIn(0, length), to.coerceIn(from.coerceIn(0, length), length))

        /** ISO 7064 mod 97-10 over the IBAN rearranged, letters as 10 to 35; null for any other character. */
        fun mod97(iban: String): Int? {
            var rest = 0
            for (char in iban.drop(4) + iban.take(4)) {
                val value = when (char) {
                    in '0'..'9' -> char - '0'
                    in 'A'..'Z' -> char - 'A' + 10
                    in 'a'..'z' -> char - 'a' + 10
                    else -> return null
                }
                rest = (rest * (if (value > 9) 100 else 10) + value) % 97
            }
            return rest
        }

        /** The check digits this IBAN's country and BBAN need. */
        fun expectedCheck(iban: String): String? {
            if (iban.length < 5) return null
            val rest = mod97(iban.take(2) + "00" + iban.drop(4)) ?: return null
            return (98 - rest).toString().padStart(2, '0')
        }

        /** Banks whose code, BIC, name or town holds every word of the query. */
        fun search(banks: List<GermanBank>, query: String): List<GermanBank> {
            val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return if (words.isEmpty()) emptyList() else banks.filter { bank -> words.all { it in bank.hay } }
        }

        /** Banks with this BIC, or with its first eight letters when the branch is XXX or missing. */
        fun byBic(banks: List<GermanBank>, bic: String): List<GermanBank> {
            val primary = bic.length == 8 || bic.endsWith("XXX")
            return banks.filter { if (primary) it.bic.take(8) == bic.take(8) else it.bic == bic }
        }

        private fun validChecksum(iban: String): Boolean {
            val digits = (iban.drop(4) + iban.take(2) + "00").map { if (it >= 'A') (it.code - 55).toString() else it.toString() }.joinToString("")
            val provided = parseInt(iban.slice(2, 4)) ?: return false
            val rest = mod9710(digits) ?: return false
            return 98 - rest == provided
        }

        /** JavaScript `parseInt(text, 10)` for unsigned text: the leading digits, null when there are none. */
        private fun parseInt(text: String): Double? = text.takeWhile { it in '0'..'9' }.toDoubleOrNull()

        /** ibantools' mod 97-10 over a digit string, six characters at a time. */
        private fun mod9710(text: String): Double? {
            var rest = text
            while (rest.length > 2) {
                val value = parseInt(rest.take(6)) ?: return null
                rest = (value % 97).toInt().toString() + rest.drop(6)
            }
            return parseInt(rest)?.let { it % 97 }
        }

        private fun digit(text: String, index: Int): Int? = text.getOrNull(index)?.takeIf { it in '0'..'9' }?.let { it - '0' }

        /** Weighted digit sum over the first [count] characters; null where JavaScript would reach NaN. */
        private fun weighted(text: String, weights: List<Int>, count: Int = text.length): Int? {
            var sum = 0
            for (i in 0 until count) sum += (digit(text, i) ?: return null) * (weights.getOrNull(i) ?: return null)
            return sum
        }

        /** Remainder rule of the mod 11 checks: 0 and 1 stand, anything else is 11 minus it. */
        private fun eleven(sum: Int) = (sum % 11).let { if (it <= 1) it else 11 - it }

        private fun ten(sum: Int) = (10 - sum % 10) % 10

        private fun mod1110(text: String, control: Int?): Boolean {
            var number = 10
            for (i in text.indices) {
                number += digit(text, i) ?: return false
                if (number % 10 != 0) number %= 10
                number = number * 2 % 11
            }
            return control == if (11 - number == 10) 0 else 11 - number
        }

        private val czPrefix = listOf(10, 5, 8, 4, 2, 1)
        private val czSuffix = listOf(6, 3, 7, 9, 10, 5, 8, 4, 2, 1)
        private val eeWeights = listOf(7, 1, 3, 7, 1, 3, 7, 1, 3, 7, 1, 3, 7)
        private val esBank = listOf(4, 8, 5, 10, 9, 7, 3, 6)
        private val esAccount = listOf(1, 2, 4, 8, 5, 10, 9, 7, 3, 6)
        private val huWeights = listOf(9, 7, 3, 1, 9, 7, 3, 1, 9, 7, 3, 1, 9, 7, 3)
        private val noWeights = listOf(5, 4, 3, 2, 7, 6, 5, 4, 3, 2)
        private val plWeights = listOf(3, 9, 7, 1, 3, 9, 7)

        /** A sum's digit at [index]; false when the sum is null. */
        private fun checks(b: String, index: Int, sum: Int?, rule: (Int) -> Int) = sum != null && digit(b, index) == rule(sum)

        private fun nationalCheck(name: String, b: String): Boolean = when (name) {
            "mod9710" -> mod9710(b) == 1.0
            "be" -> {
                val part = parseInt(b.dropLast(2))
                val check = parseInt(b.takeLast(2))
                part != null && check != null && (part % 97).let { if (it == 0.0) 97.0 else it } == check
            }
            "cz" -> checks(b, 9, weighted(b.slice(4, 9), czPrefix), ::eleven) && checks(b, 19, weighted(b.slice(10, 19), czSuffix), ::eleven)
            "ee" -> checks(b, 15, weighted(b.slice(2, 15), eeWeights), ::ten)
            "es" -> checks(b, 8, weighted(b.slice(0, 8), esBank, 8), ::eleven) && checks(b, 9, weighted(b.slice(10, 20), esAccount, 10), ::eleven)
            "fr" -> mod9710(
                b.map {
                    when (it) {
                        in 'A'..'I' -> '1' + (it - 'A')
                        in 'J'..'R' -> '1' + (it - 'J')
                        in 'S'..'Z' -> '2' + (it - 'S')
                        else -> it
                    }
                }.joinToString(""),
            ) == 0.0
            "hr" -> mod1110(b.slice(0, 6), digit(b, 6)) && mod1110(b.slice(7, 16), digit(b, 16))
            "hu" -> {
                val end = if (b.endsWith("00000000")) 15 else 23
                checks(b, 7, weighted(b.slice(0, 7), huWeights), ::ten) && checks(b, end, weighted(b.slice(8, end), huWeights), ::ten)
            }
            "no" -> checks(b, 10, weighted(b.slice(0, 10), noWeights, 10)) { (11 - it % 11) % 11 }
            "pl" -> checks(b, 7, weighted(b.slice(0, 7), plWeights, 7), ::ten)
            else -> true
        }
    }
}

/** dt-ios IBANCheck: what the IBAN Checker shows for a text. [table] is the bank table once it has loaded. */
class IbanCheck(engine: IbanEngine, text: String, table: List<GermanBank>?) {
    data class Field(val label: String, val value: String)

    val kind = engine.kind(text)
    val iban = if (kind == IbanInput.Iban) engine.ibanReport(text) else null

    /** The bank table matters: a search, a BIC, or a German IBAN. */
    val wantsTable = kind == IbanInput.Search || kind == IbanInput.Bic || iban?.country == IbanEngine.LOOKUP_COUNTRY
    val lookup = if (wantsTable) table else null

    /** Banks a BIC-shaped word names, when it is no bank's BIC. */
    private val named = if (kind == IbanInput.Bic && lookup != null && IbanEngine.byBic(lookup, IbanEngine.electronic(text)).isEmpty()) {
        IbanEngine.search(lookup, text)
    } else {
        emptyList()
    }
    val bic = if (kind == IbanInput.Bic && named.isEmpty()) engine.bicReport(text) else null

    /** A search, a word that names banks, or a German BIC: banks are listed. */
    val listed = kind == IbanInput.Search || named.isNotEmpty() || bic?.country == IbanEngine.LOOKUP_COUNTRY
    val found = when {
        !listed || lookup == null -> emptyList()
        bic != null -> IbanEngine.byBic(lookup, bic.bic)
        else -> IbanEngine.search(lookup, text)
    }

    val hasReport = iban != null || bic != null
    val parts = iban?.parts ?: bic?.parts ?: emptyList()
    val errors = iban?.errors ?: bic?.errors ?: emptyList()

    /** Part kinds drawn wrong. */
    val failed: Set<IbanPartKind> = when {
        bic != null -> if (bic.valid) emptySet() else setOf(IbanPartKind.Bank, IbanPartKind.Country, IbanPartKind.Other, IbanPartKind.Branch)
        iban == null || iban.valid -> emptySet()
        else -> buildSet {
            if (!iban.known) add(IbanPartKind.Country)
            if (iban.check != iban.expectedCheck) add(IbanPartKind.Check)
            if (iban.length != iban.expectedLength) addAll(listOf(IbanPartKind.Bank, IbanPartKind.Branch, IbanPartKind.Account, IbanPartKind.Other))
        }
    }

    val status: String? = if (hasReport) errors.firstOrNull()?.title ?: "Valid" else null

    val tiles: List<Field> = when {
        iban != null -> listOf(
            Field("Country", if (iban.known) "${IbanEngine.countryName(iban.country)} · ${iban.country}" else iban.country),
            Field(
                "Check digits",
                if (iban.expectedCheck != null && iban.check != iban.expectedCheck) "${iban.check} → ${iban.expectedCheck}" else iban.check.ifEmpty { DASH },
            ),
            Field("Length", if (iban.expectedLength != null) "${iban.length} / ${iban.expectedLength}" else "${iban.length}"),
            Field("SEPA", if (iban.sepa) "Yes" else "No"),
        )
        bic != null -> listOf(
            Field("Bank", bic.bank),
            Field("Country", "${IbanEngine.countryName(bic.country)} · ${bic.country}"),
            Field("Location", if (bic.test) "${bic.location} · Test" else bic.location),
            Field("Branch", if (bic.branch == "XXX") "XXX · Head office" else bic.branch),
        )
        else -> emptyList()
    }

    private val ibanFound = iban?.bank?.let { bank -> lookup?.firstOrNull { it.code == bank } }
    val ibanBic = ibanFound?.bic?.ifEmpty { null }

    /** The looked-up BIC under a valid IBAN. */
    val ibanBicReport = if (iban?.valid == true && ibanBic != null) engine.bicReport(ibanBic) else null

    val bankTiles: List<Field>? = iban?.takeIf { it.country == IbanEngine.LOOKUP_COUNTRY && !it.bank.isNullOrEmpty() }?.let {
        fun value(field: String?) = if (lookup == null) "…" else field.orEmpty().ifEmpty { DASH }
        listOf(
            Field("Bank code", it.bank!!),
            Field("BIC", value(ibanFound?.bic)),
            Field("Bank", value(ibanFound?.name)),
            Field("Town", value(ibanFound?.city)),
        )
    }

    val formats: List<Field> = when {
        iban != null -> listOfNotNull(Field("Electronic", iban.iban), Field("Print", iban.print), ibanBic?.let { Field("BIC", it) })
        bic != null && bic.valid -> listOf(Field("BIC", bic.bic))
        else -> emptyList()
    }

    companion object {
        /** Banks listed before the rest is counted. */
        const val SHOWN = 50
        private const val DASH = "—"

        /** One bank as its row's detail line. */
        fun detail(bank: GermanBank) = "${bank.code} · ${bank.bic.ifEmpty { DASH }} · ${bank.city}"
    }
}

/** One part's bar over the typed columns, [first] to [end] exclusive; [ink] turns through three colours. */
data class IbanBar(val label: String, val first: Int, val end: Int, val ink: Int, val failed: Boolean) {
    companion object {
        /** Separators the user typed keep their column, so each bar sits over its characters. */
        fun of(text: String, parts: List<IbanPart>, failed: Set<IbanPartKind>): List<IbanBar> {
            val columns = text.indices.filter { !IbanEngine.isSeparator(text[it]) }
            return parts.mapIndexedNotNull { index, part ->
                if (part.start >= columns.size || part.end < 1 || part.end > columns.size) return@mapIndexedNotNull null
                IbanBar(part.label, columns[part.start], columns[part.end - 1] + 1, index % 3, part.kind in failed)
            }
        }
    }
}
